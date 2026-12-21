package daoha.top.trigger.filter;

import jakarta.servlet.*;
import daoha.top.domain.protocol.service.protocol.MessagesError;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import daoha.top.trigger.auth.ConsoleAccess;
import daoha.top.trigger.auth.ConsoleSession;
import daoha.top.trigger.auth.DeploymentAccess;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UrlPathHelper;
import daoha.top.domain.channel.adapter.repository.IChannelRepository;
import daoha.top.domain.channel.model.entity.ApiKeyEntity;
import daoha.top.domain.channel.service.ratelimit.IRateLimitService;

import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/**
 * 网关数据面 API Key 鉴权过滤器（401/403/429 状态机）。
 * <p>
 * DDD 角色与产出：trigger 为适配层，本过滤器位于追踪与审计过滤器之后（@Order(1)），
 * 在请求进入 GatewayController 之前按已保存的完整密钥校验数据面凭证，并
 * 把通过校验的 Key 实体挂到 request attribute 上，供应用层（ProxyServiceCase）
 * 继续做模型/渠道授权域与配额累计。
 * <p>
 * 状态机语义（对齐 Rust 版数据面凭证域）：
 * <ul>
 *   <li>401 —— 凭证缺失（未携带 Key）或不存在（查库无此 Key）："身份未证明"；</li>
 *   <li>403 —— 身份已证明但被禁止访问：Key 被停用或已过有效期；</li>
 *   <li>429 —— 身份有效但超量：配额耗尽（quota_used >= quota_limit，长期不可用）
 *       或瞬时速率超限（rate_limit 次/分钟，稍后即可重试）。</li>
 * </ul>
 * 鉴权失败时直接写出 协议对应的 JSON 错误体并拦截请求，不再进入下游链路。
 * <p>
 * 限流说明：实时速率限制由领域服务 {@link IRateLimitService}（Guava 令牌桶）承担，
 * 本过滤器只负责在其返回被限时写出 429；未配置 rate_limit（NULL/0）时不限速，
 * 行为与 Rust 版完全对等。
 *
 * @author daohaha
 */
@Component
@Order(1)
public class ApiKeyAuthFilter implements Filter {

    private final IChannelRepository channelRepository;
    private final IRateLimitService rateLimitService;
    private final DeploymentAccess access;

    public ApiKeyAuthFilter(IChannelRepository channelRepository, IRateLimitService rateLimitService, DeploymentAccess access) {
        this.access = access;
        this.channelRepository = channelRepository;
        this.rateLimitService = rateLimitService;
    }

    private static final String ACCESSIBLE_MODELS_PATH = "/v1/models/accessible";

