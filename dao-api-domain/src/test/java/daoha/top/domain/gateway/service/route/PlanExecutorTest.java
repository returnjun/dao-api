package daoha.top.domain.gateway.service.route;

import org.junit.jupiter.api.Test;
import daoha.top.domain.channel.adapter.port.IChannelAdaptor;
import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.channel.model.valobj.ChannelTypeVO;
import daoha.top.domain.channel.model.valobj.DispatchResultVO;
import daoha.top.domain.channel.model.valobj.RoutePlanVO;
import daoha.top.domain.gateway.model.entity.ProxyRequestEntity;
import daoha.top.domain.gateway.model.entity.ProxyResponseEntity;
import daoha.top.domain.gateway.model.valobj.UpstreamHttpException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * PlanExecutor 故障切换单元测试。
 * <p>
 * 测试目标：验证 PlanExecutor 按路由计划执行并实现故障切换语义——
 * 非流式：5xx 可重试切换渠道、4xx 不重试（客户端错误重试无意义）、
 * body.model 按渠道映射重写、Key 池 Key 应用时不篡改共享渠道实体、
 * 全部失败时返回最后一次失败结果；
 * 流式：首块到达前失败可切换渠道重试，首块已发出则不可重试（避免向客户端
 * 重复输出内容），并且回调上报实际选中的渠道元数据。
 *
 * @author daohaha
 */
class PlanExecutorTest {

    /** 可编程的 adaptor 桩 */
    private static class StubAdaptor implements IChannelAdaptor {
        private final String type;
        // forward 行为：按调用次序返回
        final List<ProxyResponseEntity> forwardResults = new ArrayList<>();
        final AtomicInteger forwardCalls = new AtomicInteger();
        final List<String> forwardedModels = new ArrayList<>();
        final List<String> forwardedKeys = new ArrayList<>();

        // stream 行为
        final List<String> streamBehaviors = new ArrayList<>(); // "ok" | "fail-before-chunk" | "fail-after-chunk"
        final AtomicInteger streamCalls = new AtomicInteger();

        StubAdaptor(String type) {
            this.type = type;
        }

        @Override public String getType() { return type; }

        @Override
        public ProxyResponseEntity forward(ChannelEntity channel, ProxyRequestEntity request) {
            int i = forwardCalls.getAndIncrement();
            forwardedModels.add(request.getModel());
            forwardedKeys.add(channel.getApiKey());
            if (i < forwardResults.size()) {
                return forwardResults.get(i);
            }
            return ProxyResponseEntity.builder().success(true).statusCode(200).body("{}").build();
        }

        @Override
        public void forwardStream(ChannelEntity channel, ProxyRequestEntity request,
                                  Consumer<String> onChunk, Consumer<Throwable> onError, Runnable onComplete) {
            int i = streamCalls.getAndIncrement();
            String behavior = i < streamBehaviors.size() ? streamBehaviors.get(i) : "ok";
            switch (behavior) {
                case "fail-before-chunk" -> onError.accept(new RuntimeException("connection refused"));
                case "fail-after-chunk" -> {
                    onChunk.accept("{\"delta\":1}");
                    onError.accept(new RuntimeException("mid-stream failure"));
                }
                default -> {
                    onChunk.accept("{\"delta\":1}");
                    onComplete.run();
                }
            }
        }

        @Override
        public boolean test(ChannelEntity channel) { return true; }
    }

    private ChannelEntity channel(String id) {
        return ChannelEntity.builder()
                .id(id).name(id)
                .type(ChannelTypeVO.OPENAI)
                .baseUrl("https://api.example.com")
                .apiKey("sk-primary-" + id)
                .models(List.of("gpt-4o"))
                .status(1)
                .build();
    }

    private DispatchResultVO attempt(String channelId, String upstreamModel) {
        return DispatchResultVO.builder()
                .channel(channel(channelId))
                .upstreamModel(upstreamModel)
                .success(true)
                .build();
    }

    private RoutePlanVO plan(DispatchResultVO... attempts) {
        return RoutePlanVO.builder().requestedModel("gpt-4o").attempts(List.of(attempts)).build();
    }

    private ProxyRequestEntity request() {
        com.alibaba.fastjson.JSONObject body = new com.alibaba.fastjson.JSONObject();
        body.put("model", "gpt-4o");
        body.put("messages", List.of());
        return ProxyRequestEntity.builder()
                .model("gpt-4o")
                .body(body)
                .stream(false)
                .build();
    }

