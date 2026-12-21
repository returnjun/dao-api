package daoha.top.cases.gateway;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import daoha.top.api.dto.ModelTestChannelDTO;
import daoha.top.cases.channel.ChannelModelCapabilities;
import daoha.top.api.dto.TestModelResultDTO;
import daoha.top.domain.channel.adapter.repository.IChannelRepository;
import daoha.top.domain.channel.model.entity.ApiKeyEntity;
import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.channel.service.IDispatcher;
import daoha.top.domain.stats.adapter.repository.IStatsRepository;
import daoha.top.domain.channel.service.dispatcher.ModelRoutingPolicy;
import daoha.top.domain.gateway.model.entity.ProxyRequestEntity;
import daoha.top.domain.gateway.model.entity.ProxyResponseEntity;
import daoha.top.domain.gateway.model.entity.SemanticCacheEntity;
import daoha.top.domain.gateway.model.valobj.ModelTestTypeVO;
import daoha.top.domain.gateway.model.valobj.GatewayEndpoint;
import daoha.top.domain.protocol.service.protocol.MessagesError;
import daoha.top.domain.gateway.model.valobj.UpstreamHttpException;
import daoha.top.domain.gateway.service.IGatewayService;
import daoha.top.domain.gateway.service.billing.BillingException;
import daoha.top.domain.gateway.service.billing.BillingService;
import daoha.top.domain.gateway.service.billing.TokenUsage;
import daoha.top.domain.gateway.service.cache.SemanticCacheService;
import daoha.top.cases.security.GatewayAudit;
import daoha.top.cases.security.RequestJournal;
import daoha.top.cases.security.SecurityPolicyService;
import daoha.top.cases.security.StreamAuditBuffer;
import daoha.top.domain.log.model.entity.RequestLogEntity;
import daoha.top.domain.protocol.model.valobj.ProtocolFormatVO;
import daoha.top.domain.protocol.service.protocol.ProtocolDetector;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 网关转发用例（数据面核心编排）。
 * <p>
 * case 应用层：编排一次 LLM 代理请求的完整生命周期——
 * 协议检测（OpenAI/Anthropic）→ 请求体解析与 API Key 授权域校验（allowedModels）
 * → 安全扫描（可拦截 403）→ 语义缓存查/存 → 委托领域层网关服务执行路由计划
 * （渠道故障切换）→ 配额累计 → 请求日志落库。trigger 层只做入口分流，全部
 * 业务规则收敛于此与 domain 层。
 * <p>
 * 对齐 Rust 版：非流式响应带 X-WaliAPI-Cache 头标识缓存命中；流式请求
 * 不走缓存，按上游实际报告的 Token 计入配额，未报告用量则按一次计。
 *
 * @author daohaha
 */
@Slf4j
@Service
public class ProxyServiceCase implements IProxyService {

    private final IGatewayService proxyService;
    private final IDispatcher dispatcher;
    private final IChannelRepository channelRepository;
    private final SecurityPolicyService policy;
    private final RequestJournal journal;
    private final SemanticCacheService semanticCacheService;
    private final BillingService billing;
    private final IStatsRepository stats;

    public ProxyServiceCase(IGatewayService proxyService,
                            IDispatcher dispatcher,
                            IChannelRepository channelRepository,
                            SecurityPolicyService policy,
                            RequestJournal journal,
                            SemanticCacheService semanticCacheService,
                            BillingService billing, IStatsRepository stats) {
        this.proxyService = proxyService;
        this.dispatcher = dispatcher;
        this.channelRepository = channelRepository;
        this.policy = policy;
        this.journal = journal;
        this.semanticCacheService = semanticCacheService;
        this.billing = billing;
        this.stats = stats;
    }

    @Override
    public List<String> listModels(ApiKeyEntity apiKey) {
        List<String> models = dispatcher.listModels(apiKey);
        if (apiKey == null || !apiKey.hasUsdBudget()) return models;
        var pricedModels = billing.listModelPrices().stream().map(price -> price.model())
                .collect(java.util.stream.Collectors.toSet());
        return models.stream().filter(pricedModels::contains).toList();
    }