    /**
     * 过滤器主入口：公开路径放行，数据面鉴权路径校验 API Key。
     * <p>
     * 鉴权按 存在性(401) → 启用状态(403) → 有效期(403) → 配额余量(429) → 瞬时限速(429)
     * 依次校验，任一环节失败立即返回错误 JSON 并终止链路；全部通过后将
     * 脱敏后的 apiKeyEntity 和 apiKeyId 写入请求，
     * 供应用层做授权域校验（allowedModels/allowedChannels）与配额累计。
     */
    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {

        HttpServletRequest httpRequest = (HttpServletRequest) request;
        HttpServletResponse httpResponse = (HttpServletResponse) response;
        String path = UrlPathHelper.defaultInstance.getPathWithinApplication(httpRequest);

        // 仅本机开发模式公开模型目录。新增网关路径默认要求鉴权。
        boolean anonymousCatalog = !access.privateMode() && "/v1/models".equals(path)
                && "GET".equals(httpRequest.getMethod()) && httpRequest.getHeader("Authorization") == null
                && httpRequest.getHeader("x-api-key") == null;
        if (!path.startsWith("/v1/") || anonymousCatalog
                || "OPTIONS".equals(httpRequest.getMethod())) {
            chain.doFilter(request, response);
            return;
        }

        // Extract API key
        if (ConsoleSession.role(httpRequest) == ConsoleSession.GUEST) {
            httpRequest.setAttribute("daoapi.denial", "GUEST_FORBIDDEN");
            if ("/v1/messages".equals(path)) writeError(httpRequest, httpResponse, 403, "Guest access denied");
            else ConsoleAccess.deny(httpResponse, ConsoleSession.GUEST);
            return;
        }
        String apiKey = extractApiKey(httpRequest);
        if (apiKey == null || apiKey.isEmpty()) {
            httpRequest.setAttribute("daoapi.denial", "KEY_MISSING");
            writeError(httpRequest, httpResponse, 401, "Missing API key");
            return;
        }

        // Real validation against the api_keys table
        ApiKeyEntity keyEntity = channelRepository.getApiKeyByKey(apiKey);
        if (keyEntity == null) {
            httpRequest.setAttribute("daoapi.denial", "KEY_INVALID");
            writeError(httpRequest, httpResponse, 401, "Invalid API key");
            return;
        }
        httpRequest.setAttribute("daoapi.auditKeyId", keyEntity.getId());
        if (keyEntity.getStatus() == null || keyEntity.getStatus() != 1) {
            httpRequest.setAttribute("daoapi.denial", "KEY_DISABLED");
            writeError(httpRequest, httpResponse, 403, "API key is disabled");
            return;
        }
        String expiry = expiryDenial(keyEntity.getExpiresAt(), ZonedDateTime.now());
        if (expiry != null) {
            httpRequest.setAttribute("daoapi.denial", expiry);
            writeError(httpRequest, httpResponse, 403, "KEY_EXPIRED".equals(expiry)
                    ? "API key is expired" : "API key expiration is invalid");
            return;
        }
        if (keyEntity.getQuotaLimit() != null && keyEntity.getQuotaLimit() > 0
                && keyEntity.getQuotaUsed() != null && keyEntity.getQuotaUsed() >= keyEntity.getQuotaLimit()) {
            httpRequest.setAttribute("daoapi.denial", "QUOTA_EXCEEDED");
            writeError(httpRequest, httpResponse, 429, "API key quota exceeded");
            return;
        }
        // 拉取可访问模型只读配置，速率令牌留给实际模型调用。
        boolean listingModels = "GET".equals(httpRequest.getMethod()) && (ACCESSIBLE_MODELS_PATH.equals(path) || "/v1/models".equals(path));
        if (!listingModels && !rateLimitService.tryAcquire(keyEntity.getId(), keyEntity.getRateLimit())) {
            httpRequest.setAttribute("daoapi.denial", "RATE_LIMIT");
            writeError(httpRequest, httpResponse, 429, "API key rate limit exceeded");
            return;
        }

        // Attach validated key info for downstream use
        keyEntity.setKey(null);
        httpRequest.setAttribute("apiKeyId", keyEntity.getId());
        httpRequest.setAttribute("apiKeyEntity", keyEntity);
        chain.doFilter(request, response);
    }

    /**
     * 从请求头提取 API Key。
     * 优先级：Authorization: Bearer &lt;key&gt; → x-api-key: &lt;key&gt;，
     * 兼容 OpenAI（Bearer）与 Anthropic（x-api-key）两种客户端习惯。
     * 两者都缺失时返回 null（由调用方返回 401）。
     */
    private String extractApiKey(HttpServletRequest request) {
        // Try Authorization: Bearer <key>
        String auth = request.getHeader("Authorization");
        if (auth != null && auth.startsWith("Bearer ")) {
            String key = auth.substring(7).trim();
            if (!key.isEmpty()) {
                return key;
            }
        }

        // Fall back to x-api-key
        String xApiKey = request.getHeader("x-api-key");
        if (xApiKey != null && !xApiKey.trim().isEmpty()) {
            return xApiKey.trim();
        }

        return null;
    }

    /** 仅日期时包含整个当地自然日，明确时刻到达即失效。非法日期不能被当成无限期凭证。 */
    static String expiryDenial(String expiresAt, ZonedDateTime now) {
        if (expiresAt == null || expiresAt.isBlank()) return null;
        String value = expiresAt.trim();
        try {
            if (value.length() == 10) {
                return LocalDate.parse(value).isBefore(now.toLocalDate()) ? "KEY_EXPIRED" : null;
            }
            var parsed = DateTimeFormatter.ISO_DATE_TIME.parseBest(value.replace(' ', 'T'),
                    OffsetDateTime::from, LocalDateTime::from);
            var cutoff = parsed instanceof OffsetDateTime offset ? offset.toInstant()
                    : LocalDateTime.from(parsed).atZone(now.getZone()).toInstant();
            return now.toInstant().isBefore(cutoff) ? null : "KEY_EXPIRED";
        } catch (DateTimeParseException invalid) {
            return "KEY_EXPIRY_INVALID";
        }
    }

    /**
     * 鉴权失败的统一出口：直接写 OpenAI 风格错误 JSON，
     * 不进入下游链路。status 由调用方按状态机给定（401/403/429）。
     */
    private void writeError(HttpServletRequest request, HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        if ("/v1/messages".equals(request.getServletPath())) {
            response.getWriter().write(MessagesError.encode(status, message, (String) request.getAttribute("daoapi.traceId")));
            return;
        }
        response.getWriter().write(
                "{\"error\":{\"message\":\"" + message + "\",\"type\":\"authentication_error\"}}");
    }
}
