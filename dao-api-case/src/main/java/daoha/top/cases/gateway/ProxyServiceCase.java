package daoha.top.cases.gateway;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import daoha.top.api.dto.ModelTestChannelDTO;
import daoha.top.api.dto.TestModelResultDTO;
import daoha.top.domain.channel.adapter.repository.IChannelRepository;
import daoha.top.domain.channel.model.entity.ApiKeyEntity;
import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.channel.service.IDispatcher;
import daoha.top.domain.gateway.model.entity.ProxyRequestEntity;
import daoha.top.domain.gateway.model.entity.ProxyResponseEntity;
import daoha.top.domain.gateway.model.entity.SemanticCacheEntity;
import daoha.top.domain.gateway.model.valobj.ModelTestTypeVO;
import daoha.top.domain.gateway.model.valobj.UpstreamHttpException;
import daoha.top.domain.gateway.service.IGatewayService;
import daoha.top.domain.gateway.service.billing.BillingException;
import daoha.top.domain.gateway.service.billing.BillingService;
import daoha.top.domain.gateway.service.cache.SemanticCacheService;
import daoha.top.domain.log.adapter.repository.ILogRepository;
import daoha.top.domain.log.model.entity.RequestLogEntity;
import daoha.top.domain.protocol.model.valobj.ProtocolFormatVO;
import daoha.top.domain.protocol.service.protocol.ProtocolDetector;
import daoha.top.domain.security.model.entity.SecurityScanResultEntity;
import daoha.top.domain.security.model.valobj.RiskLevelVO;
import daoha.top.domain.security.model.valobj.SecuritySettings;
import daoha.top.domain.security.service.ISecurityScanner;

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
 * 不走缓存（chunk 语义无法整单缓存），按次计数配额。
 *
 * @author daohaha
 */
@Slf4j
@Service
public class ProxyServiceCase implements IProxyService {

    private final IGatewayService proxyService;
    private final IDispatcher dispatcher;
    private final IChannelRepository channelRepository;
    private final ISecurityScanner securityScanner;
    private final SecuritySettings securitySettings;
    private final ILogRepository logRepository;
    private final SemanticCacheService semanticCacheService;
    private final BillingService billing;