    @Override
    public List<ModelTestChannelDTO> listModelTestChannels() {
        Map<String, Map<String, TestModelResultDTO>> history = new HashMap<>();
        for (var sample : stats.getLatestChannelTests()) {
            Integer status = sample.statusCode();
            if (status == null) continue;
            var result = TestModelResultDTO.builder().model(sample.model()).channelId(sample.channelId())
                    .type(sample.protocol()).upstreamModel(sample.upstreamModel()).testedAt(sample.testedAt())
                    .statusCode(status).success(status >= 200 && status < 300)
                    .durationMs(sample.durationMs()).traceId(sample.traceId()).build();
            history.computeIfAbsent(sample.channelId(), ignored -> new HashMap<>()).put(sample.model(), result);
        }
        return channelRepository.getAllChannels().stream()
                .map(channel -> ModelTestChannelDTO.builder()
                        .id(channel.getId())
                        .name(channel.getName())
                        .type(channel.getType() != null ? channel.getType().getValue() : null)
                        .status(channel.getStatus())
                        .models(channel.configuredModelNames())
                        .capabilities(ChannelModelCapabilities.describe(channel, channel.configuredModelNames()))
                        .latestTests(matchingTests(channel, history.get(channel.getId())))
                        .build())
                .toList();
    }

    private static Map<String, TestModelResultDTO> matchingTests(ChannelEntity channel, Map<String, TestModelResultDTO> tests) {
        if (tests == null) return Map.of();
        Map<String, TestModelResultDTO> results = new HashMap<>();
        for (String name : channel.configuredModelNames()) {
            var previous = tests.get(name);
            if (previous != null && channel.upstreamModel(name).equals(previous.getUpstreamModel())) results.put(name, previous);
        }
        return results;
    }

    @Override
    public Object testModel(Map<String, Object> body, ApiKeyEntity apiKey,
                            HttpServletRequest request, HttpServletResponse response) {
        return testModel(body, apiKey, null, request, response);
    }

    @Override
    public Object testChannelModel(String channelId, Map<String, Object> body,
                                   HttpServletRequest request, HttpServletResponse response) {
        return testModel(body, null, channelId, request, response);
    }

    private Object testModel(Map<String, Object> body, ApiKeyEntity apiKey, String channelId,
                             HttpServletRequest request, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        response.setContentType("application/json");
        Object typeValue = body.getOrDefault("type", channelId == null ? ModelTestTypeVO.CHAT.getValue() : "auto");
        boolean auto = channelId != null && "auto".equals(typeValue);
        ModelTestTypeVO type = typeValue instanceof String value ? ModelTestTypeVO.fromValue(value) : null;
        if (!(body.get("model") instanceof String model) || model.isBlank() || (!auto && type == null)) {
            response.setStatus(400);
            return errorResponse("请提供模型名称和有效的测试方式", "invalid_request_error");
        }
        ChannelEntity channel = null;
        if (channelId != null) {
            channel = channelRepository.getChannel(channelId);
            if (channel == null) {
                response.setStatus(404);
                return errorResponse("测试渠道不存在", "invalid_request_error");
            }
            if (!Integer.valueOf(1).equals(channel.getStatus())) {
                response.setStatus(409);
                return errorResponse("渠道已停用，请启用后再测试", "invalid_request_error");
            }
            if (!channel.configuredModelNames().contains(model)) {
                response.setStatus(404);
                return errorResponse("所选渠道未配置该模型", "invalid_request_error");
            }
            if (auto) {
                var capability = ChannelModelCapabilities.infer(channel, model);
                type = ModelTestTypeVO.fromValue(capability.testType());
                if (!capability.autoTest() || type == null) {
                    response.setStatus(422);
                    return errorResponse("已跳过自动测试。" + capability.note(), "unsupported_model_test");
                }
            }
        } else if (apiKey == null && !dispatcher.listModels(null).contains(model)) {
            response.setStatus(404);
            return errorResponse("已启用渠道中没有该模型", "invalid_request_error");
        }
        return forward(JSON.toJSONString(type.createBody(model)), request, response, apiKey, type, channel);
    }

