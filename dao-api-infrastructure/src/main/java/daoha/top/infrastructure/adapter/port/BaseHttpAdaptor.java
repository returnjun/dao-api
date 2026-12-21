package daoha.top.infrastructure.adapter.port;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.alibaba.fastjson.serializer.SerializerFeature;
import lombok.extern.slf4j.Slf4j;
import okhttp3.*;
import daoha.top.domain.channel.adapter.port.IChannelAdaptor;
import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.gateway.model.entity.ProxyRequestEntity;
import daoha.top.domain.gateway.model.entity.ProxyResponseEntity;
import daoha.top.domain.gateway.model.valobj.GatewayEndpoint;
import daoha.top.domain.gateway.service.billing.TokenUsage;
import daoha.top.domain.gateway.service.route.OpenAIRequestCompatibility;
import daoha.top.domain.protocol.model.valobj.ProtocolFormatVO;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.regex.Pattern;
/**
 * 上游 HTTP 适配器基类，实现领域端口 IChannelAdaptor。
 * <p>
 * 封装对上游 OpenAI 兼容接口的同步转发（forward）、SSE 流式转发（forwardStream）
 * 与连通性测试（test）三类通用逻辑；URL 构造与请求定制（鉴权头、路径等）
 * 由各协议子类通过 buildUrl/customizeRequest 实现。
 * 共享一个 OkHttp 客户端：读超时 300s 远大于连接/写超时，以容纳长补全生成。
 *
 * @author daohaha
 */

@Slf4j
public abstract class BaseHttpAdaptor implements IChannelAdaptor {