    /** 测试用例：首个渠道即成功，不重试、单次调用、响应归属正确。 */
    @Test
    void execute_succeedsOnFirstAttempt() {
        StubAdaptor adaptor = new StubAdaptor("openai");
        PlanExecutor executor = new PlanExecutor(Map.of("openai", adaptor));

        ProxyResponseEntity response = executor.execute(request(), plan(attempt("a", "gpt-4o")));

        assertTrue(response.isSuccess());
        assertEquals("a", response.getChannelId());
        assertFalse(response.isRetry());
        assertEquals(1, adaptor.forwardCalls.get());
    }

    /** 测试用例：5xx 失败依次切换渠道重试，最终成功且标记 retry=true。 */
    @Test
    void execute_failsOverOn5xxAndMarksRetry() {
        StubAdaptor adaptor = new StubAdaptor("openai");
        adaptor.forwardResults.add(ProxyResponseEntity.builder().success(false).statusCode(502).build());
        adaptor.forwardResults.add(ProxyResponseEntity.builder().success(false).statusCode(500).build());
        adaptor.forwardResults.add(ProxyResponseEntity.builder().success(true).statusCode(200).body("{}").build());
        PlanExecutor executor = new PlanExecutor(Map.of("openai", adaptor));

        ProxyResponseEntity response = executor.execute(request(),
                plan(attempt("a", "gpt-4o"), attempt("b", "gpt-4o"), attempt("c", "gpt-4o")));

        assertTrue(response.isSuccess());
        assertEquals("c", response.getChannelId());
        assertTrue(response.isRetry());
        assertEquals(3, adaptor.forwardCalls.get());
    }

    /** 测试用例：4xx 客户端错误不重试——立即返回失败，后续渠道不再尝试。 */
    @Test
    void execute_doesNotRetryOn4xx() {
        StubAdaptor adaptor = new StubAdaptor("openai");
        adaptor.forwardResults.add(ProxyResponseEntity.builder().success(false).statusCode(401).build());
        PlanExecutor executor = new PlanExecutor(Map.of("openai", adaptor));

        ProxyResponseEntity response = executor.execute(request(),
                plan(attempt("a", "gpt-4o"), attempt("b", "gpt-4o")));

        assertFalse(response.isSuccess());
        assertEquals(401, response.getStatusCode());
        assertEquals(1, adaptor.forwardCalls.get());
    }

    /** 测试用例：每次 attempt 按该渠道的映射重写 body.model（重试切换渠道后正确还原/再映射）。 */
    @Test
    void execute_rewritesBodyModelForMappedAttempt() {
        StubAdaptor adaptor = new StubAdaptor("openai");
        adaptor.forwardResults.add(ProxyResponseEntity.builder().success(false).statusCode(500).build());
        adaptor.forwardResults.add(ProxyResponseEntity.builder().success(true).statusCode(200).body("{}").build());
        PlanExecutor executor = new PlanExecutor(Map.of("openai", adaptor));

        ProxyRequestEntity req = request();
        executor.execute(req, plan(attempt("a", "deepseek-chat"), attempt("b", "gpt-4o")));

        // 第一次 attempt：body.model 被重写为映射后的模型
        assertEquals("deepseek-chat", adaptor.forwardedModels.get(0));
        // 第二次 attempt：body.model 恢复为该渠道自己的上游模型（执行结束后 body 停留在最后一次 attempt 的模型）
        assertEquals("gpt-4o", adaptor.forwardedModels.get(1));
        assertEquals("gpt-4o", ((Map<?, ?>) req.getBody()).get("model"));
    }

    /** 测试用例：Key 池选中的 Key 应用于本次转发，但不篡改共享的 ChannelEntity（避免污染后续请求）。 */
    @Test
    void execute_appliesPooledKeyWithoutMutatingSharedChannel() {
        StubAdaptor adaptor = new StubAdaptor("openai");
        PlanExecutor executor = new PlanExecutor(Map.of("openai", adaptor));

        DispatchResultVO pooled = attempt("a", "gpt-4o");
        pooled.setUpstreamApiKey("sk-pool-xyz");
        ChannelEntity shared = pooled.getChannel();

        executor.execute(request(), plan(pooled));

        assertEquals("sk-pool-xyz", adaptor.forwardedKeys.get(0));
        // 共享实体不被篡改
        assertEquals("sk-primary-a", shared.getApiKey());
    }

