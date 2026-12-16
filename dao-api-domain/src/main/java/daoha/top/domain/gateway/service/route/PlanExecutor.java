package daoha.top.domain.gateway.service.route;

import lombok.extern.slf4j.Slf4j;
import daoha.top.domain.channel.adapter.port.IChannelAdaptor;
import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.channel.model.valobj.DispatchResultVO;
import daoha.top.domain.channel.model.valobj.RoutePlanVO;
import daoha.top.domain.gateway.model.entity.ProxyRequestEntity;
import daoha.top.domain.gateway.model.entity.ProxyResponseEntity;
import daoha.top.domain.gateway.model.valobj.UpstreamHttpException;
import daoha.top.domain.gateway.service.billing.BillingException;
import daoha.top.domain.gateway.service.billing.BillingService;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * 路由计划执行器 —— 对齐 Rust 版 core/plan_executor.rs 的设计。
 * <p>
 * 按计划顺序逐 attempt 执行；非流式遇到网络异常、上游 429 或 5xx 时切换下一个候选渠道；
 * 流式仅在首块数据尚未发出前才允许切换（一旦开始向客户端输出即不可回退）。
 * 每次 attempt 前将 body.model 重写为该渠道映射后的上游模型，保证 model_mapping 真正生效。
 *
 * @author daohaha
 */
@Slf4j
public class PlanExecutor {

    private final Map<String, IChannelAdaptor> adaptorMap;
    private final BillingService billing;

    public PlanExecutor(Map<String, IChannelAdaptor> adaptorMap) {
        this(adaptorMap, null);
    }

    public PlanExecutor(Map<String, IChannelAdaptor> adaptorMap, BillingService billing) {
        this.adaptorMap = adaptorMap;
        this.billing = billing;
    }

    /** 上游限流或额度耗尽只影响当前渠道，可以尝试路由计划中的下一项。 */
    private boolean isRetryable(ProxyResponseEntity response) {
        if (response == null || !response.isSuccess()) {
            if (response == null) return true;
            int code = response.getStatusCode();
            return code == 0 || code == 429 || code >= 500;
        }
        return false;
    }

    /**
     * 非流式执行：逐 attempt 尝试，直到成功或候选耗尽。
     * <p>
     * 返回值语义：优先返回首个成功响应；遇到其他 4xx 等不可重试失败立即返回；
     * 候选耗尽则返回最后一次可重试的失败响应（保留上游原始错误信息便于排查），
     * 若从未产生过任何响应（如所有渠道都缺少适配器）则构造 502 兜底。
     */
    public ProxyResponseEntity execute(ProxyRequestEntity request, RoutePlanVO plan) {
        if (plan == null || plan.isEmpty()) {
            return ProxyResponseEntity.builder()
                    .success(false)
                    .errorMessage("No available channel for model: " + request.getModel())
                    .statusCode(503)
                    .build();
        }

        String originalModel = request.getModel();
        ProxyResponseEntity last = null;
        int attemptCount = 0;

        for (DispatchResultVO attempt : plan.getAttempts()) {
            attemptCount++;
            ChannelEntity channel = effectiveChannel(attempt);
            IChannelAdaptor adaptor = adaptorMap.get(channel.getType().getValue());
            if (adaptor == null) {
                log.warn("Attempt {} channel={} has no adaptor for type {}", attemptCount, channel.getName(), channel.getType().getValue());
                continue;
            }

            // 重写模型：request 与 body 双写，保证 model_mapping 生效
            applyModel(request, originalModel, attempt.getUpstreamModel());

            ProxyResponseEntity response = forwardAttempt(request, channel, adaptor);
            response.setChannelId(channel.getId());
            response.setChannelName(channel.getName());
            response.setUpstreamModel(attempt.getUpstreamModel());
            response.setRetry(attemptCount > 1);

            if (response.isSuccess()) {
                log.info("Plan attempt {} succeeded channel={} model={} -> {}",
                        attemptCount, channel.getName(), originalModel, attempt.getUpstreamModel());
                return response;
            }

            last = response;
            if (!isRetryable(response)) {
                log.warn("Attempt {} failed non-retryable status={} channel={}", attemptCount, response.getStatusCode(), channel.getName());
                return response;
            }
            log.warn("Attempt {} failed status={} channel={}, trying next candidate",
                    attemptCount, response.getStatusCode(), channel.getName());
        }

        return last != null ? last : ProxyResponseEntity.builder()
                .success(false)
                .errorMessage("All channel attempts failed for model: " + originalModel)
                .statusCode(502)
                .build();
    }

