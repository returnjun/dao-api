package daoha.top.trigger.http.gateway;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import daoha.top.cases.gateway.IProxyService;
import daoha.top.domain.channel.model.entity.ApiKeyEntity;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.parser.Feature;

import java.util.List;
import java.util.Map;

/**
 * 网关数据面 HTTP 入口（多协议 LLM 代理）。
 * <p>
 * trigger 适配层：只做协议入口路由与流式/非流式分流判定，不含业务编排——
 * 转发逻辑统一委托应用层 {@link IProxyService}（用例编排：协议检测、安全扫描、
 * 语义缓存、渠道调度、日志落库均在 case/domain 层完成）。
 * <p>
 * 支持 OpenAI JSON 请求与 Anthropic Messages。音频传输暂未实现。
 * /v1/models 在生产环境按项目密钥过滤。
 * 鉴权由 {@code ApiKeyAuthFilter} 在进入本层之前完成（401/403/429）。
 *
 * @author daohaha
 */
@Slf4j
@RestController
public class GatewayController {

    private final IProxyService proxyService;

    public GatewayController(IProxyService proxyService) {
        this.proxyService = proxyService;
    }

    /** Messages、Chat、Responses 与传统补全共用流式入口。 */
    @PostMapping({"/v1/chat/completions", "/v1/responses", "/v1/messages", "/v1/completions"})
    public Object generateText(@RequestBody(required = false) String body, HttpServletRequest request, HttpServletResponse response) {
        if (requestsStream(body, request.getHeader("Accept"))) {
            proxyService.forwardStream(body, request, response);
            return null;
        }
        return proxyService.forward(body, request, response);
    }

    /** 优先采用请求体顶层的显式选择。仅在省略 stream 时接受客户端主动声明的 SSE。 */
    static boolean requestsStream(String body, String accept) {
        try {
            var json = JSON.parseObject(body, Feature.DisableSpecialKeyDetect);
            if (json == null) return false;
            if (json.containsKey("stream")) return Boolean.TRUE.equals(json.get("stream"));
            if (accept == null) return false;
            return MediaType.parseMediaTypes(accept).stream().anyMatch(media ->
                    "text".equalsIgnoreCase(media.getType()) && "event-stream".equalsIgnoreCase(media.getSubtype())
                            && media.getQualityValue() > 0);
        } catch (RuntimeException ignored) {
            // 与其他 JSON 端点共享应用层的请求校验和协议错误格式。
            return false;
        }
    }

    @PostMapping({"/v1/embeddings", "/v1/images/generations", "/v1/moderations"})
    public Object generateJson(@RequestBody(required = false) String body, HttpServletRequest request, HttpServletResponse response) {
        return proxyService.forward(body, request, response);
    }

    /** Multipart 和二进制响应不能交给 JSON 文本链路处理。 */
    @PostMapping({"/v1/audio/transcriptions", "/v1/audio/speech"})
    public ResponseEntity<?> unsupportedAudio() {
        return ResponseEntity.status(501).body(Map.of("error", Map.of("type", "unsupported_endpoint",
                "message", "Audio transport is not available on this gateway")));
    }

    /** 生产环境与 /models/accessible 返回同一授权目录。 */
    @GetMapping("/v1/models")
    public Object models(@RequestAttribute(value = "apiKeyEntity", required = false) ApiKeyEntity apiKey) {
        if (apiKey != null) return accessibleModels(apiKey);
        try {
            return modelList(proxyService.listModels(null));
        } catch (Exception e) {
            log.warn("Failed to aggregate models from channels ({})", e.getClass().getSimpleName());
            return modelList(List.of());
        }
    }

    /** 查询当前 API Key 的可访问模型。 */
    @GetMapping("/v1/models/accessible")
    public ResponseEntity<Map<String, Object>> accessibleModels(@RequestAttribute("apiKeyEntity") ApiKeyEntity apiKey) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(modelList(proxyService.listModels(apiKey)));
    }

    /** 对指定模型发起真实调用，返回测试结果和耗时。 */
    @PostMapping(value = "/v1/models/test", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Object testModel(@RequestBody Map<String, Object> body,
                            @RequestAttribute("apiKeyEntity") ApiKeyEntity apiKey,
                            HttpServletRequest request, HttpServletResponse response) {
        return proxyService.testModel(body, apiKey, request, response);
    }

    private Map<String, Object> modelList(List<String> modelIds) {
        return Map.of("object", "list", "data", modelIds.stream()
                .map(id -> Map.of("id", id, "object", "model", "owned_by", "waliapi"))
                .toList());
    }

    /** 健康检查端点（在过滤器白名单中，免鉴权）。 */
    @GetMapping({"/health", "/api/v1/health"})
    public Object health() {
        return java.util.Map.of("status", "ok", "service", "dao-api", "version", "1.0.0");
    }

}