    /**
     * 同步（非流式）转发主流程。
     * <p>
     * 响应语义：200 上游成功体；400 请求体非法或缺 model；403 安全拦截或
     * Key 的 allowedModels 授权域不通过；上游失败透传其状态码（无状态码时 502）。
     * <p>
     * 业务规则：
     * <ul>
     *   <li>语义缓存仅作用于非流式请求；命中时响应头 X-WaliAPI-Cache=hit、
     *       渠道归属记为 semantic-cache，并照常落请求日志；</li>
     *   <li>配额按上游 totalTokens 累计（无 token 信息时按 1 计，保证可观测下限）；</li>
     *   <li>缓存查找失败降级为直接走网关，绝不因缓存故障阻断正常转发。</li>
     * </ul>
     */
    @Override
    public Object forward(String body, HttpServletRequest request, HttpServletResponse response) {
        ApiKeyEntity apiKey = (ApiKeyEntity) request.getAttribute("apiKeyEntity");
        return forward(body, request, response, apiKey, null, null);
    }

    private record Prepared(JSONObject json, String model, ProtocolFormatVO protocol, String trace,
                            GatewayAudit audit, ProxyRequestEntity request, List<ChannelEntity> routes) {}

    private static final class Rejected extends RuntimeException {
        final int status;
        final String type;

        Rejected(int status, String type, String message) {
            super(message);
            this.status = status;
            this.type = type;
        }
    }

    private Rejected deny(HttpServletRequest request, String reason, int status, String type, String message) {
        request.setAttribute("daoapi.denial", reason);
        return new Rejected(status, type, message);
    }

