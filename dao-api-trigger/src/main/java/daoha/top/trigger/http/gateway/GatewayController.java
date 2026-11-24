package daoha.top.trigger.http.gateway;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter;
import daoha.top.cases.gateway.IProxyService;
import daoha.top.domain.channel.model.entity.ApiKeyEntity;

import java.util.List;
import java.util.Map;

/**
 * 网关数据面 HTTP 入口（多协议 LLM 代理）。
 * <p>
 * trigger 适配层：只做协议入口路由与流式/非流式分流判定，不含业务编排——
 * 转发逻辑统一委托应用层 {@link IProxyService}（用例编排：协议检测、安全扫描、
 * 语义缓存、渠道调度、日志落库均在 case/domain 层完成）。
 * <p>
 * 端点覆盖 OpenAI 全家桶（chat/completions/responses/embeddings/images/audio）
 * 与 Anthropic 的 /v1/messages；/v1/models 为动态聚合的公开端点（无需鉴权）。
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

    /**
     * OpenAI Chat Completions 入口。
     * <p>
     * 流式判定规则：优先看 Accept 头是否含 text/event-stream（SDK 常见做法）；
     * 其次对 body 做字符串包含探测（"stream" 与 "true" 同时出现）。命中即走
     * SSE 流式转发（方法返回 null，响应已直接写出），否则走同步转发并返回上游响应体。
     */
    @PostMapping("/v1/chat/completions")
    public Object chatCompletions(@RequestBody String body, HttpServletRequest request, HttpServletResponse response) {
        String accept = request.getHeader("Accept");
        if (accept != null && accept.contains("text/event-stream")) {
            forwardStream(body, request, response);
            return null;
        }
        // Check body for "stream": true
        if (body != null && body.contains("\"stream\"") && body.contains("true")) {
            forwardStream(body, request, response);
            return null;
        }
        return proxyService.forward(body, request, response);
    }

    /** OpenAI 文本补全入口：同步转发（流式由 body 的 stream 字段在应用层处理）。 */
    @PostMapping("/v1/completions")
    public Object completions(@RequestBody String body, HttpServletRequest request, HttpServletResponse response) {
        return proxyService.forward(body, request, response);
    }

    /** OpenAI Responses API 入口（新一代有状态接口）。 */
    @PostMapping("/v1/responses")
    public Object responses(@RequestBody String body, HttpServletRequest request, HttpServletResponse response) {
        return proxyService.forward(body, request, response);
    }

    /** Anthropic Messages API 入口（x-api-key 头在过滤器层已兼容）。 */
    @PostMapping("/v1/messages")
    public Object messages(@RequestBody String body, HttpServletRequest request, HttpServletResponse response) {
        return proxyService.forward(body, request, response);
    }

    /** OpenAI Embeddings 入口。 */
    @PostMapping("/v1/embeddings")
    public Object embeddings(@RequestBody String body, HttpServletRequest request, HttpServletResponse response) {
        return proxyService.forward(body, request, response);
    }

    /** OpenAI 图像生成入口。 */
    @PostMapping("/v1/images/generations")
    public Object images(@RequestBody String body, HttpServletRequest request, HttpServletResponse response) {
        return proxyService.forward(body, request, response);
    }

    /** OpenAI 语音转文本入口（multipart 上游格式原样透传）。 */
    @PostMapping("/v1/audio/transcriptions")
    public Object transcriptions(@RequestBody String body, HttpServletRequest request, HttpServletResponse response) {
        return proxyService.forward(body, request, response);
    }

    /** OpenAI 语音合成入口。 */
    @PostMapping("/v1/audio/speech")
    public Object speech(@RequestBody String body, HttpServletRequest request, HttpServletResponse response) {
        return proxyService.forward(body, request, response);
    }

    /** 动态模型列表（公开端点，无需鉴权）。 */
    @GetMapping("/v1/models")
    public Object models() {
        try {
            return modelList(proxyService.listModels(null));
        } catch (Exception e) {
            log.warn("Failed to aggregate models from channels", e);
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

    /**
     * SSE 流式转发：先写出 text/event-stream 响应头并 flush（让客户端尽早建立
     * 流式连接，避免被中间层缓冲），再委托应用层逐 chunk 推送。
     * emitter 的 300s 超时作为兜底，实际流生命周期由应用层回调驱动。
     */
    private void forwardStream(String body, HttpServletRequest request, HttpServletResponse response) {
        response.setContentType("text/event-stream");
        response.setHeader("Cache-Control", "no-cache");
        response.setHeader("Connection", "keep-alive");

        ResponseBodyEmitter emitter = new ResponseBodyEmitter(300000L);
        try {
            // Write SSE headers
            response.flushBuffer();
            proxyService.forwardStream(body, request, response);
        } catch (Exception e) {
            log.error("Stream forward error", e);
        }
    }
}