    private ProxyResponseEntity forwardAttempt(ProxyRequestEntity request, ChannelEntity channel, IChannelAdaptor adaptor) {
        BillingService.Attempt charge = openCharge(request);
        try {
            ProxyResponseEntity response = adaptor.forward(channel, request);
            if (charge != null) {
                if (response.isSuccess()) charge.observe(response.getBody());
                int status = response.getStatusCode();
                charge.settle(response.isSuccess(), status >= 400 && status < 500);
            }
            return response;
        } finally {
            if (charge != null) charge.settle(false, false);
        }
    }

    private BillingService.Attempt openCharge(ProxyRequestEntity request) {
        return request.getBillingQuote() == null ? null : billing.open(request.getBillingQuote());
    }

    /**
     * 流式执行：失败且首块未发出时切换下一个候选渠道；首块已发出则不可回退，直接上抛错误。
     */
    public void executeStream(ProxyRequestEntity request,
                              RoutePlanVO plan,
                              Consumer<String> onChunk,
                              Consumer<Throwable> onError,
                              Runnable onComplete) {
        executeStream(request, plan, null, onChunk, onError, onComplete);
    }

    /**
     * 流式执行（带渠道选定回调）：onChannelSelected 在每次 attempt 启动时回调，
     * 携带该次渠道归属信息（channelId/channelName/upstreamModel/retry）。
     */
    public void executeStream(ProxyRequestEntity request,
                              RoutePlanVO plan,
                              Consumer<ProxyResponseEntity> onChannelSelected,
                              Consumer<String> onChunk,
                              Consumer<Throwable> onError,
                              Runnable onComplete) {
        if (plan == null || plan.isEmpty()) {
            onError.accept(new RuntimeException("No available channel for model: " + request.getModel()));
            return;
        }

        String originalModel = request.getModel();
        AtomicInteger index = new AtomicInteger(0);
        AtomicBoolean firstChunkSent = new AtomicBoolean(false);

        // 包装 onChunk：记录首块是否已发出
        Consumer<String> chunkGuard = chunk -> {
            firstChunkSent.set(true);
            onChunk.accept(chunk);
        };

        tryAttempt(request, plan, index, originalModel, chunkGuard, firstChunkSent, onChannelSelected, onError, onComplete);
    }