    /** 同步、SSE、管理台测试共享授权和拦截入口，先检查后路由。 */
    private Prepared prepare(String body, HttpServletRequest request, ApiKeyEntity key, ModelTestTypeVO test,
                             boolean stream, long start) {
        Map<String, String> headers = extractHeaders(request);
        ProtocolFormatVO protocol = test == null ? ProtocolDetector.detect(request.getServletPath(), headers, body)
                : test == ModelTestTypeVO.RESPONSES ? ProtocolFormatVO.RESPONSES : ProtocolFormatVO.OPENAI;
        JSONObject parsed;
        try {
            parsed = JSON.parseObject(body, com.alibaba.fastjson.parser.Feature.DisableSpecialKeyDetect);
        } catch (RuntimeException invalid) {
            throw new Rejected(400, "invalid_request_error", "Invalid JSON body");
        }
        if (parsed == null || !(parsed.get("model") instanceof String model) || !ModelRoutingPolicy.validModel(model)) {
            throw new Rejected(400, "invalid_request_error", "Invalid or missing model");
        }
        if (key != null && !key.allowsModel(model)) {
            throw deny(request, "MODEL_FORBIDDEN", 403, "authentication_error", "API key cannot use this model");
        }
        GatewayEndpoint endpoint = test == null ? GatewayEndpoint.fromPath(request.getServletPath()) : null;
        if (parsed.containsKey("stream") && !(parsed.get("stream") instanceof Boolean)) {
            throw new Rejected(400, "invalid_request_error", "stream must be a boolean");
        }
        if (Boolean.TRUE.equals(parsed.get("stream")) && !stream) {
            throw new Rejected(400, "invalid_request_error", "Streaming is unsupported on this endpoint");
        }
        if (stream) parsed.put("stream", true);
        Map<String, String> upstreamHeaders = new HashMap<>();
        if (endpoint == GatewayEndpoint.MESSAGES) {
            if (!(parsed.get("messages") instanceof List<?> messages) || messages.isEmpty()
                    || !(parsed.get("max_tokens") instanceof Number limit) || limit.longValue() < 1
                    || limit.doubleValue() != limit.longValue()) {
                throw new Rejected(400, "invalid_request_error", "Expected messages and a positive integer max_tokens");
            }
            String version = headers.get("anthropic-version");
            String beta = headers.get("anthropic-beta");
            if (version != null && !version.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")
                    || beta != null && !beta.matches("[a-zA-Z0-9 _.,-]{1,2048}")) {
                throw new Rejected(400, "invalid_request_error", "Invalid Anthropic headers");
            }
            if (version != null) upstreamHeaders.put("anthropic-version", version);
            if (beta != null) upstreamHeaders.put("anthropic-beta", beta);
        }
        boolean restricted = key != null && key.getAllowedChannels() != null && !key.getAllowedChannels().isEmpty();
        boolean cacheCandidate = key != null && !stream && endpoint == GatewayEndpoint.CHAT
                && semanticCacheService.isEnabled() && safeToCache(parsed);
        List<ChannelEntity> routes = List.of();
        if (restricted || cacheCandidate) {
            routes = ModelRoutingPolicy.candidates(channelRepository.getEnabledModelConfigurations(), model,
                    key.getAllowedChannels());
            if (restricted && routes.isEmpty()) {
                throw deny(request, "CHANNEL_FORBIDDEN", 403, "authentication_error", "No authorized channel for this model");
            }
        }
        String trace = request.getAttribute("daoapi.traceId") instanceof String id
                ? id : UUID.randomUUID().toString().replace("-", "");
        GatewayAudit audit;
        JSONObject checked;
        try {
            audit = policy.begin();
            checked = audit.inspectRequest(parsed);
        } catch (RuntimeException error) {
            log.error("Cannot apply security policy trace={} type={}", trace, error.getClass().getSimpleName());
            throw deny(request, "SECURITY_UNAVAILABLE", 503, "security_error", "Security policy unavailable");
        }
        if (audit.denied()) {
            Rejected rejection = securityDenial(request, audit);
            RequestLogEntity entry = buildLogEntry(trace, key == null ? null : key.getId(), null, null, model,
                    null, protocol, stream, rejection.status, 0, 0, 0, System.currentTimeMillis() - start,
                    request.getRemoteAddr(), rejection.getMessage(), false);
            audit.record(journal, entry, null, null);
            throw rejection;
        }
        ProxyRequestEntity proxy = ProxyRequestEntity.builder().model(model).body(checked).traceId(trace)
                .endpoint(endpoint).headers(upstreamHeaders)
                .stream(stream).protocolType(protocol.getValue()).modelTestType(test).build();
        // 计价资格和输出上限先于缓存查询，真正预扣仍只发生在上游调用前。
        proxy.setBillingQuote(billing.quote(key, proxy, request.getServletPath()));
        return new Prepared(checked, model, protocol, trace, audit, proxy, cacheCandidate ? routes : List.of());
    }

    // Tool identifiers belong to a single conversation. Replaying them can duplicate side effects.
    static boolean safeToCache(JSONObject body) {
        if (body.containsKey("tools") || body.containsKey("functions") || body.containsKey("tool_choice")
                || body.containsKey("function_call") || body.containsKey("previous_response_id")
                || !(body.get("messages") instanceof List<?> messages)) return false;
        return messages.stream().allMatch(item -> item instanceof Map<?, ?> m
                && !m.containsKey("tool_calls") && !m.containsKey("function_call")
                && !"tool".equals(m.get("role")) && !"function".equals(m.get("role")));
    }

    private Rejected securityDenial(HttpServletRequest request, GatewayAudit audit) {
        return audit.unavailable()
                ? deny(request, "SECURITY_UNAVAILABLE", 503, "security_error", "Security policy unavailable")
                : deny(request, "SECURITY_BLOCKED", 403, "security_error", "Blocked by gateway security policy");
    }

