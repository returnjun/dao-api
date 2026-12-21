package daoha.top.domain.channel.service.catalog;

import java.time.Duration;
import java.util.*;
import daoha.top.domain.channel.service.dispatcher.ModelRoutingPolicy;

/** 只处理完整、可信的上游目录。超时、鉴权失败和错误协议的测试都不能证明模型下架。 */
public final class ModelCatalogPolicy {
    public static final long GRACE_MS = Duration.ofDays(30).toMillis();

    public record Plan(List<String> models, Map<String, Long> missingSince, int added, int removed) {}

    private ModelCatalogPolicy() {}

    public static final String EXCLUSIONS = "modelSyncExcluded";

    public static Set<String> exclusions(Map<String, Object> config) {
        if (config == null || !(config.get(EXCLUSIONS) instanceof Collection<?> values)) return Set.of();
        Set<String> result = new LinkedHashSet<>();
        for (Object value : values) if (value instanceof String id && !id.isBlank()) result.add(id);
        return result;
    }

    /** 用户取消勾选的模型在后续同步中保持排除，尚未发布的新模型仍可自动发现。 */
    public static List<String> excludedFrom(List<String> discovered, List<String> selected) {
        Set<String> options = new LinkedHashSet<>(discovered);
        if (options.isEmpty() || options.stream().anyMatch(id -> !ModelRoutingPolicy.validModel(id))
                || selected == null || selected.isEmpty() || !options.containsAll(selected)) {
            throw new IllegalArgumentException("请从检测到的目录中至少选择一个模型");
        }
        options.removeAll(new HashSet<>(selected));
        return List.copyOf(options);
    }

    public static Plan reconcile(List<String> current, Map<String, String> aliases,
                                 List<List<String>> catalogs, Map<String, Long> previousMissing,
                                 Set<String> successful, long now) {
        return reconcile(current, aliases, catalogs, previousMissing, successful, now, Set.of());
    }

    public static Plan reconcile(List<String> current, Map<String, String> aliases,
                                 List<List<String>> catalogs, Map<String, Long> previousMissing,
                                 Set<String> successful, long now, Set<String> excluded) {
        if (catalogs.isEmpty() || catalogs.stream().anyMatch(List::isEmpty)) {
            throw new IllegalArgumentException("模型目录不完整");
        }
        // 路由会在启用的 Key 中随机轮换。自动新增要求每把 Key 都能用，移除要求每把 Key 都缺失。
        Set<String> available = new HashSet<>();
        Set<String> common = new LinkedHashSet<>(catalogs.get(0));
        for (List<String> catalog : catalogs) {
            Set<String> ids = new LinkedHashSet<>(catalog);
            available.addAll(ids);
            common.retainAll(ids);
        }
        Set<String> protectedIds = new HashSet<>(aliases.keySet());
        protectedIds.addAll(aliases.values());
        Set<String> result = new LinkedHashSet<>(current);
        Map<String, Long> missing = new LinkedHashMap<>();
        int removed = 0;
        for (String model : current) {
            if (available.contains(model) || protectedIds.contains(model) || successful.contains(model)) continue;
            long since = previousMissing.getOrDefault(model, now);
            if (now - since > GRACE_MS) {
                if (result.remove(model)) removed++;
            } else {
                missing.put(model, since);
            }
        }
        int before = result.size();
        common.removeAll(aliases.keySet());
        common.removeAll(excluded);
        result.addAll(common);
        // 空列表在 Dispatcher 中代表通配，不能因同步意外放宽路由范围。
        if (result.isEmpty()) throw new IllegalStateException("没有可供全部密钥使用的共同模型");
        return new Plan(List.copyOf(result), missing, result.size() - before, removed);
    }
}
