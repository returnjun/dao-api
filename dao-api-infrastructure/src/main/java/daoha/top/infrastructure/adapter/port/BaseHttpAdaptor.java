package daoha.top.infrastructure.adapter.port;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import lombok.extern.slf4j.Slf4j;
import okhttp3.*;
import daoha.top.domain.channel.adapter.port.IChannelAdaptor;
import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.gateway.model.entity.ProxyRequestEntity;
import daoha.top.domain.gateway.model.entity.ProxyResponseEntity;
import daoha.top.domain.gateway.model.valobj.UpstreamHttpException;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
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
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(300, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build();
    private static final OkHttpClient modelTestClient = client.newBuilder()
            .callTimeout(60, TimeUnit.SECONDS)
            .build();

    protected abstract String buildUrl(ChannelEntity channel, ProxyRequestEntity request);
    protected abstract void customizeRequest(ChannelEntity channel, ProxyRequestEntity request, Request.Builder builder);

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
            String body = JSON.toJSONString(modelTest ? test.body() : request.getBody());

            Request.Builder builder = new Request.Builder()
                    .url(url)
                    .post(RequestBody.create(body, MediaType.parse("application/json")));

            // Add auth header
            builder.addHeader("Authorization", "Bearer " + channel.getApiKey());

            customizeRequest(channel, request, builder);

            Request httpRequest = builder.build();
            OkHttpClient httpClient = modelTest ? modelTestClient : client;
            try (Response response = httpClient.newCall(httpRequest).execute()) {
                String responseBody = response.body() != null ? response.body().string() : "";
                if (modelTest && response.isSuccessful() && !hasModelTestResult(responseBody, test.resultField())) {
                    return ProxyResponseEntity.builder()
                            .statusCode(502)
                            .errorMessage("上游响应中没有模型结果")
                            .durationMs(System.currentTimeMillis() - start)
                            .build();
                }

                long[] tokens = extractTokens(responseBody);
                String errorMessage = modelTest ? "上游返回 HTTP " + response.code() : responseBody;

                return ProxyResponseEntity.builder()
                        .statusCode(response.code())
                        .body(responseBody)
                        .success(response.isSuccessful())
                        .errorMessage(response.isSuccessful() ? null : errorMessage)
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
                        .errorMessage(e instanceof InterruptedIOException ? "上游请求超时" : "未收到上游响应")
                        .durationMs(System.currentTimeMillis() - start)
                        .build();
            }
            log.error("Forward error for channel={}", channel.getName(), e);
            return ProxyResponseEntity.builder()
                    .success(false)
                    .errorMessage(e.getMessage())
                    .durationMs(System.currentTimeMillis() - start)
                    .build();
        }
    }

    /** OpenAI 兼容渠道使用标准请求体，原生协议由其渠道适配器转换。 */
    protected ModelTestRequest buildModelTestRequest(ChannelEntity channel, ProxyRequestEntity request) {
        Object body = request.getBody();
        String baseUrl = channel.getBaseUrl();
        if (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }
        return switch (request.getModelTestType()) {
            case CHAT -> new ModelTestRequest(buildUrl(channel, request), body, "choices");
            case RESPONSES -> new ModelTestRequest(baseUrl + "/responses", body, "output");
            case EMBEDDINGS -> new ModelTestRequest(baseUrl + "/embeddings", body, "data");
            case RERANK -> new ModelTestRequest(baseUrl + "/rerank", body, "results");
            case IMAGE -> new ModelTestRequest(baseUrl + "/images/generations", body, "data");
        };
    }

    protected record ModelTestRequest(String url, Object body, String resultField) {}

    private boolean hasModelTestResult(String responseBody, String resultField) {
        try {
            Object value = JSON.parseObject(responseBody);
            for (String field : resultField.split("\\.")) {
                if (!(value instanceof Map<?, ?> object)) {
                    return false;
                }
                value = object.get(field);
            }
            return value instanceof List<?> results && !results.isEmpty();
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * SSE 流式转发（阻塞式）。
     * <p>
     * 必须在调用方（servlet 请求线程）内阻塞消费上游 SSE——若用 enqueue 异步回调，
     * 请求线程会立即返回导致 Tomcat 提前提交并关闭响应，上游数据到达时已无处可写。
     * 阻塞期间逐行读取 data: 帧，[DONE] 或流结束即返回；网络异常同步上抛，
     * 由 PlanExecutor 的 errorGuard 统一处理故障切换。读超时 300s 覆盖长生成。
     */
    @Override
    public void forwardStream(ChannelEntity channel, ProxyRequestEntity request,
                               Consumer<String> onChunk, Consumer<Throwable> onError, Runnable onComplete) {
        Response response = null;
        try {
            String url = buildUrl(channel, request);
            JSONObject bodyObj = JSON.parseObject(JSON.toJSONString(request.getBody()));
            bodyObj.put("stream", true);
            String body = bodyObj.toJSONString();

            Request.Builder builder = new Request.Builder()
                    .url(url)
                    .post(RequestBody.create(body, MediaType.parse("application/json")));

            builder.addHeader("Authorization", "Bearer " + channel.getApiKey());
            customizeRequest(channel, request, builder);

            Request httpRequest = builder.build();
            response = client.newCall(httpRequest).execute();

            if (!response.isSuccessful()) {
                String errBody = response.body() != null ? response.body().string() : "";
                onError.accept(new UpstreamHttpException(response.code(), errBody));
                return;
            }

            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(response.body().byteStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.startsWith("data: ")) {
                        String data = line.substring(6).trim();
                        if ("[DONE]".equals(data)) break;
                        try {
                            onChunk.accept(data);
                        } catch (Exception e) {
                            // 客户端断连：中止上游读取，静默收尾
                            log.warn("Stream onChunk error (client likely disconnected): {}", e.getMessage());
                            return;
                        }
                    }
                }
            }
            try { onComplete.run(); } catch (Exception e) {
                log.warn("Stream onComplete error: {}", e.getMessage());
            }
        } catch (Exception e) {
            try { onError.accept(e); } catch (Exception ignored) {}
        } finally {
            if (response != null) {
                response.close();
            }
        }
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
            testBody.put("messages", java.util.Collections.singletonList(
                    java.util.Collections.singletonMap("role", "user")));
            testBody.put("max_tokens", 1);
            ProxyRequestEntity testRequest = ProxyRequestEntity.builder()
                    .model(testModel)
                    .body(testBody)
                    .stream(false)
                    .build();
            ProxyResponseEntity response = forward(channel, testRequest);
            return response.isSuccess();
        } catch (Exception e) {
            return false;
        }
    }

    private long[] extractTokens(String responseBody) {
        try {
            JSONObject json = JSON.parseObject(responseBody);
            JSONObject usage = json.getJSONObject("usage");
            if (usage != null) {
                return new long[]{
                        usage.getLongValue("prompt_tokens"),
                        usage.getLongValue("completion_tokens"),
                        usage.getLongValue("total_tokens")
                };
            }
        } catch (Exception ignored) {}
        return new long[]{0, 0, 0};
    }
}
