package daoha.top.domain.gateway.service.proxy;


import daoha.top.domain.channel.adapter.port.IChannelAdaptor;
import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.channel.service.IDispatcher;
import daoha.top.domain.channel.model.valobj.RoutePlanVO;
import daoha.top.domain.gateway.service.IGatewayService;
import daoha.top.domain.gateway.service.billing.BillingService;
import daoha.top.domain.gateway.service.route.PlanExecutor;
import daoha.top.domain.gateway.model.entity.ProxyRequestEntity;
import daoha.top.domain.gateway.model.entity.ProxyResponseEntity;
import lombok.extern.slf4j.Slf4j;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
/**
 * 网关代理服务 —— 计划（Dispatcher.planRoute）与执行（PlanExecutor）分离，
 * 支持优先级 + 权重负载均衡、模型映射与跨渠道故障切换。
 * 对齐 Rust 版 core 的 route_plan / plan_executor 三段式调度。
 *
 * @author daohaha
 */

@Slf4j
public class ProxyService implements IGatewayService {

    private final IDispatcher dispatcher;
    private final PlanExecutor planExecutor;

    /** 按渠道类型建立适配器索引，执行器根据 attempt 渠道类型在 O(1) 内定位转发实现 */
    public ProxyService(IDispatcher dispatcher, List<IChannelAdaptor> adaptors, BillingService billing) {
        this.dispatcher = dispatcher;
        Map<String, IChannelAdaptor> adaptorMap = new ConcurrentHashMap<>();
        for (IChannelAdaptor adaptor : adaptors) {
            adaptorMap.put(adaptor.getType(), adaptor);
        }
        this.planExecutor = new PlanExecutor(adaptorMap, billing);
    }

    @Override
    public ProxyResponseEntity forward(ProxyRequestEntity request) {
        return forward(request, null);
    }

    @Override
    public ProxyResponseEntity forward(ProxyRequestEntity request, List<String> allowedChannels) {
        long start = System.nanoTime();
        // 三段式：计划（选渠道）→ 执行（带故障切换）→ 计时收尾
        RoutePlanVO plan = dispatcher.planRoute(request.getModel(), allowedChannels);
        return execute(request, plan, start);
    }

    @Override
    public ProxyResponseEntity testChannelModel(ProxyRequestEntity request, ChannelEntity channel) {
        long start = System.nanoTime();
        RoutePlanVO plan = dispatcher.planChannelTest(channel, request.getModel());
        return execute(request, plan, start);
    }

    private ProxyResponseEntity execute(ProxyRequestEntity request, RoutePlanVO plan, long start) {
        ProxyResponseEntity response = planExecutor.execute(request, plan);
        response.setDurationMs(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
        return response;
    }

    @Override
    public void forwardStream(ProxyRequestEntity request,
                               Consumer<String> onChunk,
                               Consumer<Throwable> onError,
                               Runnable onComplete) {
        forwardStream(request, null, null, onChunk, onError, onComplete);
    }

    @Override
    public void forwardStream(ProxyRequestEntity request,
                              List<String> allowedChannels,
                              Consumer<String> onChunk,
                              Consumer<Throwable> onError,
                              Runnable onComplete) {
        forwardStream(request, allowedChannels, null, onChunk, onError, onComplete);
    }

    @Override
    public void forwardStream(ProxyRequestEntity request,
                              List<String> allowedChannels,
                              Consumer<ProxyResponseEntity> onChannelSelected,
                              Consumer<String> onChunk,
                              Consumer<Throwable> onError,
                              Runnable onComplete) {
        // 流式的计划生成与非流式共用；切换/回退逻辑全部封装在 PlanExecutor 内部
        RoutePlanVO plan = dispatcher.planRoute(request.getModel(), allowedChannels);
        planExecutor.executeStream(request, plan, onChannelSelected, onChunk, onError, onComplete);
    }
}
