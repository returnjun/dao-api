package daoha.top.trigger.filter;

import daoha.top.api.IAuditEventService;
import daoha.top.api.dto.AuditEventDTO;
import daoha.top.trigger.auth.ConsoleSession;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.commons.codec.digest.DigestUtils;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/** 在鉴权前分配追踪号，在过滤器或控制器返回后统一记录一次操作结果。 */
@Component
@Order(-1000)
public class AuditEventFilter extends OncePerRequestFilter {
    private static final Pattern ENTITY_ID = Pattern.compile(
            "(?i)[0-9a-f]{32}|[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}");
    private final IAuditEventService audit;

    public AuditEventFilter(IAuditEventService audit) {
        this.audit = audit;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String traceId = UUID.randomUUID().toString().replace("-", "");
        request.setAttribute("daoapi.traceId", traceId);
        response.setHeader("X-Trace-Id", traceId);
        if ("/v1/messages".equals(request.getServletPath())) response.setHeader("request-id", traceId);
        ConsoleSession original = ConsoleSession.role(request);
        boolean completed = false;
        try {
            chain.doFilter(request, response);
            completed = true;
        } finally {
            record(request, completed ? response.getStatus() : 500, original, traceId);
        }
    }

    private void record(HttpServletRequest request, int status, ConsoleSession original, String traceId) {
        Object handler = request.getAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE);
        String action = AuditOperations.action(handler, request.getMethod());
        String cause = request.getAttribute("daoapi.denial") instanceof String reason ? reason : "";
        String denial = AuditOperations.denialAction(cause);
        String keyId = request.getAttribute("daoapi.auditKeyId") instanceof String id ? safeId(id) : null;
        String failure = (String) request.getAttribute(AuditOutcomeAdvice.FAILURE);
        boolean denied = denial != null;
        if (action == null) {
            if (denied) action = denial;
            else if (status == 401 || status == 403 || status == 429) {
                // 已通过密钥鉴权且未明确标记为网关拒绝时，不能把上游拒绝归为本地策略命中。
                denied = keyId == null;
                action = denied ? "AUTHORIZATION" : "GATEWAY_ERROR";
            } else return;
        }

        String result = denied ? "DENIED" : status >= 400 || failure != null ? "FAILURE" : "SUCCESS";
        String actor = original == null ? "anonymous" : original.name().toLowerCase(Locale.ROOT);
        if (keyId != null) actor = "api-key:" + keyId;
        else if ("API_KEY_AUTH".equals(action)) actor = "anonymous";
        else if ("SUCCESS".equals(result) && "LOGIN".equals(action)) actor = "admin";
        else if ("SUCCESS".equals(result) && "GUEST_LOGIN".equals(action)) actor = "guest";
        if ("LOGIN".equals(action) && "BUSINESS_ERROR".equals(failure)) failure = "INVALID_CREDENTIALS";
        String detail = "HTTP " + status;
        if (denial != null) detail += " · " + cause;
        else if (failure != null) detail += " · " + failure;
        audit.append(new AuditEventDTO(null, actor, action, target(request, action, keyId), result,
                traceId, request.getRemoteAddr(), detail));
    }

    private static String target(HttpServletRequest request, String action, String keyId) {
        Object entity = request.getAttribute(AuditOutcomeAdvice.TARGET);
        if ("CHANNEL_KEY_CREATE".equals(action) && entity instanceof String id) return id;
        if (request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE) instanceof Map<?, ?> variables) {
            for (String field : List.of("id", "keyId", "logId", "channelId")) {
                if (variables.get(field) instanceof String id) return safeId(id);
            }
        }
        if (entity instanceof String id) return id;
        if (keyId != null) return keyId;
        return switch (action) {
            case "LOGIN" -> "admin";
            case "GUEST_LOGIN" -> "guest";
            case "LOGOUT", "ADMIN_WRITE" -> "console";
            case "API_KEY_AUTH", "GATEWAY_ERROR", "INPUT_LIMIT", "CONCURRENCY_LIMIT" -> "gateway";
            case "AUTHORIZATION" -> "access";
            default -> "all";
        };
    }

    /** 允许系统生成的 UUID 和请求日志 ID。对外部自定义 ID 只保存可比对的摘要。 */
    static String safeId(String id) {
        return ENTITY_ID.matcher(id).matches() ? id : "sha256:" + DigestUtils.sha256Hex(id).substring(0, 24);
    }
}
