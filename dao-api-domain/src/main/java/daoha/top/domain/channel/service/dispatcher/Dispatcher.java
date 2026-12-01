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
        List<ChannelEntity> channels = allowedChannels(channelRepository.getEnabledModelConfigurations(),
                apiKey != null ? apiKey.getAllowedChannels() : null);
        Set<String> modelIds = new LinkedHashSet<>();
        for (ChannelEntity channel : channels) {
            modelIds.addAll(channel.configuredModelNames());
        }

        // 模型白名单也可以为未限定模型的渠道提供可枚举的模型名。
        if (apiKey != null && apiKey.getAllowedModels() != null) {
            for (String model : apiKey.getAllowedModels()) {
                if (channels.stream().anyMatch(channel -> supportsModel(channel, model))) {
                    modelIds.add(model);
                }
            }
        }
        return modelIds.stream()
                .filter(model -> model != null && !model.isBlank())
                .filter(model -> apiKey == null || apiKey.allowsModel(model))
                .toList();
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
        List<ChannelEntity> candidates = allowedChannels(channelRepository.getEnabledChannels(), allowedChannels).stream()
                .filter(ch -> supportsModel(ch, model))
                .toList();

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

        log.info("Planned route for model={} with {} candidate(s)", model, attempts.size());
        return RoutePlanVO.builder().requestedModel(model).attempts(attempts).build();
    }

    @Override
    public RoutePlanVO planChannelTest(ChannelEntity channel, String model) {
        DispatchResultVO attempt = buildAttempt(channel, model);
        attempt.setUpstreamApiKey(pickChannelKey(channel.getId()));
        return RoutePlanVO.builder().requestedModel(model).attempts(List.of(attempt)).build();
    }

    private List<ChannelEntity> allowedChannels(List<ChannelEntity> channels, List<String> allowedChannels) {
        if (channels == null) {
            return List.of();
        }
        if (allowedChannels == null || allowedChannels.isEmpty()) {
            return channels;
        }
        Set<String> whitelist = new HashSet<>(allowedChannels);
        return channels.stream().filter(channel -> whitelist.contains(channel.getId())).toList();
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
            log.warn("Failed to pick channel key for channel {}, fallback to primary key", channelId, e);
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
                .upstreamModel(resolveModel(channel, model))
                .success(true)
                .build();
    }

    /** 判断渠道是否支持该模型：models 为空表示不限；否则直连匹配或经 model_mapping 映射匹配 */
    private boolean supportsModel(ChannelEntity channel, String model) {
        if (channel.getModels() == null || channel.getModels().isEmpty()) {
            return true; // empty list = supports all
        }
        // Check direct match
        if (channel.getModels().contains(model)) {
            return true;
        }
        // Check model_mapping keys
        if (channel.getModelMapping() != null) {
            return channel.getModelMapping().containsKey(model);
        }
        return false;
    }

    /** 解析上游真实模型名：命中 model_mapping 则取映射值，否则原样透传 */
    private String resolveModel(ChannelEntity channel, String model) {
        if (channel.getModelMapping() != null && channel.getModelMapping().containsKey(model)) {
            return channel.getModelMapping().get(model);
        }
        return model;
    }
}