    protected static final OkHttpClient client = new OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(300, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build();
    protected static final OkHttpClient modelTestClient = client.newBuilder()
            .callTimeout(60, TimeUnit.SECONDS)
            .build();

    protected abstract String buildUrl(ChannelEntity channel, ProxyRequestEntity request);
    protected abstract void customizeRequest(ChannelEntity channel, ProxyRequestEntity request, Request.Builder builder);

    /** 普通请求共用连接池，允许渠道独立配置读取超时。 */
    protected OkHttpClient clientFor(ChannelEntity channel) {
        Object seconds = channel.getConfig() == null ? null : channel.getConfig().get("readTimeoutSeconds");
        if (seconds instanceof Number value && value.intValue() > 0) {
            return client.newBuilder().readTimeout(value.intValue(), TimeUnit.SECONDS).build();
        }
        return client;
    }

    protected String endpoint(ChannelEntity channel, String path) {
        String base = channel.getBaseUrl();
        return (base.endsWith("/") ? base.substring(0, base.length() - 1) : base) + path;
    }

    @Override
    public ProxyResponseEntity forward(ChannelEntity channel, ProxyRequestEntity request) {
        long start = System.currentTimeMillis();
        boolean modelTest = request.getModelTestType() != null;
        try {
            ModelTestRequest test = modelTest ? buildModelTestRequest(channel, request) : null;
            if (modelTest && test == null) {
                return ProxyResponseEntity.builder()
                        .statusCode(501)
                        .errorMessage("该渠道不支持所选测试方式")
                        .build();
            }
            String url = modelTest ? test.url() : buildUrl(channel, request);
            String body = JSON.toJSONString(modelTest ? test.body() : request.getBody(), SerializerFeature.WriteMapNullValue);

            Request.Builder builder = new Request.Builder()
                    .url(url)
                    .post(RequestBody.create(body, MediaType.parse("application/json")));

            // Add auth header
            builder.addHeader("Authorization", "Bearer " + channel.getApiKey());

            customizeRequest(channel, request, builder);

            Request httpRequest = builder.build();
            OkHttpClient httpClient = modelTest ? modelTestClient : clientFor(channel);
            try (Response response = httpClient.newCall(httpRequest).execute()) {
                String requestId = requestId(response, channel);
                if (!response.isSuccessful()) return failure(httpProblem(response), requestId, start);

                String responseBody = response.body() != null ? response.body().string() : "";
                UpstreamProblem problem = UpstreamProblem.embedded(null, responseBody);
                if (problem != null) return failure(problem, requestId, start);
                if (!modelTest && request.getEndpoint() == GatewayEndpoint.MESSAGES && !isMessage(responseBody)) {
                    return failure(new UpstreamProblem(502, "invalid_upstream_response", null), requestId, start);
                }
                if (modelTest && !test.expected().matches(responseBody)) {
                    return ProxyResponseEntity.builder()
                            .statusCode(502)
                            .requestId(requestId)
                            .errorCode("missing_model_result")
                            .errorMessage("上游响应中没有模型结果")
                            .durationMs(System.currentTimeMillis() - start)
                            .build();
                }

                long[] tokens = extractTokens(responseBody);
                return ProxyResponseEntity.builder()
                        .statusCode(response.code())
                        .requestId(requestId)
                        .body(responseBody)
                        .success(true)
                        .promptTokens(tokens[0])
                        .completionTokens(tokens[1])
                        .totalTokens(tokens[2])
                        .durationMs(System.currentTimeMillis() - start)
                        .build();
            }
        } catch (Exception e) {
            if (modelTest) {
                log.warn("Model test failed for channel={} ({})", channel.getName(), e.getClass().getSimpleName());
                return ProxyResponseEntity.builder()
                        .errorCode(e instanceof InterruptedIOException ? "upstream_timeout" : "upstream_unavailable")
                        .errorMessage(e instanceof InterruptedIOException ? "上游请求超时" : "未收到上游响应")
                        .durationMs(System.currentTimeMillis() - start)
                        .build();
            }
            log.warn("Forward failed channel={} type={}", channel.getId(), e.getClass().getSimpleName());
            return ProxyResponseEntity.builder()
                    .success(false)
                    .errorCode(e instanceof InterruptedIOException ? "upstream_timeout" : "upstream_unavailable")
                    .errorMessage("Upstream unavailable")
                    .durationMs(System.currentTimeMillis() - start)
                    .build();
        }
    }

    private static String requestId(Response response, ChannelEntity channel) {
        String header = response.header("x-request-id");
        if (header == null) header = response.header("request-id");
        return UpstreamProblem.requestId(header, channel.getApiKey());
    }

    private static UpstreamProblem httpProblem(Response response) {
        String data = null;
        // 只为提取诊断信息读取有限字节。读取中断也不应覆盖已经取得的上游状态。
        try (ResponseBody preview = response.peekBody(UpstreamProblem.MAX_ERROR_BYTES)) {
            data = preview.string();
        } catch (IOException ignored) {
            // 不记录错误原文。
        }
        return UpstreamProblem.http(response.code(), data);
    }

    private static ProxyResponseEntity failure(UpstreamProblem problem, String requestId, long start) {
        return ProxyResponseEntity.builder()
                .statusCode(problem.status()).success(false).requestId(requestId)
                .errorCode(problem.errorCode()).parameter(problem.parameter())
                .errorMessage("上游返回 HTTP " + problem.status())
                .durationMs(System.currentTimeMillis() - start)
                .build();
    }

    /** OpenAI 兼容渠道使用标准请求体，原生协议由其渠道适配器转换。 */
    protected ModelTestRequest buildModelTestRequest(ChannelEntity channel, ProxyRequestEntity request) {
        Object body = request.getBody();
        return switch (request.getModelTestType()) {
            case CHAT -> new ModelTestRequest(buildUrl(channel, request), body, ModelTestResult.CHAT);
            case RESPONSES -> new ModelTestRequest(endpoint(channel, "/responses"), body, ModelTestResult.RESPONSES);
            case EMBEDDINGS -> new ModelTestRequest(endpoint(channel, "/embeddings"), body, ModelTestResult.EMBEDDINGS);
            case RERANK -> new ModelTestRequest(endpoint(channel, "/rerank"), body, ModelTestResult.RERANK);
            case MODERATION -> new ModelTestRequest(endpoint(channel, "/moderations"), body, ModelTestResult.MODERATION);
            case IMAGE -> new ModelTestRequest(endpoint(channel, "/images/generations"), body, ModelTestResult.IMAGE);
        };
    }

    protected record ModelTestRequest(String url, Object body, ModelTestResult expected) {}

    /** Never label SSE, a Chat payload or an HTML proxy error as a successful native Message. */
    static boolean isMessage(String data) {
        var root = UpstreamProblem.parse(data);
        return "message".equals(root.path("type").textValue())
                && "assistant".equals(root.path("role").textValue())
                && root.path("content").isArray();
    }

    /**
     * SSE 流式转发（阻塞式）。
     * <p>
     * 必须在调用方（servlet 请求线程）内阻塞消费上游 SSE——若用 enqueue 异步回调，
     * 请求线程会立即返回导致 Tomcat 提前提交并关闭响应，上游数据到达时已无处可写。
     * 按上游实际接口验证协议终止帧。已输出后的错误由 PlanExecutor 上报，不重放已发送的内容。
     */
    @Override
    public void forwardStream(ChannelEntity channel, ProxyRequestEntity request,
                               Consumer<String> onChunk, Consumer<Throwable> onError, Runnable onComplete) {
        try {
            String url = buildUrl(channel, request);
            // Do not parse nested tool definitions and schemas a second time.
            JSONObject bodyObj = new JSONObject(true);
            if (!(request.getBody() instanceof Map<?, ?> input)) throw new IllegalArgumentException("Expected JSON object");
            input.forEach((field, value) -> bodyObj.put((String) field, value));
            bodyObj.put("stream", true);
            String body = JSON.toJSONString(bodyObj, SerializerFeature.WriteMapNullValue);

            Request.Builder builder = new Request.Builder()
                    .url(url)
                    .post(RequestBody.create(body, MediaType.parse("application/json")));

            builder.addHeader("Authorization", "Bearer " + channel.getApiKey());
            customizeRequest(channel, request, builder);

            try (Response response = clientFor(channel).newCall(builder.build()).execute()) {
                String requestId = requestId(response, channel);
                request.setUpstreamRequestId(requestId);
                if (!response.isSuccessful()) throw httpProblem(response).exception(requestId);
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(response.body().byteStream(), StandardCharsets.UTF_8))) {
                    String path = response.request().url().encodedPath();
                    readStream(reader, requestId, StreamFormat.forPath(path, bodyObj.get("n")), onChunk);
                }
            }
        } catch (Exception e) {
            // 先关闭当前连接，再交给执行器处理后续尝试。终止回调只能触发一次。
            onError.accept(e);
            return;
        }
        onComplete.run();
    }

    /** 按实际请求路径选择上游协议，客户端协议和上游协议可能不同。 */
    enum StreamFormat {
        CHAT, MULTIPLE_CHOICES, RESPONSES, MESSAGES, OTHER;

        private static final Pattern FINISH_REASON = Pattern.compile("\"finish_reason\"\\s*:\\s*\"");

        static StreamFormat forPath(String path, Object choices) {
            if (path.endsWith("/completions")) {
                return choices instanceof Number n && n.intValue() > 1 ? MULTIPLE_CHOICES : CHAT;
            }
            if (path.endsWith("/responses")) return RESPONSES;
            if (path.endsWith("/v1/messages")) return MESSAGES;
            return OTHER;
        }

        boolean terminal(String data) {
            return switch (this) {
                // 部分兼容渠道在 finish_reason 后直接关闭连接。多候选响应须等到 [DONE]。
                case CHAT -> {
                    if (!FINISH_REASON.matcher(data).find()) yield false;
                    var choices = UpstreamProblem.parse(data).path("choices");
                    yield choices.isArray() && choices.size() == 1
                            && !choices.path(0).path("finish_reason").asText("").isBlank();
                }
                case MULTIPLE_CHOICES -> false;
                case RESPONSES -> {
                    if (!data.contains("response.completed") && !data.contains("response.incomplete")) yield false;
                    String type = UpstreamProblem.parse(data).path("type").textValue();
                    yield "response.completed".equals(type) || "response.incomplete".equals(type);
                }
                case MESSAGES -> data.contains("message_stop")
                        && "message_stop".equals(UpstreamProblem.parse(data).path("type").textValue());
                case OTHER -> true;
            };
        }
    }

    static void readStream(BufferedReader reader, String requestId, StreamFormat format,
                           Consumer<String> onChunk) throws IOException {
        boolean receivedData = false;
        boolean finished = false;
        String event = null;
        StringBuilder payload = new StringBuilder();
        while (true) {
            String line = reader.readLine();
            if (line != null && !line.isEmpty()) {
                if (line.startsWith("event:")) {
                    event = line.substring(6).trim();
                } else if (line.startsWith("data:")) {
                    if (!payload.isEmpty()) payload.append('\n');
                    payload.append(line, line.startsWith("data: ") ? 6 : 5, line.length());
                    if (payload.length() > 8 * 1024 * 1024) throw new IOException("Oversized SSE event");
                } else if (!receivedData && line.startsWith("{")) {
                    // Some providers return an ordinary JSON error even for stream=true.
                    UpstreamProblem problem = UpstreamProblem.embedded(null, line);
                    if (problem != null) throw problem.exception(requestId);
                }
                continue;
            }

            // SSE allows multiple data lines per event. Parse the whole event before exposing any piece.
            String data = payload.toString().trim();
            payload.setLength(0);
            if ("[DONE]".equals(data)) {
                if (format == StreamFormat.CHAT || format == StreamFormat.MULTIPLE_CHOICES) finished = true;
                break;
            }
            if (!data.isEmpty() || "error".equals(event) || "response.failed".equals(event)) {
                UpstreamProblem problem = UpstreamProblem.embedded(event, data);
                if (problem != null) throw problem.exception(requestId);
                if (data.indexOf('\n') >= 0 || format == StreamFormat.MESSAGES || format == StreamFormat.RESPONSES) {
                    var frame = UpstreamProblem.parse(data);
                    if (!frame.isObject()) throw new IOException("Invalid upstream event");
                    if (format == StreamFormat.MESSAGES || format == StreamFormat.RESPONSES) {
                        String type = frame.path("type").asText("");
                        if (!type.matches("[a-zA-Z0-9_.-]+") || (event != null && !event.equals(type) && !"message".equals(event))) {
                            throw new IOException("Invalid upstream event type");
                        }
                    }
                    if (data.indexOf('\n') >= 0) data = frame.toString();
                }
                if (!finished) finished = format.terminal(data);
                receivedData = true;
                onChunk.accept(data);
                if (finished && (format == StreamFormat.MESSAGES || format == StreamFormat.RESPONSES)) break;
            }
            event = null;
            if (line == null) break;
        }
        if (!receivedData) throw new IOException("Upstream stream ended before its first event");
        if (!finished) throw new UpstreamProblem(502, "upstream_stream_interrupted", null).exception(requestId);
    }

    /**
     * 渠道连通性测试：用渠道自身配置的第一个模型发起一次 max_tokens=1 的最小对话。
     * 取渠道自身模型而非固定探活模型，是因为部分上游并不提供 gpt-3.5-turbo 等通用模型，
     * 硬编码会以 404 误判渠道不可用；渠道未配置模型时才回退到默认值。
     * 复用 forward() 走完整转发链路，任一环节异常均视为测试失败。
     *
     * @param channel 待测试的渠道实体（含 baseUrl、apiKey、models 配置）
     * @return true 表示上游返回成功响应
     */
    @Override
    public boolean test(ChannelEntity channel) {
        try {
            // 优先用渠道配置中的第一个模型，避免硬编码模型在部分上游 404 导致误判
            String testModel = (channel.getModels() != null && !channel.getModels().isEmpty())
                    ? channel.getModels().get(0) : "gpt-3.5-turbo";
            JSONObject testBody = new JSONObject();
            testBody.put("model", testModel);
            testBody.put("messages", List.of(Map.of("role", "user", "content", "OK")));
            testBody.put("max_tokens", 1);
            ProxyRequestEntity testRequest = ProxyRequestEntity.builder()
                    .model(testModel)
                    .protocolType(ProtocolFormatVO.OPENAI.getValue())
                    .body(testBody)
                    .stream(false)
                    .build();
            ProxyRequestEntity wire = OpenAIRequestCompatibility.prepare(testRequest, channel, testModel).request();
            ProxyResponseEntity response = forward(channel, wire);
            return response.isSuccess();
        } catch (Exception e) {
            return false;
        }
    }

    private long[] extractTokens(String responseBody) {
        TokenUsage usage = new TokenUsage();
        usage.observe(responseBody);
        return new long[]{usage.input(), usage.output(), usage.total()};
    }
}
