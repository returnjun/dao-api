package daoha.top.domain.channel.service.dispatcher;

import daoha.top.domain.channel.model.entity.ApiKeyEntity;
import daoha.top.domain.channel.model.entity.ChannelEntity;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** 模型目录、路由计划和缓存准入共用同一套渠道与模型匹配规则。 */
public final class ModelRoutingPolicy {
    private ModelRoutingPolicy() {}

    private static List<ChannelEntity> allowed(List<ChannelEntity> channels, List<String> allowedChannels) {
        if (channels == null || channels.isEmpty()) return List.of();
        Set<String> ids = allowedChannels == null ? Set.of() : new HashSet<>(allowedChannels);
        return channels.stream()
                .filter(channel -> Integer.valueOf(1).equals(channel.getStatus()))
                .filter(channel -> ids.isEmpty() || ids.contains(channel.getId()))
                .toList();
    }

    public static List<String> catalog(List<ChannelEntity> channels, ApiKeyEntity key) {
        List<ChannelEntity> eligible = allowed(channels, key == null ? null : key.getAllowedChannels());
        Set<String> names = new LinkedHashSet<>();
        for (ChannelEntity channel : eligible) names.addAll(channel.configuredModelNames());
        // 未限定模型的渠道可以接受项目白名单中的模型，即使上游目录未逐个列出。
        if (key != null && key.getAllowedModels() != null) {
            for (String name : key.getAllowedModels()) {
                if (validModel(name) && eligible.stream().anyMatch(channel -> channel.supportsModel(name))) {
                    names.add(name);
                }
            }
        }
        return names.stream().filter(ModelRoutingPolicy::validModel)
                .filter(name -> key == null || key.allowsModel(name)).toList();
    }

    public static List<ChannelEntity> candidates(List<ChannelEntity> channels, String model,
                                                  List<String> allowedChannels) {
        if (!validModel(model)) return List.of();
        return allowed(channels, allowedChannels).stream().filter(channel -> channel.supportsModel(model)).toList();
    }

    public static boolean validModel(String model) {
        return model != null && !model.isBlank() && model.length() <= 128
                && model.chars().noneMatch(Character::isISOControl);
    }
}