    /** 测试用例：全部渠道失败时返回最后一次失败结果（状态码与渠道归属为最后一个 attempt）。 */
    @Test
    void execute_returnsLastFailureWhenAllAttemptsFail() {
        StubAdaptor adaptor = new StubAdaptor("openai");
        adaptor.forwardResults.add(ProxyResponseEntity.builder().success(false).statusCode(502).errorMessage("first down").build());
        adaptor.forwardResults.add(ProxyResponseEntity.builder().success(false).statusCode(503).errorMessage("second down").build());
        PlanExecutor executor = new PlanExecutor(Map.of("openai", adaptor));

        ProxyResponseEntity response = executor.execute(request(), plan(attempt("a", "gpt-4o"), attempt("b", "gpt-4o")));

        assertFalse(response.isSuccess());
        assertEquals(503, response.getStatusCode());
        assertEquals("b", response.getChannelId());
    }

    // ==================== 流式 ====================

    /** 测试用例：流式在首块前失败可安全切换渠道，客户端只收到成功渠道的完整数据流。 */
    @Test
    void stream_failsOverBeforeFirstChunk() {
        StubAdaptor adaptor = new StubAdaptor("openai");
        adaptor.streamBehaviors.add("fail-before-chunk");
        adaptor.streamBehaviors.add("ok");
        PlanExecutor executor = new PlanExecutor(Map.of("openai", adaptor));

        List<String> chunks = new ArrayList<>();
        List<Throwable> errors = new ArrayList<>();
        List<Boolean> complete = new ArrayList<>();

        executor.executeStream(request(), plan(attempt("a", "gpt-4o"), attempt("b", "gpt-4o")),
                chunks::add, errors::add, () -> complete.add(true));

        assertEquals(2, adaptor.streamCalls.get());
        assertEquals(1, chunks.size());
        assertTrue(errors.isEmpty());
        assertEquals(1, complete.size());
    }

    /** 测试用例：首块已发出后中途失败不切换渠道（重试会造成内容重复），直接上抛错误。 */
    @Test
    void stream_doesNotFailOverAfterFirstChunk() {
        StubAdaptor adaptor = new StubAdaptor("openai");
        adaptor.streamBehaviors.add("fail-after-chunk");
        PlanExecutor executor = new PlanExecutor(Map.of("openai", adaptor));

        List<String> chunks = new ArrayList<>();
        List<Throwable> errors = new ArrayList<>();
        AtomicInteger complete = new AtomicInteger();

        executor.executeStream(request(), plan(attempt("a", "gpt-4o"), attempt("b", "gpt-4o")),
                chunks::add, errors::add, complete::incrementAndGet);

        // 首块已发出后失败：不切换渠道，直接上抛错误
        assertEquals(1, adaptor.streamCalls.get());
        assertEquals(1, chunks.size());
        assertEquals(1, errors.size());
        assertEquals(0, complete.get());
    }

    /** 测试用例：所有候选渠道都在首块前失败时，上抛最后一个 attempt 的错误。 */
    @Test
    void stream_errorsWhenAllAttemptsFailBeforeFirstChunk() {
        StubAdaptor adaptor = new StubAdaptor("openai");
        adaptor.streamBehaviors.add("fail-before-chunk");
        adaptor.streamBehaviors.add("fail-before-chunk");
        PlanExecutor executor = new PlanExecutor(Map.of("openai", adaptor));

        List<Throwable> errors = new ArrayList<>();
        executor.executeStream(request(), plan(attempt("a", "gpt-4o"), attempt("b", "gpt-4o")),
                s -> {}, errors::add, () -> {});

        assertEquals(1, errors.size());
        assertEquals(2, adaptor.streamCalls.get());
        UpstreamHttpException failure = assertInstanceOf(UpstreamHttpException.class, errors.get(0));
        assertEquals(502, failure.status());
        assertEquals("invalid_stream", failure.errorCode());
        assertFalse(failure.getMessage().contains("connection refused"));
    }

    /** 测试用例：onChannelSelected 回调上报实际选中渠道（含映射后的上游模型、retry=false）。 */
    @Test
    void stream_reportsChannelSelection() {
        StubAdaptor adaptor = new StubAdaptor("openai");
        adaptor.streamBehaviors.add("ok");
        PlanExecutor executor = new PlanExecutor(Map.of("openai", adaptor));

        List<ProxyResponseEntity> selected = new ArrayList<>();
        executor.executeStream(request(), plan(attempt("a", "deepseek-chat")),
                selected::add, s -> chunksIgnore(), t -> {}, () -> {});

        assertEquals(1, selected.size());
        assertEquals("a", selected.get(0).getChannelId());
        assertEquals("deepseek-chat", selected.get(0).getUpstreamModel());
        assertFalse(selected.get(0).isRetry());
    }

    private void chunksIgnore() {
        // no-op
    }
}