    private Object forward(String body, HttpServletRequest request, HttpServletResponse response,
                           ApiKeyEntity keyEntity, ModelTestTypeVO testType, ChannelEntity testChannel) {
        long start = System.currentTimeMillis();
        response.setContentType("application/json");
        Prepared prepared;
        try {
            prepared = prepare(body, request, keyEntity, testType, false, start);
        } catch (Rejected e) {
            response.setStatus(e.status);
            return clientError(request, e.status, e.getMessage(), e.type);
        } catch (BillingException e) {
            request.setAttribute("daoapi.denial", e.type().toUpperCase(java.util.Locale.ROOT));
            response.setStatus(e.status());
            return clientError(request, e.status(), e.getMessage(), e.type());
        }
        String model = prepared.model();
        String traceId = prepared.trace();
        GatewayAudit audit = prepared.audit();
        ProxyRequestEntity proxyRequest = prepared.request();
        String checkedBody = prepared.json().toJSONString();
        String apiKeyId = keyEntity == null ? null : keyEntity.getId();

        // 仅缓存无风险、无敏感内容的非流式响应，按调用身份、授权渠道和接口隔离。
        String cacheKey = null;
        if (!prepared.routes().isEmpty() && audit.cacheable(checkedBody)) {
            cacheKey = SemanticCacheService.buildKey(apiKeyId, request.getServletPath(), prepared.routes(), checkedBody);
        }
        SemanticCacheEntity cached = cacheKey == null ? null : semanticCacheService.lookup(cacheKey);
        boolean cacheHit = cached != null && cached.getResponseBody() != null;
        ProxyResponseEntity result;
        try {
            if (cacheHit) {
                response.setHeader("X-WaliAPI-Cache", "hit");
                result = ProxyResponseEntity.builder().channelId("semantic-cache").channelName("semantic-cache")
                        .upstreamModel(model).success(true).statusCode(200).body(cached.getResponseBody())
                        .promptTokens(cached.getPromptTokens()).completionTokens(cached.getCompletionTokens())
                        .totalTokens(cached.getTotalTokens()).build();
            } else {
                result = testChannel != null ? proxyService.testChannelModel(proxyRequest, testChannel)
                        : proxyService.forward(proxyRequest, keyEntity != null ? keyEntity.getAllowedChannels() : null);
            }
        } catch (BillingException e) {
            recordDeniedRetry(prepared, request, apiKeyId, false, start, e);
            request.setAttribute("daoapi.denial", e.type().toUpperCase(java.util.Locale.ROOT));
            response.setStatus(e.status());
            return clientError(request, e.status(), e.getMessage(), e.type());
        }

        // 上游已经发生的用量须计费，即使随后响应被策略拦截。
        if (!cacheHit && result.isSuccess() && apiKeyId != null) {
            incrementQuota(apiKeyId, result.getTotalTokens());
        }
        String output = result.isSuccess() ? audit.inspectResponse(result.getBody()) : null;
        Rejected rejection = audit.denied() ? securityDenial(request, audit) : null;
        if (!cacheHit && cacheKey != null && audit.cacheable(output)) {
            semanticCacheService.store(model, cacheKey, output,
                    result.getPromptTokens(), result.getCompletionTokens(), result.getTotalTokens());
        }
        long duration = testType != null ? result.getDurationMs() : System.currentTimeMillis() - start;
        int status = rejection != null ? rejection.status : result.getStatusCode() > 0 ? result.getStatusCode() : 502;
        String error = rejection != null ? rejection.getMessage() : result.isSuccess() ? null : failureSummary(prepared, status);
        RequestLogEntity entry = buildLogEntry(traceId, apiKeyId, result.getChannelId(), result.getChannelName(),
                model, result.getUpstreamModel(), prepared.protocol(), false, status, result.getPromptTokens(),
                result.getCompletionTokens(), result.getTotalTokens(), duration, request.getRemoteAddr(), error, result.isRetry());
        entry.setAttempts(proxyRequest.getAttempts());
        if (proxyRequest.getEndpoint() != null) entry.setMode(proxyRequest.getEndpoint().name().toLowerCase(java.util.Locale.ROOT));
        if (testType != null) {
            entry.setMode("model_test");
            entry.setApiKeyName(keyEntity != null ? keyEntity.getName() : "管理台");
        }
        audit.record(journal, entry, checkedBody, output);
        if (rejection != null) {
            response.setStatus(status);
            return clientError(request, rejection.status, error, rejection.type);
        }
        if (testType != null) {
            boolean selected = result.getChannelId() != null;
            return TestModelResultDTO.builder().model(model).type(testType.getValue())
                    .success(result.isSuccess()).statusCode(status).durationMs(selected ? duration : null)
                    .channelId(result.getChannelId()).channelName(result.getChannelName()).upstreamModel(result.getUpstreamModel())
                    .message(selected ? result.getErrorMessage() : "没有可用渠道").traceId(traceId)
                    .testedAt(java.time.Instant.now().toString()).build();
        }
        response.setStatus(status);
        return result.isSuccess() ? output : upstreamError(prepared.protocol(), status, result.getErrorCode(), result.getParameter(), traceId);
    }

