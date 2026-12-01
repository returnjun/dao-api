package daoha.top.trigger.filter;

import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import daoha.top.trigger.auth.ConsoleAccess;
import daoha.top.trigger.auth.ConsoleSession;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import daoha.top.domain.channel.adapter.repository.IChannelRepository;
import daoha.top.domain.channel.model.entity.ApiKeyEntity;
import daoha.top.domain.channel.service.ratelimit.IRateLimitService;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Set;

/**
 * 网关数据面 API Key 鉴权过滤器（401/403/429 状态机）。
 * <p>
 * DDD 角色与产出：trigger 为适配层，本过滤器位于 HTTP 入口最前方（@Order(1)），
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
 * 鉴权失败时直接写出 OpenAI 风格 JSON 错误体并拦截请求，不再进入下游链路。
 * <p>
 * 限流说明：实时速率限制由领域服务 {@link IRateLimitService}（Guava 令牌桶）承担，
 * 本过滤器只负责在其返回被限时写出 429；未配置 rate_limit（NULL/0）时不限速，
 * 行为与 Rust 版完全对等。
 *
 * @author daohaha
 */
@Slf4j
@Component
@Order(1)
public class ApiKeyAuthFilter implements Filter {

    private final IChannelRepository channelRepository;
    private final IRateLimitService rateLimitService;

    public ApiKeyAuthFilter(IChannelRepository channelRepository, IRateLimitService rateLimitService) {
        this.channelRepository = channelRepository;
        this.rateLimitService = rateLimitService;
    }

    // 需要鉴权的数据面路径前缀（OpenAI 多协议 + Anthropic /v1/messages）
    private static final Set<String> PROTECTED_PREFIXES = Set.of(
            "/v1/chat/completions",
            "/v1/completions",
            "/v1/responses",
            "/v1/embeddings",
            "/v1/images/generations",
            "/v1/audio/transcriptions",
            "/v1/audio/speech",
            "/v1/messages",
            "/v1/models/"
    );

    // 完全免鉴权路径：健康检查、管理面（管理面有自己的会话/部署边界）
    private static final Set<String> WHITELIST = Set.of(
            "/health",
            "/api/v1/"
    );

    private static final String ACCESSIBLE_MODELS_PATH = "/v1/models/accessible";

    // 兼容多种存储格式的过期时间写法；逐一尝试解析，全部失败视为不过期
    private static final DateTimeFormatter[] DATE_FORMATS = {
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd")
    };

    /**
     * 过滤器主入口：公开路径放行，数据面鉴权路径校验 API Key。
     * <p>
     * 鉴权按 存在性(401) → 启用状态(403) → 有效期(403) → 配额余量(429) → 瞬时限速(429)
     * 依次校验，任一环节失败立即返回错误 JSON 并终止链路；全部通过后将
     * apiKey / apiKeyId / apiKeyEntity 三个 attribute 写入请求，
     * 供应用层做授权域校验（allowedModels/allowedChannels）与配额累计。
     */
    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {

        HttpServletRequest httpRequest = (HttpServletRequest) request;
        HttpServletResponse httpResponse = (HttpServletResponse) response;
        String path = httpRequest.getRequestURI();

        // Check whitelist first
        for (String wl : WHITELIST) {
            if (path.startsWith(wl)) {
                chain.doFilter(request, response);
                return;
            }
        }

        // Check if path needs auth
        boolean needsAuth = false;
        for (String prefix : PROTECTED_PREFIXES) {
            if (path.startsWith(prefix)) {
                needsAuth = true;
                break;
            }
        }

        if (!needsAuth) {
            chain.doFilter(request, response);
            return;
        }

        // Extract API key
        if (ConsoleSession.role(httpRequest) == ConsoleSession.GUEST) {
            ConsoleAccess.deny(httpResponse, ConsoleSession.GUEST);
            return;
        }
        String apiKey = extractApiKey(httpRequest);
        if (apiKey == null || apiKey.isEmpty()) {
            log.warn("Missing API key for path: {}", path);
            writeError(httpResponse, 401, "Missing API key");
            return;
        }

        // Real validation against the api_keys table
        ApiKeyEntity keyEntity = channelRepository.getApiKeyByKey(apiKey);
        if (keyEntity == null) {
            log.warn("Invalid API key for path: {}", path);
            writeError(httpResponse, 401, "Invalid API key");
            return;
        }
        if (keyEntity.getStatus() == null || keyEntity.getStatus() != 1) {
            log.warn("Disabled API key [{}] for path: {}", keyEntity.getName(), path);
            writeError(httpResponse, 403, "API key is disabled");
            return;
        }
        if (isExpired(keyEntity.getExpiresAt())) {
            log.warn("Expired API key [{}] for path: {}", keyEntity.getName(), path);
            writeError(httpResponse, 403, "API key is expired");
            return;
        }
        if (keyEntity.getQuotaLimit() != null && keyEntity.getQuotaLimit() > 0
                && keyEntity.getQuotaUsed() != null && keyEntity.getQuotaUsed() >= keyEntity.getQuotaLimit()) {
            log.warn("Quota exceeded for API key [{}]: used={}/limit={}",
                    keyEntity.getName(), keyEntity.getQuotaUsed(), keyEntity.getQuotaLimit());
            writeError(httpResponse, 429, "API key quota exceeded");
            return;
        }
        // 拉取可访问模型只读配置，速率令牌留给实际模型调用。
        boolean listingModels = "GET".equals(httpRequest.getMethod()) && ACCESSIBLE_MODELS_PATH.equals(path);
        if (!listingModels && !rateLimitService.tryAcquire(apiKey, keyEntity.getRateLimit())) {
            log.warn("Rate limit exceeded for API key [{}]: {} req/min",
                    keyEntity.getName(), keyEntity.getRateLimit());
            writeError(httpResponse, 429, "API key rate limit exceeded");
            return;
        }

        // Attach validated key info for downstream use
        httpRequest.setAttribute("apiKey", apiKey);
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

    /**
     * 判断 Key 是否已过有效期。
     * 兼容多种日期格式；为空视为永不过期；格式解析失败也视为有效
     * —— 过期判断失败属于配置问题，不应升级为鉴权拒绝（宁可放行不误杀）。
     */
    private boolean isExpired(String expiresAt) {
        if (expiresAt == null || expiresAt.trim().isEmpty()) {
            return false;
        }
        for (DateTimeFormatter fmt : DATE_FORMATS) {
            try {
                return LocalDateTime.parse(expiresAt.trim(), fmt).isBefore(LocalDateTime.now());
            } catch (DateTimeParseException ignored) {}
        }
        return false; // 无法解析的过期时间 → 视为有效（配置问题，不作为鉴权失败）
    }

    /**
     * 鉴权失败的统一出口：直接写 OpenAI 风格错误 JSON（type=authentication_error），
     * 不进入下游链路。status 由调用方按状态机给定（401/403/429）。
     */
    private void writeError(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.getWriter().write(
                "{\"error\":{\"message\":\"" + message + "\",\"type\":\"authentication_error\"}}");
    }
}
