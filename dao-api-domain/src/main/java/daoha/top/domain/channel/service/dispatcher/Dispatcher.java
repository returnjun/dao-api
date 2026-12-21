package daoha.top.domain.channel.service.dispatcher;


import daoha.top.domain.channel.adapter.repository.IChannelRepository;
import daoha.top.domain.channel.model.entity.ApiKeyEntity;
import daoha.top.domain.channel.service.IDispatcher;
import daoha.top.domain.channel.model.entity.ChannelApiKeyEntity;
import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.channel.model.valobj.DispatchResultVO;
import daoha.top.domain.channel.model.valobj.RoutePlanVO;
import daoha.top.types.exception.AppException;
import daoha.top.types.enums.ResponseCode;
import lombok.extern.slf4j.Slf4j;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

/**
 * 渠道调度器实现 —— 对齐 Rust 版 core/route_plan.rs。
 * <p>
 * 只负责生成「有序候选清单」：优先级分组保证高优先级渠道优先被尝试，
 * 组内权重随机展开在多渠道间做负载均衡；真正的调用与故障切换交给 PlanExecutor。
 * 计划与执行分离的好处是：候选顺序一次确定，重试时无需重复查询与排序。
 *
 * @author daohaha
 */

@Slf4j
public class Dispatcher implements IDispatcher {

    private final IChannelRepository channelRepository;

    public Dispatcher(IChannelRepository channelRepository) {
        this.channelRepository = channelRepository;
    }

    @Override
    public List<String> listModels(ApiKeyEntity apiKey) {
        return ModelRoutingPolicy.catalog(channelRepository.getEnabledModelConfigurations(), apiKey);
    }

    /**
     * Select a channel for the given model (first candidate of the route plan).
     * 兼容旧调用方；模型无可用渠道时抛出 AppException。
     */
    public DispatchResultVO dispatch(String model) {
        RoutePlanVO plan = planRoute(model, null);
        if (plan.isEmpty()) {
            throw new AppException(ResponseCode.UN_ERROR.getCode(),
                    "No channel supports model: " + model);
        }
        return plan.getAttempts().get(0);
    }

    /**
     * 生成路由计划：优先级分组（高在前）→ 组内权重随机展开，产出有序候选清单。
     * 全程不抛异常：无候选时返回空计划，由执行器决定最终响应（如 503）。
     *
     * @param model           客户端请求的模型名
     * @param allowedChannels 客户端 API Key 的渠道白名单；null/空表示不限制
     */
    public RoutePlanVO planRoute(String model, List<String> allowedChannels) {
        List<ChannelEntity> candidates = ModelRoutingPolicy.candidates(
                channelRepository.getEnabledChannels(), model, allowedChannels);

        if (candidates.isEmpty()) {
            return RoutePlanVO.builder().requestedModel(model).attempts(Collections.emptyList()).build();
        }

        // Group by priority (descending), then weighted-random expand within each group
        Map<Integer, List<ChannelEntity>> byPriority = candidates.stream()
                .collect(Collectors.groupingBy(
                        ch -> ch.getPriority() == null ? 0 : ch.getPriority(),
                        () -> new TreeMap<>(Collections.reverseOrder()),
                        Collectors.toList()));

        List<DispatchResultVO> attempts = new ArrayList<>();
        for (List<ChannelEntity> group : byPriority.values()) {
            attempts.addAll(weightedExpand(group, model));
        }

        // 渠道多 Key 池：为每个 attempt 加权随机选一个启用的上游 Key
        for (DispatchResultVO attempt : attempts) {
            attempt.setUpstreamApiKey(pickChannelKey(attempt.getChannel().getId()));
        }

        log.debug("Planned route with {} candidate(s)", attempts.size());
        return RoutePlanVO.builder().requestedModel(model).attempts(attempts).build();
    }

    @Override
    public RoutePlanVO planChannelTest(ChannelEntity channel, String model) {
        DispatchResultVO attempt = buildAttempt(channel, model);
        attempt.setUpstreamApiKey(pickChannelKey(channel.getId()));
        return RoutePlanVO.builder().requestedModel(model).attempts(List.of(attempt)).build();
    }

    /**
     * 从渠道 Key 池按权重随机选一个启用的 Key；池为空时返回 null（回退渠道主 Key）。
     * 任何异常都吞掉并降级为主 Key——Key 轮换属于增强能力，不能因它阻断请求。
     */
    private String pickChannelKey(String channelId) {
        try {
            List<ChannelApiKeyEntity> keys = channelRepository.getEnabledChannelKeys(channelId);
            if (keys == null || keys.isEmpty()) {
                return null;
            }
            // 经典「轮盘赌」加权抽样：在 [0, totalWeight) 内取随机数，
            // 落在哪个 Key 的累计权重区间就选谁，权重越大被选中概率越高
            int totalWeight = keys.stream()
                    .mapToInt(k -> k.getWeight() == null ? 1 : Math.max(1, k.getWeight()))
                    .sum();
            int r = ThreadLocalRandom.current().nextInt(totalWeight);
            int cumulative = 0;
            for (ChannelApiKeyEntity key : keys) {
                cumulative += Math.max(1, key.getWeight() == null ? 1 : key.getWeight());
                if (r < cumulative) {
                    return key.getApiKey();
                }
            }
            // 理论上不可达（r < totalWeight 必然命中某区间），兜底取最后一个
            return keys.get(keys.size() - 1).getApiKey();
        } catch (Exception e) {
            log.warn("Failed to pick channel key for channel {} ({})", channelId, e.getClass().getSimpleName());
            return null;
        }
    }

    /**
     * 组内按权重进行「无放回加权抽样」，产出随机但尊重权重的有序列表，
     * 兼作负载均衡与故障切换的候选顺序。
     * <p>
     * 实现要点：每轮对剩余池重新计算总权重并抽一次，命中者出池并追加到结果尾部。
     * 这样高权重渠道大概率靠前（被优先尝试），但低权重渠道也保证会出现在候选中，
     * 而不是像有放回抽样那样可能永远轮不到。
     */
    private List<DispatchResultVO> weightedExpand(List<ChannelEntity> group, String model) {
        List<ChannelEntity> pool = new ArrayList<>(group);
        List<DispatchResultVO> ordered = new ArrayList<>(pool.size());

        while (!pool.isEmpty()) {
            int totalWeight = pool.stream()
                    .mapToInt(ch -> ch.getWeight() == null ? 1 : Math.max(1, ch.getWeight()))
                    .sum();
            int r = ThreadLocalRandom.current().nextInt(totalWeight);
            int cumulative = 0;
            Iterator<ChannelEntity> it = pool.iterator();
            while (it.hasNext()) {
                ChannelEntity ch = it.next();
                cumulative += Math.max(1, ch.getWeight() == null ? 1 : ch.getWeight());
                if (r < cumulative) {
                    it.remove();
                    ordered.add(buildAttempt(ch, model));
                    break;
                }
            }
        }
        return ordered;
    }

    private DispatchResultVO buildAttempt(ChannelEntity channel, String model) {
        return DispatchResultVO.builder()
                .channel(channel)
                .upstreamModel(channel.upstreamModel(model))
                .success(true)
                .build();
    }

}