    private void incrementQuota(String keyId, long tokens) {
        try {
            channelRepository.incrementQuotaUsed(keyId, Math.max(1, tokens));
        } catch (RuntimeException error) {
            log.warn("Quota update failed keyId={} type={}", keyId, error.getClass().getSimpleName());
        }
    }

    @Override
    public void forwardStream(String body, HttpServletRequest request, HttpServletResponse response) {
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        long start = System.currentTimeMillis();
        ApiKeyEntity keyEntity = (ApiKeyEntity) request.getAttribute("apiKeyEntity");
        Prepared prepared;
        try {
            prepared = prepare(body, request, keyEntity, null, true, start);
        } catch (Rejected e) {
            writeStreamRequestError(request, response, e.status, e.getMessage(), e.type);
            return;
        } catch (BillingException e) {
            request.setAttribute("daoapi.denial", e.type().toUpperCase(java.util.Locale.ROOT));
            writeStreamRequestError(request, response, e.status(), e.getMessage(), e.type());
            return;
        }

        String apiKeyId = keyEntity == null ? null : keyEntity.getId();
        boolean namedEvents = prepared.protocol() == ProtocolFormatVO.RESPONSES || prepared.protocol() == ProtocolFormatVO.ANTHROPIC;
        StreamUsage events = new StreamUsage();
        StreamAuditBuffer buffer = new StreamAuditBuffer();
        final ProxyResponseEntity[] channel = new ProxyResponseEntity[1];
        try {
            response.setContentType("text/event-stream");
            response.setHeader("Cache-Control", "no-store, no-transform");
            response.setHeader("X-Accel-Buffering", "no");
            PrintWriter writer = response.getWriter();
            proxyService.forwardStream(prepared.request(),
                    keyEntity != null ? keyEntity.getAllowedChannels() : null,
                    selected -> channel[0] = selected,
                    chunk -> {
                        if (prepared.audit().capturesStream()) buffer.accept(chunk);
                        String header = events.accept(chunk, namedEvents);
                        if (!header.isEmpty()) writer.write(header);
                        writer.write("data: " + chunk + "\n\n");
                        // checkError also flushes. Abort the blocking upstream read on downstream disconnect.
                        if (writer.checkError()) throw new java.util.concurrent.CancellationException("client_disconnected");
                    },
                    error -> {
                        boolean committed = response.isCommitted();
                        if (error instanceof BillingException e && !committed) {
                            recordDeniedRetry(prepared, request, apiKeyId, true, start, e);
                            request.setAttribute("daoapi.denial", e.type().toUpperCase(java.util.Locale.ROOT));
                            writeStreamRequestError(request, response, e.status(), e.getMessage(), e.type());
                            return;
                        }
                        UpstreamHttpException upstream = error instanceof UpstreamHttpException e ? e : null;
                        int status = upstream == null ? 502 : upstream.status();
                        log.warn("Stream failed trace={} status={} type={}", prepared.trace(), status, error.getClass().getSimpleName());
                        recordStream(prepared, request, apiKeyId, channel[0], buffer, events, start, status);
                        if (status == 499) return;
                        String failure = upstreamError(prepared.protocol(), status, upstream == null ? null : upstream.errorCode(),
                                upstream == null ? null : upstream.parameter(), prepared.trace());
                        if (!committed) {
                            response.setStatus(status);
                            response.setContentType("application/json");
                            writer.write(failure);
                        } else if (!writer.checkError()) {
                            // Never advertise a successful terminal frame after a partial failure.
                            if (namedEvents) writer.write("event: error\n");
                            writer.write("data: " + failure + "\n\n");
                            writer.flush();
                        }
                    },
                    () -> {
                        if (!namedEvents && !writer.checkError()) {
                            writer.write("data: [DONE]\n\n");
                            writer.flush();
                        }
                        boolean failed = namedEvents && !events.finished;
                        recordStream(prepared, request, apiKeyId, channel[0], buffer, events, start, failed ? 502 : 200);
                        if (!failed && apiKeyId != null) incrementQuota(apiKeyId, events.usage.total());
                    }
            );
        } catch (IOException e) {
            log.warn("Stream write failed trace={}", prepared.trace());
        }
    }

