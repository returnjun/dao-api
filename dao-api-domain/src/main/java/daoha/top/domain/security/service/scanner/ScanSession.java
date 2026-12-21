package daoha.top.domain.security.service.scanner;

import com.google.re2j.Matcher;
import daoha.top.domain.security.model.entity.SecurityFindingEntity;
import daoha.top.domain.security.model.entity.SecurityScanResultEntity;
import daoha.top.domain.security.model.valobj.RiskLevelVO;
import daoha.top.domain.security.model.valobj.SecuritySettings;

import java.time.Instant;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 单次请求的扫描状态，匹配位置和原始证据均不会进入审计实体。 */
final class ScanSession {
    private static final int MAX_FINDINGS = 128;
    private static final Map<String, Integer> SCORES = Map.of(
            "info", 1, "low", 5, "medium", 15, "high", 40, "critical", 100);

    private final List<ScanRule> rules;
    private final String phase;
    private final SecuritySettings settings;
    private final List<SecurityFindingEntity> findings = new ArrayList<>();
    private final Set<String> sensitiveFields = new HashSet<>();
    private boolean blocked;
    private boolean truncated;

    ScanSession(List<ScanRule> rules, String phase, SecuritySettings settings) {
        this.rules = rules;
        this.phase = phase;
        this.settings = settings;
        for (ScanRule rule : rules) sensitiveFields.addAll(rule.fields());
    }

    static ScanSession forLog(List<ScanRule> rules) {
        return new ScanSession(rules, "log", null);
    }

    boolean logging() {
        return "log".equals(phase);
    }

    String sensitiveField(String name) {
        if (name == null || name.length() > 64) return null;
        String normalized = name.replace("_", "").replace("-", "").toLowerCase(Locale.ROOT);
        return sensitiveFields.contains(normalized) ? normalized : null;
    }

    void reset() {
        findings.clear();
        blocked = false;
        truncated = false;
    }

    /** 仅在发生替换时返回值。先标记所有原始区间，避免重叠命中导致漏脱敏。 */
    String inspect(String text, String location, String field) {
        if (text.isEmpty()) return null;
        BitSet redact = new BitSet();
        for (ScanRule rule : rules) {
            if (field != null && rule.fields().contains(field)) {
                hit(rule, text, location, 0, text.length(), redact, true);
                continue;
            }
            Matcher match = rule.pattern().matcher(text);
            boolean first = true;
            while (match.find()) {
                if (match.start() == match.end()) continue;
                if ("network".equals(rule.category())
                        && !NetworkScanner.accept(rule.id(), text, match.start(), match.end())) continue;
                hit(rule, text, location, match.start(), match.end(), redact, first);
                first = false;
                if (!logging() && !"redact".equals(action(rule))) break;
            }
        }
        if (redact.isEmpty()) return null;
        StringBuilder out = new StringBuilder();
        int cursor = 0;
        for (int start = redact.nextSetBit(0); start >= 0; start = redact.nextSetBit(cursor)) {
            out.append(text, cursor, start).append(SecurityScanner.MASK);
            cursor = redact.nextClearBit(start);
        }
        String result = out.append(text, cursor, text.length()).toString();
        return result.equals(text) ? null : result;
    }

    private void hit(ScanRule rule, String text, String location, int start, int end, BitSet redact, boolean first) {
        if (logging()) {
            redact.set(start, end);
            return;
        }
        String action = action(rule);
        if ("redact".equals(action)) redact.set(start, end);
        // 每个字段每条规则产生一条证据，所有匹配仍须脱敏。截断时也保留首个拒绝的原因。
        if (!first) return;
        boolean firstBlock = !blocked && "block".equals(action);
        blocked |= firstBlock;
        if (findings.size() == MAX_FINDINGS) {
            truncated = true;
            if (!firstBlock) return;
            findings.remove(MAX_FINDINGS - 1);
        }
        findings.add(SecurityFindingEntity.builder()
                .id(UUID.randomUUID().toString()).createdAt(Instant.now().toString()).phase(phase)
                .ruleId(rule.id()).category(rule.category()).title(rule.name()).description(rule.description())
                .severity(rule.severity()).action(action).location(location)
                .evidenceMasked(SecurityScanner.MASK)
                .evidenceHash(SecurityScanner.hashEvidence(text.substring(start, end))).build());
    }

    private String action(ScanRule rule) {
        String mode = settings.getMode();
        if (mode == null || "audit".equals(mode)) return "allow";
        if ("warn".equals(mode)) return "warn";
        if ("block".equals(mode)) {
            boolean severe = "high".equals(rule.severity()) || "critical".equals(rule.severity());
            if ("block".equals(rule.action()) || (severe && settings.isBlockOnCritical())) return "block";
        } else if (!"redact".equals(mode)) {
            throw new IllegalArgumentException("无效的扫描模式");
        }
        if (settings.isRedactSecrets() && "redact".equals(rule.action())
                && ("redact".equals(mode) || rule.id().startsWith("custom_"))) return "redact";
        return "allow".equals(rule.action()) ? "allow" : "warn";
    }

    SecurityScanResultEntity result(String sanitizedBody) {
        if (blocked) sanitizedBody = null;
        int score = 0;
        for (var finding : findings) {
            if (sanitizedBody == null && "redact".equals(finding.getAction())) finding.setAction("warn");
            score += SCORES.get(finding.getSeverity());
        }
        String summary = "命中 " + findings.size() + " 项安全规则" + (truncated ? "（已截断）" : "");
        return SecurityScanResultEntity.builder()
                .riskLevel(RiskLevelVO.fromScore(score)).riskScore(score).summary(summary).findings(findings)
                .blocked(blocked).blockedReason(blocked ? "内容命中安全拦截规则" : null)
                .sanitized(sanitizedBody != null).sanitizedBody(sanitizedBody).build();
    }
}
