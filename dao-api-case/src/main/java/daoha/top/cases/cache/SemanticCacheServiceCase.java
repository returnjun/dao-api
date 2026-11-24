package daoha.top.cases.cache;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import daoha.top.api.ISemanticCacheService;
import daoha.top.domain.gateway.model.entity.SemanticCacheEntity;
import daoha.top.domain.gateway.service.cache.SemanticCacheService;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 语义缓存管理用例。
 * <p>
 * case 应用层：为管理台提供语义缓存的只读观测（最近条目、统计）与清理能力，
 * 转发委托 domain 层 {@link SemanticCacheService}（缓存命中/存储逻辑在数据面
 * ProxyServiceCase 中编排，不经过本用例）。
 *
 * @author daohaha
 */
@Slf4j
@Service
public class SemanticCacheServiceCase implements ISemanticCacheService {

    private final SemanticCacheService cacheService;

    public SemanticCacheServiceCase(SemanticCacheService cacheService) {
        this.cacheService = cacheService;
    }

    /** 最近 limit 条缓存条目，映射为摘要视图（不含完整响应体，控制响应体积）。 */
    @Override
    public List<Map<String, Object>> listRecent(int limit) {
        return cacheService.listRecent(limit).stream()
                .map(this::toMap)
                .collect(Collectors.toList());
    }

    /** 清空全部缓存（模型或提示词变更后的失效手段）。 */
    @Override
    public boolean clear() {
        return cacheService.clear();
    }

    /** 缓存运行统计（条目数、命中情况、开关状态），供管理台观测缓存收益。 */
    @Override
    public Map<String, Object> stats() {
        return cacheService.stats();
    }

    /** 实体 → 摘要 Map：命中数/Token/时间字段全量保留，响应体仅取预览。 */
    private Map<String, Object> toMap(SemanticCacheEntity entity) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", entity.getId());
        map.put("model", entity.getModel());
        // 管理台只展示摘要，不返回完整响应体
        map.put("requestPreview", preview(entity.getRequestBody()));
        map.put("responsePreview", preview(entity.getResponseBody()));
        map.put("promptTokens", entity.getPromptTokens());
        map.put("completionTokens", entity.getCompletionTokens());
        map.put("totalTokens", entity.getTotalTokens());
        map.put("hitCount", entity.getHitCount());
        map.put("createdAt", entity.getCreatedAt());
        map.put("lastHitAt", entity.getLastHitAt());
        map.put("expiresAt", entity.getExpiresAt());
        return map;
    }

    /** 文本预览：超过 200 字符截断加省略号，仅用于管理台展示。 */
    private String preview(String s) {
        if (s == null) return null;
        return s.length() > 200 ? s.substring(0, 200) + "..." : s;
    }
}