    /** A new reservation can fail after a transient upstream error. Keep the actual attempts only. */
    private void recordDeniedRetry(Prepared prepared, HttpServletRequest request, String keyId,
                                   boolean stream, long start, BillingException error) {
        var attempts = prepared.request().getAttempts();
        if (attempts.isEmpty()) return;
        var last = attempts.get(attempts.size() - 1);
        RequestLogEntity entry = buildLogEntry(prepared.trace(), keyId, last.channelId(), last.channelName(),
                prepared.model(), last.upstreamModel(), prepared.protocol(), stream, error.status(),
                0, 0, 0, System.currentTimeMillis() - start, request.getRemoteAddr(), error.type(), attempts.size() > 1);
        if (prepared.request().getEndpoint() != null) entry.setMode(prepared.request().getEndpoint().name().toLowerCase(java.util.Locale.ROOT));
        entry.setAttempts(attempts);
        prepared.audit().record(journal, entry, prepared.json().toJSONString(), null);
    }

    private void recordStream(Prepared prepared, HttpServletRequest request, String keyId, ProxyResponseEntity meta,
                              StreamAuditBuffer buffer, StreamUsage events, long start, int status) {
        prepared.audit().auditStream(buffer);
        RequestLogEntity entry = buildLogEntry(prepared.trace(), keyId, meta == null ? null : meta.getChannelId(),
                meta == null ? null : meta.getChannelName(), prepared.model(), meta == null ? null : meta.getUpstreamModel(),
                prepared.protocol(), true, status, events.usage.input(), events.usage.output(),
                events.usage.total(), System.currentTimeMillis() - start, request.getRemoteAddr(),
                status == 200 ? null : failureSummary(prepared, status), meta != null && meta.isRetry());
        entry.setMode(prepared.request().getEndpoint().name().toLowerCase(java.util.Locale.ROOT));
        entry.setAttempts(prepared.request().getAttempts());
        prepared.audit().record(journal, entry, prepared.json().toJSONString(), null);
    }

    private static String failureSummary(Prepared prepared, int status) {
        var attempts = prepared.request().getAttempts();
        if (attempts.isEmpty()) return "Gateway HTTP " + status;
        var last = attempts.get(attempts.size() - 1);
        return "HTTP " + status + (last.errorCode() == null ? "" : " · " + last.errorCode())
                + (last.parameter() == null ? "" : " · " + last.parameter());
    }

    /** 用量帧在输出前解析，客户端断开也不漏掉已经产生的用量。 */
    static final class StreamUsage {
        boolean finished;
        final TokenUsage usage = new TokenUsage();

