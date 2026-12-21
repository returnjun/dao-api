package daoha.top.cases.security;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import daoha.top.domain.log.model.entity.RequestLogEntity;
import daoha.top.domain.security.model.entity.SecurityFindingEntity;
import daoha.top.domain.security.model.valobj.RiskLevelVO;
import daoha.top.domain.security.model.valobj.SecuritySettings;
import daoha.top.domain.security.service.ISecurityScanner;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.List;

/** 按请求隔离扫描上下文。执行动作、发送给客户端的结果和入库的明细共享同一策略版本。 */
@Slf4j
public final class GatewayAudit {
    private final ISecurityScanner scanner;
    private final SecurityPolicyService.Snapshot policy;
    private final List<SecurityFindingEntity> findings = new ArrayList<>();
    private boolean blocked;
    private boolean redacted;
    private boolean unavailable;
    private boolean partial;
    private int score;

    GatewayAudit(ISecurityScanner scanner, SecurityPolicyService.Snapshot policy) {
        this.scanner = scanner;
        this.policy = policy;
    }

    public JSONObject inspectRequest(JSONObject original) {
        // 扫描网关实际解析后即将转发的 JSON，避免不同解析器对转义字符、重复字段的理解不一致。
        String json = original.toJSONString();
        String output = inspect(json, "request", policy.settings());
        if (json.equals(output) || blocked || unavailable) return original;
        JSONObject clean = JSON.parseObject(output);
        // 模型、流式标记不得被自定义替换修改，否则授权、路由和计费可能使用不同的值。
        if (!original.getString("model").equals(clean.getString("model"))
                || !java.util.Objects.equals(original.get("stream"), clean.get("stream"))) {
            blocked = true;
            redacted = false;
            findings.stream().filter(f -> "redact".equals(f.getAction())).forEach(f -> f.setAction("block"));
            return original;
        }
        return clean;
    }

    public String inspectResponse(String body) {
        return inspect(body, "response", policy.settings());
    }

    private String inspect(String body, String phase, SecuritySettings settings) {
        if (!settings.isEnabled() || body == null || ("response".equals(phase) && !settings.isScanResponse())) {
            return body;
        }
        try {
            var result = scanner.scan(body, phase, settings, policy.builtin(), policy.custom());
            findings.addAll(result.getFindings());
            score += result.getRiskScore();
            blocked |= result.isBlocked();
            redacted |= result.isSanitized();
            return result.isSanitized() ? result.getSanitizedBody() : body;
        } catch (RuntimeException error) {
            unavailable = true;
            log.error("Security inspection unavailable phase={} type={}", phase, error.getClass().getSimpleName());
            return null;
        }
    }

    List<SecurityFindingEntity> findings() { return List.copyOf(findings); }

    public boolean denied() { return blocked || unavailable; }
    public boolean unavailable() { return unavailable; }
    public boolean capturesStream() {
        return policy.settings().isEnabled() && policy.settings().isScanResponse();
    }

    public void auditStream(StreamAuditBuffer buffer) {
        if (!capturesStream()) return;
        partial = buffer.partial();
        // 已经写回客户端的分片只可审计，禁止标为已拦截或已脱敏。
        inspect(buffer.scanBody(), "response", policy.settings().toBuilder().mode("audit").build());
    }

    public boolean cacheable(String body) {
        if (denied() || !findings.isEmpty() || body == null || body.length() > 65536) return false;
        try {
            return body.equals(scanner.sanitizeForLog(body, policy.custom()));
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private String metadata(String model) {
        if (model == null) return null;
        if (model.length() > 128 || model.regionMatches(true, 0, "sk-", 0, 3)) return "[REDACTED]";
        try {
            return model.equals(scanner.sanitizeForLog(model, policy.custom())) ? model : "[REDACTED]";
        } catch (RuntimeException ignored) {
            return "[REDACTED]";
        }
    }

    private String diagnostic(String body) {
        if (!policy.settings().isLogContent() || denied() || body == null || body.length() > 65536) return null;
        try {
            String clean = scanner.sanitizeForLog(body, policy.custom());
            return clean != null && clean.length() <= 65536 ? clean : null;
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    public void record(RequestJournal journal, RequestLogEntity entry, String request, String response) {
        prepareLog(entry, request, response);
        journal.record(entry, findings());
    }

    /** 元数据和调试正文共用同一脱敏边界。 */
    void prepareLog(RequestLogEntity entry, String request, String response) {
        boolean warned = findings.stream().anyMatch(f -> "warn".equals(f.getAction()));
        entry.setSecurityAction(unavailable ? "Error" : blocked ? "Block" : redacted ? "Sanitize"
                : warned ? "Warn" : policy.settings().isEnabled() ? "Allow" : "Unscanned");
        entry.setSanitized(redacted);
        entry.setBlockedReason(blocked ? "命中安全拦截规则" : null);
        entry.setRiskScore(score);
        entry.setRiskLevel(policy.settings().isEnabled() && !unavailable
                ? RiskLevelVO.fromScore(score).getLabel() : "Unscanned");
        String summary = "命中 " + findings.size() + " 项规则" + (partial ? "，流式响应仅部分扫描" : "");
        entry.setRiskSummary(unavailable ? "扫描异常" : !policy.settings().isEnabled() ? null : summary);
        entry.setModel(metadata(entry.getModel()));
        entry.setUpstreamModel(metadata(entry.getUpstreamModel()));
        if (entry.getAttempts() != null) {
            entry.setAttempts(entry.getAttempts().stream()
                    .map(attempt -> attempt.withModel(metadata(attempt.upstreamModel()))).toList());
        }
        entry.setRequestBody(diagnostic(request));
        entry.setResponseChoices(Boolean.TRUE.equals(entry.getStream()) ? null : diagnostic(response));
        if (blocked || warned || unavailable) {
            log.warn("Security trace={} action={} findings={}", entry.getTraceId(), entry.getSecurityAction(), findings.size());
        }
    }
}