    /**
     * 流式故障切换的递归实现，要点：
     * <ul>
     *   <li>用 AtomicInteger 传递候选下标，递归推进到下一个 attempt，候选耗尽时上抛错误；</li>
     *   <li>每个 attempt 重新包装 onError 为 errorGuard：仅当首块未发出且还有候选时才切换，
     *       避免把已输出一半的流悄悄换渠道导致内容重复/错乱；</li>
     *   <li>forwardStream 同步抛出的异常也走 errorGuard，与回调路径的切换语义保持一致。</li>
     * </ul>
     */
    private void tryAttempt(ProxyRequestEntity request,
                            RoutePlanVO plan,
                            AtomicInteger index,
                            String originalModel,
                            Consumer<String> chunkGuard,
                            AtomicBoolean firstChunkSent,
                            Consumer<ProxyResponseEntity> onChannelSelected,
                            Consumer<Throwable> onError,
                            Runnable onComplete) {
        int attemptCount = index.get() + 1;
        if (attemptCount > plan.getAttempts().size()) {
            onError.accept(new RuntimeException("All channel attempts failed for model: " + originalModel));
            return;
        }

        DispatchResultVO attempt = plan.getAttempts().get(index.get());
        ChannelEntity channel = effectiveChannel(attempt);
        IChannelAdaptor adaptor = adaptorMap.get(channel.getType().getValue());
        if (adaptor == null) {
            log.warn("Stream attempt {} channel={} has no adaptor for type {}", attemptCount, channel.getName(), channel.getType().getValue());
            index.incrementAndGet();
            tryAttempt(request, plan, index, originalModel, chunkGuard, firstChunkSent, onChannelSelected, onError, onComplete);
            return;
        }

        applyModel(request, originalModel, attempt.getUpstreamModel());
        BillingService.Attempt charge;
        try {
            charge = openCharge(request);
        } catch (BillingException e) {
            onError.accept(e);
            return;
        }
        log.info("Stream plan attempt {} channel={} model={} -> {}",
                attemptCount, channel.getName(), originalModel, attempt.getUpstreamModel());

        if (onChannelSelected != null) {
            ProxyResponseEntity meta = ProxyResponseEntity.builder()
                    .channelId(channel.getId())
                    .channelName(channel.getName())
                    .upstreamModel(attempt.getUpstreamModel())
                    .retry(attemptCount > 1)
                    .build();
            try { onChannelSelected.accept(meta); } catch (Exception ignored) {}
        }

        // 包装 onError：首块未发出且还有候选时切换下一个渠道
        Consumer<Throwable> errorGuard = error -> {
            if (charge != null) {
                charge.settle(false, error instanceof UpstreamHttpException upstream && upstream.rejectedRequest());
            }
            if (!firstChunkSent.get() && index.get() + 1 < plan.getAttempts().size()) {
                log.warn("Stream attempt {} failed before first chunk ({}), trying next candidate",
                        attemptCount, error.getMessage());
                index.incrementAndGet();
                tryAttempt(request, plan, index, originalModel, chunkGuard, firstChunkSent, onChannelSelected, onError, onComplete);
            } else {
                onError.accept(error);
            }
        };

        Consumer<String> meteredChunk = charge == null ? chunkGuard : chunk -> {
            charge.observe(chunk);
            chunkGuard.accept(chunk);
        };
        Runnable complete = charge == null ? onComplete : () -> {
            charge.settle(true, false);
            onComplete.run();
        };
        try {
            adaptor.forwardStream(channel, request, meteredChunk, errorGuard, complete);
        } catch (Exception e) {
            errorGuard.accept(e);
        } finally {
            if (charge != null) charge.settle(false, false);
        }
    }

    /** 将 body.model 与 request.model 统一重写为该 attempt 的上游模型 */
    private void applyModel(ProxyRequestEntity request, String originalModel, String upstreamModel) {
        String target = upstreamModel != null ? upstreamModel : originalModel;
        request.setModel(target);
        if (request.getBody() instanceof Map<?, ?> bodyMap) {
            @SuppressWarnings("unchecked")
            Map<String, Object> body = (Map<String, Object>) bodyMap;
            body.put("model", target);
        }
    }

    /**
     * 生效渠道：多 Key 池选中了上游 Key 时，以浅拷贝覆盖 apiKey，
     * 避免并发请求间共享的 ChannelEntity 被篡改。
     */
    private ChannelEntity effectiveChannel(DispatchResultVO attempt) {
        ChannelEntity channel = attempt.getChannel();
        if (attempt.getUpstreamApiKey() == null) {
            return channel;
        }
        return ChannelEntity.builder()
                .id(channel.getId())
                .name(channel.getName())
                .type(channel.getType())
                .baseUrl(channel.getBaseUrl())
                .apiKey(attempt.getUpstreamApiKey())
                .models(channel.getModels())
                .status(channel.getStatus())
                .priority(channel.getPriority())
                .weight(channel.getWeight())
                .config(channel.getConfig())
                .modelMapping(channel.getModelMapping())
                .lastTestAt(channel.getLastTestAt())
                .lastTestOk(channel.getLastTestOk())
                .createdAt(channel.getCreatedAt())
                .updatedAt(channel.getUpdatedAt())
                .build();
    }
}