        String accept(String data, boolean namedEvents) {
            if (!namedEvents) {
                usage.observe(data);
                return "";
            }
            JSONObject event = JSON.parseObject(data);
            String type = event.getString("type");
            if (type == null || !type.matches("[a-zA-Z0-9_.-]+")) return "";
            if ("message_start".equals(type) || "message_delta".equals(type)
                    || "response.completed".equals(type) || "response.incomplete".equals(type)) usage.observe(event);
            if ("message_stop".equals(type) || "response.completed".equals(type)
                    || "response.incomplete".equals(type)) finished = true;
            return "event: " + type + "\n";
        }
    }

    /** 在提交 SSE 响应前返回 JSON 错误。 */
    private void writeStreamRequestError(HttpServletRequest request, HttpServletResponse response, int status, String message, String type) {
        try {
            response.setStatus(status);
            response.setContentType("application/json");
            response.getWriter().write(clientError(request, status, message, type));
        } catch (IOException e) {
            log.debug("Failed to write streaming request error");
        }
    }

    /** 收集全部请求头并统一小写化键名，供协议检测（含无差别大小写头匹配）使用。 */
    private Map<String, String> extractHeaders(HttpServletRequest request) {
        Map<String, String> headers = new HashMap<>();
        var headerNames = request.getHeaderNames();
        while (headerNames.hasMoreElements()) {
            String name = headerNames.nextElement();
            headers.put(name.toLowerCase(), request.getHeader(name));
        }
        return headers;
    }

    private RequestLogEntity buildLogEntry(
            String id, String apiKeyId, String channelId, String channelName, String model, String upstreamModel,
            ProtocolFormatVO protocol, boolean isStream, int statusCode, long promptTokens, long completionTokens,
            long totalTokens, long durationMs, String clientIp, String errorMessage, boolean retry) {
        return RequestLogEntity.builder()
                .id(id)
                .apiKeyId(apiKeyId)
                .channelId(channelId)
                .channelName(channelName)
                .model(model)
                .upstreamModel(upstreamModel)
                .mode("chat")
                .protocolType(protocol != null ? protocol.getValue() : null)
                .stream(isStream)
                .retry(retry)
                .statusCode(statusCode)
                .promptTokens(promptTokens)
                .completionTokens(completionTokens)
                .totalTokens(totalTokens)
                .durationMs(durationMs)
                .clientIp(clientIp)
                .errorMessage(errorMessage)
                .traceId(id)
                .createdAt(java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")))
                .build();
    }

    /** 构造 OpenAI 风格错误 JSON（{error:{message,type}}），type 标识错误类别（invalid_request/authentication/security/upstream_error）。 */
    private String clientError(HttpServletRequest request, int status, String message, String type) {
        if ("/v1/messages".equals(request.getServletPath())) {
            return MessagesError.encode(status, message, (String) request.getAttribute("daoapi.traceId"));
        }
        return errorResponse(message, type);
    }

    private static String upstreamError(ProtocolFormatVO protocol, int status, String code, String parameter, String traceId) {
        if (protocol == ProtocolFormatVO.ANTHROPIC) {
            String reason = code == null ? "upstream_error" : code;
            return MessagesError.encode(status, reason + (parameter == null ? "" : " (parameter: " + parameter + ")"), traceId);
        }
        return upstreamError(status, code, parameter, traceId);
    }

    static String upstreamError(int status, String code, String parameter, String traceId) {
        // Only validated machine fields cross this boundary. Keep the original message private.
        JSONObject detail = new JSONObject();
        detail.put("type", status == 400 || status == 422 ? "invalid_request_error" : "upstream_error");
        detail.put("code", code == null ? "upstream_error" : code);
        if (parameter != null) detail.put("param", parameter);
        detail.put("message", "Upstream HTTP " + status + (parameter == null ? "" : " (parameter: " + parameter + ")"));
        JSONObject envelope = new JSONObject();
        envelope.put("error", detail);
        envelope.put("trace_id", traceId);
        return envelope.toJSONString();
    }

    private String errorResponse(String message, String type) {
        JSONObject error = new JSONObject();
        JSONObject errorDetail = new JSONObject();
        errorDetail.put("message", message);
        errorDetail.put("type", type);
        error.put("error", errorDetail);
        return error.toJSONString();
    }
}