    public ProxyServiceCase(IGatewayService proxyService,
                            IDispatcher dispatcher,
                            IChannelRepository channelRepository,
                            ISecurityScanner securityScanner,
                            SecuritySettings securitySettings,
                            ILogRepository logRepository,
                            SemanticCacheService semanticCacheService,
                            BillingService billing) {
        this.proxyService = proxyService;
        this.dispatcher = dispatcher;
        this.channelRepository = channelRepository;
        this.securityScanner = securityScanner;
        this.securitySettings = securitySettings;
        this.logRepository = logRepository;
        this.semanticCacheService = semanticCacheService;
        this.billing = billing;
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
        return channelRepository.getAllChannels().stream()
                .map(channel -> ModelTestChannelDTO.builder()
                        .id(channel.getId())
                        .name(channel.getName())
                        .type(channel.getType() != null ? channel.getType().getValue() : null)
                        .status(channel.getStatus())
                        .models(channel.configuredModelNames())
                        .build())
                .toList();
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
        Object typeValue = body.getOrDefault("type", ModelTestTypeVO.CHAT.getValue());
        ModelTestTypeVO type = typeValue instanceof String value ? ModelTestTypeVO.fromValue(value) : null;
        if (!(body.get("model") instanceof String model) || model.isBlank() || type == null) {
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
            if (!channel.configuredModelNames().contains(model)) {
                response.setStatus(404);
                return errorResponse("所选渠道未配置该模型", "invalid_request_error");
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
     *       渠道归属记为 semantic-cache、耗时 0，并照常落请求日志；</li>
     *   <li>配额按上游 totalTokens 累计（无 token 信息时按 1 计，保证可观测下限）；</li>
     *   <li>缓存查找失败降级为直接走网关，绝不因缓存故障阻断正常转发。</li>
     * </ul>
     */
    @Override
    public Object forward(String body, HttpServletRequest request, HttpServletResponse response) {
        ApiKeyEntity apiKey = (ApiKeyEntity) request.getAttribute("apiKeyEntity");
        return forward(body, request, response, apiKey, null, null);
    }

    private Object forward(String body, HttpServletRequest request, HttpServletResponse response,
                           ApiKeyEntity keyEntity, ModelTestTypeVO testType, ChannelEntity testChannel) {
        long start = System.currentTimeMillis();

        // 1. Extract headers
        Map<String, String> headers = extractHeaders(request);

        // 2. Detect protocol
        ProtocolFormatVO protocol = ProtocolDetector.detect(headers, body);
        log.info("Forward request protocol={}", protocol.getValue());

        // 3. Parse body
        JSONObject bodyJson;
        try {
            bodyJson = JSON.parseObject(body);
        } catch (Exception e) {
            response.setStatus(400);
            return errorResponse("Invalid JSON body", "invalid_request_error");
        }

        // OpenAI 与 Anthropic 的模型字段均为 "model"，统一取值
        String model = bodyJson == null ? null : bodyJson.getString("model");
        if (model == null) {
            response.setStatus(400);
            return errorResponse("Missing 'model' field", "invalid_request_error");
        }

        // API Key 授权域校验（allowedModels）
        if (keyEntity != null && !keyEntity.allowsModel(model)) {
            log.warn("API key [{}] is not allowed to use model: {}", keyEntity.getName(), model);
            response.setStatus(403);
            return errorResponse("API key is not allowed to use model: " + model, "authentication_error");
        }

        // 4. Security scan
        SecurityScanResultEntity scanResult = null;
        if (securitySettings.isEnabled()) {
            scanResult = securityScanner.scan(body, "request", securitySettings);
            if (scanResult.isBlocked()) {
                // Record blocked request log
                recordLog(buildLogEntry(
                        java.util.UUID.randomUUID().toString().replace("-", ""),
                        ProtocolDetector.extractApiKey(headers), null, null,
                        model, null, protocol, bodyJson.getBooleanValue("stream"),
                        403, 0, 0, 0, System.currentTimeMillis() - start,
                        scanResult, request.getRemoteAddr(), body, null,
                        "Request blocked: " + scanResult.getBlockedReason(), false
                ));
                response.setStatus(403);
                response.setContentType("application/json");
                return errorResponse("Request blocked by security policy: " + scanResult.getBlockedReason(),
                        "security_error");
            }
        }

        // 5. Build proxy request
        boolean isStream = bodyJson.getBooleanValue("stream");
        ProxyRequestEntity proxyRequest = ProxyRequestEntity.builder()
                .model(model)
                .body(bodyJson)
                .stream(isStream)
                .apiKey(ProtocolDetector.extractApiKey(headers))
                .protocolType(protocol.getValue())
                .headers(headers)
                .modelTestType(testType)
                .build();

        // 连通性测试必须实际调用上游，直接进入渠道调度。
        boolean useCache = testType == null && !isStream && semanticCacheService.isEnabled();
        if (useCache) {
            try {
                String cacheKey = semanticCacheService.buildKey(model, body);
                SemanticCacheEntity cached = semanticCacheService.lookup(cacheKey);
                if (cached != null && cached.getResponseBody() != null) {
                    log.info("Semantic cache hit for model={} key={}", model, cacheKey);
                    response.setHeader("X-WaliAPI-Cache", "hit");
                    recordLog(buildLogEntry(
                            java.util.UUID.randomUUID().toString().replace("-", ""),
                            keyEntity != null ? keyEntity.getId() : ProtocolDetector.extractApiKey(headers),
                            "semantic-cache", "semantic-cache",
                            model, model, protocol, false,
                            200, cached.getPromptTokens(), cached.getCompletionTokens(), cached.getTotalTokens(),
                            0, scanResult, request.getRemoteAddr(),
                            body, null, null, false
                    ));
                    response.setStatus(200);
                    response.setContentType("application/json");
                    return cached.getResponseBody();
                }
            } catch (Exception e) {
                log.warn("Semantic cache lookup error (fallback to gateway)", e);
            }
        }

        // 6. Forward（管理台指定渠道测试只执行该渠道的路由计划）
        ProxyResponseEntity proxyResponse;
        try {
            proxyRequest.setBillingQuote(billing.quote(keyEntity, proxyRequest, request.getServletPath()));
            proxyResponse = testChannel != null
                    ? proxyService.testChannelModel(proxyRequest, testChannel)
                    : proxyService.forward(proxyRequest, keyEntity != null ? keyEntity.getAllowedChannels() : null);
        } catch (BillingException e) {
            response.setStatus(e.status());
            response.setContentType("application/json");
            return errorResponse(e.getMessage(), e.type());
        }

        // 6.1 Quota accumulation
        if (proxyResponse.isSuccess() && keyEntity != null && keyEntity.getId() != null) {
            try {
                long delta = proxyResponse.getTotalTokens() > 0 ? proxyResponse.getTotalTokens() : 1;
                channelRepository.incrementQuotaUsed(keyEntity.getId(), delta);
            } catch (Exception e) {
                log.warn("Failed to increment quota for key [{}]", keyEntity.getName(), e);
            }
        }

        // 6.2 Semantic cache store（仅非流式成功响应）
        if (useCache && proxyResponse.isSuccess()) {
            semanticCacheService.store(model, body, proxyResponse.getBody(),
                    proxyResponse.getPromptTokens(), proxyResponse.getCompletionTokens(), proxyResponse.getTotalTokens());
        }

        // 7. Extract response choices (first choice content)
        String responseChoices = null;
        if (proxyResponse.isSuccess() && proxyResponse.getBody() != null) {
            try {
                JSONObject respJson = JSON.parseObject(proxyResponse.getBody());
                if (respJson.containsKey("choices")) {
                    responseChoices = respJson.getJSONArray("choices").toJSONString();
                } else if (respJson.containsKey("content")) {
                    responseChoices = respJson.getJSONArray("content").toJSONString();
                }
            } catch (Exception ignored) {}
        }

        // 8. Log request
        String traceId = UUID.randomUUID().toString().replace("-", "");
        long duration = testType != null ? proxyResponse.getDurationMs() : System.currentTimeMillis() - start;
        int statusCode = proxyResponse.getStatusCode() > 0 ? proxyResponse.getStatusCode() : 502;
        try {
            String apiKeyId = ProtocolDetector.extractApiKey(headers);
            if (testType != null) {
                apiKeyId = keyEntity != null ? keyEntity.getId() : null;
            }
            RequestLogEntity entry = buildLogEntry(
                    traceId, apiKeyId,
                    proxyResponse.getChannelId(), proxyResponse.getChannelName(),
                    model, proxyResponse.getUpstreamModel(), protocol, isStream,
                    testType != null ? statusCode : proxyResponse.getStatusCode(),
                    proxyResponse.getPromptTokens(), proxyResponse.getCompletionTokens(), proxyResponse.getTotalTokens(),
                    duration, scanResult, request.getRemoteAddr(),
                    body, responseChoices,
                    proxyResponse.isSuccess() ? null : proxyResponse.getErrorMessage(),
                    proxyResponse.isRetry()
            );
            if (testType != null) {
                entry.setMode("model_test");
                entry.setApiKeyName(keyEntity != null ? keyEntity.getName() : "管理台");
            }
            recordLog(entry);
        } catch (Exception e) {
            log.warn("Failed to insert request log", e);
        }

        // 9. Return response
        if (testType != null) {
            boolean channelSelected = proxyResponse.getChannelId() != null;
            return TestModelResultDTO.builder()
                    .model(model)
                    .type(testType.getValue())
                    .success(proxyResponse.isSuccess())
                    .statusCode(statusCode)
                    .durationMs(channelSelected ? duration : null)
                    .channelId(proxyResponse.getChannelId())
                    .channelName(proxyResponse.getChannelName())
                    .upstreamModel(proxyResponse.getUpstreamModel())
                    .message(channelSelected ? proxyResponse.getErrorMessage() : "没有可用渠道")
                    .traceId(traceId)
                    .build();
        }
        if (proxyResponse.isSuccess()) {
            response.setStatus(proxyResponse.getStatusCode());
            response.setContentType("application/json");
            return proxyResponse.getBody();
        } else {
            response.setStatus(statusCode);
            response.setContentType("application/json");
            return errorResponse(proxyResponse.getErrorMessage(), "upstream_error");
        }
    }

    /**
     * 流式（SSE）转发主流程。
     * <p>
     * 与同步流程的关键差异：
     * <ul>
     *   <li>不走语义缓存（chunk 序列无法整单缓存）；</li>
     *   <li>通过 onChunk 回调把上游 chunk 包装为 "data: {...}\n\n" 逐段写回，
     *       同时缓冲前 64KB 用于落日志的 response_choices；</li>
     *   <li>通过 onChannelSelected 回调捕获实际选中的渠道元数据——渠道选择
     *       发生在转发过程中，日志必须等回调触发才能补齐归属；</li>
     *   <li>首个分片发出前可切换渠道或返回 HTTP 错误；开始输出后按 SSE 收尾并记录结果。</li>
     * </ul>
     */
    @Override
    public void forwardStream(String body, HttpServletRequest request, HttpServletResponse response) {
        // SSE 使用 UTF-8。必须在获取 Writer 和提交响应之前指定编码。
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());

        // 1. Extract headers
        Map<String, String> headers = extractHeaders(request);

        // 2. Detect protocol
        ProtocolFormatVO protocol = ProtocolDetector.detect(headers, body);

        // 3. Parse body
        JSONObject bodyJson;
        try {
            bodyJson = JSON.parseObject(body);
        } catch (Exception e) {
            writeStreamRequestError(response, 400, "Invalid JSON body", "invalid_request_error");
            return;
        }

        String model = bodyJson == null ? null : bodyJson.getString("model");
        if (model == null) {
            writeStreamRequestError(response, 400, "Missing 'model' field", "invalid_request_error");
            return;
        }

        // API Key 授权域校验（allowedModels）
        ApiKeyEntity streamKeyEntity = (ApiKeyEntity) request.getAttribute("apiKeyEntity");
        if (streamKeyEntity != null && !streamKeyEntity.allowsModel(model)) {
            log.warn("API key [{}] is not allowed to use model: {}", streamKeyEntity.getName(), model);
            writeStreamRequestError(response, 403, "API key is not allowed to use model: " + model,
                    "authentication_error");
            return;
        }

        long start = System.currentTimeMillis();

        // 4. Security scan
        SecurityScanResultEntity scanResult = null;
        if (securitySettings.isEnabled()) {
            scanResult = securityScanner.scan(body, "request", securitySettings);
            if (scanResult.isBlocked()) {
                recordLog(buildLogEntry(
                        java.util.UUID.randomUUID().toString().replace("-", ""),
                        ProtocolDetector.extractApiKey(headers), null, null,
                        model, null, protocol, true,
                        403, 0, 0, 0, System.currentTimeMillis() - start,
                        scanResult, request.getRemoteAddr(), body, null,
                        "Request blocked: " + scanResult.getBlockedReason(), false
                ));
                writeStreamRequestError(response, 403,
                        "Request blocked by security policy: " + scanResult.getBlockedReason(), "security_error");
                return;
            }
        }

        // 5. Build proxy request
        ProxyRequestEntity proxyRequest = ProxyRequestEntity.builder()
                .model(model)
                .body(bodyJson)
                .stream(true)
                .apiKey(ProtocolDetector.extractApiKey(headers))
                .protocolType(protocol.getValue())
                .headers(headers)
                .build();

        try {
            proxyRequest.setBillingQuote(billing.quote(streamKeyEntity, proxyRequest, request.getServletPath()));
        } catch (BillingException e) {
            writeStreamRequestError(response, e.status(), e.getMessage(), e.type());
            return;
        }

        // 6. Forward stream（带渠道白名单与渠道选定回调，用于补齐流式日志的渠道归属）
        final SecurityScanResultEntity finalScanResult = scanResult;
        // lambda 捕获要求 effectively final，回调需要修改的值统一提为 final 数组/变量
        final String finalApiKey = ProtocolDetector.extractApiKey(headers);
        final String finalModel = model;
        final ProtocolFormatVO finalProtocol = protocol;
        final String finalBody = body;
        final String finalClientIp = request.getRemoteAddr();
        final ApiKeyEntity keyEntity = streamKeyEntity;
        // 单槽容器：onChannelSelected 触发时记录实际选中的渠道元数据，供完成/出错回调写日志
        final ProxyResponseEntity[] channelMeta = new ProxyResponseEntity[1];
        final java.util.function.Consumer<ProxyResponseEntity> onChannelSelected =
                meta -> channelMeta[0] = meta;

        try {
            response.setContentType("text/event-stream");
            response.setHeader("Cache-Control", "no-cache");
            response.setHeader("Connection", "keep-alive");
            StringBuilder responseBuffer = new StringBuilder();
            PrintWriter writer = response.getWriter();
            // 由首个 SSE 分片提交响应，候选耗尽时才能保留实际的 HTTP 错误状态。

            // onChunk：写 SSE 帧 + 缓冲响应（上限 64KB，防止大响应撑爆日志）；checkError 探测客户端断连
            proxyService.forwardStream(proxyRequest,
                    keyEntity != null ? keyEntity.getAllowedChannels() : null,
                    onChannelSelected,
                    chunk -> {
                        if (writer.checkError()) return;
                        writer.write("data: " + chunk + "\n\n");
                        writer.flush();
                        if (responseBuffer.length() < 65536) {
                            responseBuffer.append(chunk);
                        }
                    },
                    error -> {
                        boolean committed = response.isCommitted();
                        if (error instanceof BillingException e && !committed) {
                            writeStreamRequestError(response, e.status(), e.getMessage(), e.type());
                            return;
                        }
                        int status = !committed && error instanceof UpstreamHttpException upstream
                                ? upstream.status() : 502;
                        log.error("Stream error", error);
                        long dur = System.currentTimeMillis() - start;
                        ProxyResponseEntity meta = channelMeta[0];
                        recordLog(buildLogEntry(
                                java.util.UUID.randomUUID().toString().replace("-", ""),
                                finalApiKey, meta != null ? meta.getChannelId() : null, meta != null ? meta.getChannelName() : null,
                                finalModel, meta != null ? meta.getUpstreamModel() : null, finalProtocol, true,
                                status, 0, 0, 0, dur,
                                finalScanResult, finalClientIp, finalBody,
                                responseBuffer.length() > 0 ? responseBuffer.toString() : null,
                                error.getMessage(), meta != null && meta.isRetry()
                        ));
                        if (!committed) {
                            writeStreamRequestError(response, status, error.getMessage(), "upstream_error");
                            return;
                        }
                        try {
                            if (!writer.checkError()) {
                                writer.write("data: [DONE]\n\n");
                                writer.flush();
                            }
                        } catch (Exception ignored) {}
                    },
                    () -> {
                        // 正常完成：发 [DONE] 结束帧、以 200 落日志，并按次累计配额
                        if (!writer.checkError()) {
                            writer.write("data: [DONE]\n\n");
                            writer.flush();
                        }
                        long dur = System.currentTimeMillis() - start;
                        ProxyResponseEntity meta = channelMeta[0];
                        recordLog(buildLogEntry(
                                java.util.UUID.randomUUID().toString().replace("-", ""),
                                finalApiKey, meta != null ? meta.getChannelId() : null, meta != null ? meta.getChannelName() : null,
                                finalModel, meta != null ? meta.getUpstreamModel() : null, finalProtocol, true,
                                200, 0, 0, 0, dur,
                                finalScanResult, finalClientIp, finalBody,
                                responseBuffer.length() > 0 ? responseBuffer.toString() : null,
                                null, meta != null && meta.isRetry()
                        ));
                        // Quota accumulation (token usage unknown in stream mode, count per request)
                        if (keyEntity != null && keyEntity.getId() != null) {
                            try {
                                channelRepository.incrementQuotaUsed(keyEntity.getId(), 1);
                            } catch (Exception e) {
                                log.warn("Failed to increment quota for key [{}]", keyEntity.getName(), e);
                            }
                        }
                    }
            );
        } catch (IOException e) {
            log.error("Stream IO error", e);
        }
    }

    /** 在提交 SSE 响应前返回 JSON 错误。 */
    private void writeStreamRequestError(HttpServletResponse response, int status, String message, String type) {
        try {
            response.setStatus(status);
            response.setContentType("application/json");
            response.getWriter().write(errorResponse(message, type));
        } catch (IOException e) {
            log.debug("Failed to write streaming request error", e);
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

    /** 日志落库兜底：日志失败只告警不阻断主链路（可观测性不应影响转发可用性）。 */
    private void recordLog(RequestLogEntity entry) {
        try {
            logRepository.insertLog(entry);
        } catch (Exception e) {
            log.warn("Failed to insert request log", e);
        }
    }

    /**
     * 组装请求日志实体：把安全扫描结果映射为风险字段（Clean/Block/Sanitize），
     * request_body 与 response_choices 各截断至 64KB 防止日志膨胀，
     * log id 复用为 traceId 便于链路关联。
     */
    private RequestLogEntity buildLogEntry(
            String id, String apiKeyId,
            String channelId, String channelName,
            String model, String upstreamModel,
            ProtocolFormatVO protocol, boolean isStream,
            int statusCode, long promptTokens, long completionTokens, long totalTokens,
            long durationMs, SecurityScanResultEntity scanResult,
            String clientIp, String requestBody, String responseChoices,
            String errorMessage, boolean retry) {
        String traceId = id; // use log id as trace id
        String riskLevel = "Clean";
        int riskScore = 0;
        String riskSummary = null;
        String securityAction = "Allow";
        boolean sanitized = false;
        String blockedReason = null;
        if (scanResult != null) {
            riskLevel = scanResult.getRiskLevel() != null ? scanResult.getRiskLevel().getLabel() : RiskLevelVO.CLEAN.getLabel();
            riskScore = scanResult.getRiskScore();
            riskSummary = scanResult.getSummary();
            if (scanResult.isBlocked()) {
                securityAction = "Block";
                blockedReason = scanResult.getBlockedReason();
            } else if (scanResult.isSanitized()) {
                securityAction = "Sanitize";
                sanitized = true;
            }
        }
        // Truncate request_body to avoid overly large logs (max 64KB)
        String truncatedBody = requestBody;
        if (truncatedBody != null && truncatedBody.length() > 65536) {
            truncatedBody = truncatedBody.substring(0, 65536);
        }
        // Truncate response_choices (max 64KB)
        String truncatedChoices = responseChoices;
        if (truncatedChoices != null && truncatedChoices.length() > 65536) {
            truncatedChoices = truncatedChoices.substring(0, 65536);
        }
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
                .riskLevel(riskLevel)
                .riskScore(riskScore)
                .riskSummary(riskSummary)
                .securityAction(securityAction)
                .sanitized(sanitized)
                .blockedReason(blockedReason)
                .clientIp(clientIp)
                .errorMessage(errorMessage)
                .requestBody(truncatedBody)
                .responseChoices(truncatedChoices)
                .traceId(traceId)
                .createdAt(java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")))
                .build();
    }

    /** 构造 OpenAI 风格错误 JSON（{error:{message,type}}），type 标识错误类别（invalid_request/authentication/security/upstream_error）。 */
    private String errorResponse(String message, String type) {
        JSONObject error = new JSONObject();
        JSONObject errorDetail = new JSONObject();
        errorDetail.put("message", message);
        errorDetail.put("type", type);
        error.put("error", errorDetail);
        return error.toJSONString();
    }
}
