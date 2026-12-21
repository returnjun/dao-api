package daoha.top.domain.gateway.service.cache;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import daoha.top.domain.channel.model.entity.ChannelEntity;
import lombok.extern.slf4j.Slf4j;
import daoha.top.domain.gateway.adapter.repository.ISemanticCacheRepository;
import daoha.top.domain.gateway.model.entity.SemanticCacheEntity;
import daoha.top.domain.gateway.model.valobj.SemanticCacheSettings;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 语义缓存服务 —— 对齐 Rust 版 semantic_cache 能力。
 * <p>
 * 以项目、接口、当前路由及规范化请求体计算 SHA-256 缓存键做精确命中；
 * 命中直接返回缓存响应并累计命中次数，未命中放行网关并在成功后回填。
 * 流式请求不缓存。
 *
 * @author daohaha
 */
@Slf4j
public class SemanticCacheService {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final ISemanticCacheRepository repository;
    private final SemanticCacheSettings settings;

    public SemanticCacheService(ISemanticCacheRepository repository, SemanticCacheSettings settings) {
        this.repository = repository;
        this.settings = settings;
    }

    /** 缓存是否启用，供网关在请求前置阶段短路判断，避免无谓的键计算 */
    public boolean isEnabled() {
        return settings.isEnabled();
    }

    /** 仅使用当前有权访问的路由元数据。无可用路由时不得返回旧缓存。 */
    public static String buildKey(String apiKeyId, String endpoint, List<ChannelEntity> routes, String requestBody) {
        if (apiKeyId == null || apiKeyId.isBlank() || routes == null || routes.isEmpty()) return null;
        try {
            JSONObject json = JSON.parseObject(requestBody);
            if (json == null || !(json.get("model") instanceof String model)) return null;
            // 不序列化完整实体或凭据。渠道下线、映射变更、配置更新均使旧缓存失效。
            List<String[]> identities = routes.stream()
                    .sorted(java.util.Comparator.comparing(ChannelEntity::getId))
                    .map(route -> new String[] {route.getId(), route.upstreamModel(model), route.getUpdatedAt()})
                    .toList();
            // n、采样参数、user 等均属于请求语义。只统一 JSON 对象字段顺序。
            String canonical = JSON.toJSONString(new Object[] {apiKeyId, endpoint, identities, canonicalize(json)});
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(canonical.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            log.warn("Failed to build semantic cache key");
            return null;
        }
    }

    /**
     * JSON 键排序规范化：递归将 JSONObject 转为 TreeMap（按键的字典序），
     * JSONArray 保持元素原序（数组顺序本身有语义），确保序列化结果稳定。
     */
    private static Object canonicalize(Object value) {
        if (value instanceof JSONObject) {
            Map<String, Object> sorted = new java.util.TreeMap<>();
            for (Map.Entry<String, Object> entry : ((JSONObject) value).entrySet()) {
                sorted.put(entry.getKey(), canonicalize(entry.getValue()));
            }
            return new JSONObject(sorted);
        }
        if (value instanceof com.alibaba.fastjson.JSONArray) {
            com.alibaba.fastjson.JSONArray result = new com.alibaba.fastjson.JSONArray();
            for (Object element : (com.alibaba.fastjson.JSONArray) value) {
                result.add(canonicalize(element));
            }
            return result;
        }
        return value;
    }

    /**
     * 查询缓存；命中时记录命中并返回实体，未命中返回 null。
     * 仓储异常同样降级为未命中——缓存故障绝不能影响主链路转发。
     */
    public SemanticCacheEntity lookup(String cacheKey) {
        if (!settings.isEnabled() || cacheKey == null) return null;
        try {
            SemanticCacheEntity entity = repository.getByKey(cacheKey);
            if (entity == null) return null;
            repository.recordHit(entity.getId());
            return entity;
        } catch (Exception e) {
            log.warn("Semantic cache lookup failed");
            return null;
        }
    }

    /**
     * 回填缓存（仅非流式成功响应）。
     * 写入路径同样只做尽力而为：条数超限时先尝试清过期，失败不影响主请求。
     */
    public synchronized void store(String model, String key, String responseBody,
                      long promptTokens, long completionTokens, long totalTokens) {
        if (!settings.isEnabled() || key == null || responseBody == null || responseBody.isEmpty()) return;
        try {
            // 同一实例串行判断回填容量。过期清理后仍满时跳过回填，不驱逐其他项目的有效响应。
            if (settings.getMaxEntries() > 0 && atCapacity()) {
                repository.evictExpired();
                if (atCapacity()) return;
            }

            String now = LocalDateTime.now().format(FMT);
            String expiresAt = LocalDateTime.now().plusMinutes(settings.getTtlMinutes()).format(FMT);
            repository.upsert(SemanticCacheEntity.builder()
                    .id(UUID.randomUUID().toString().replace("-", ""))
                    .cacheKey(key)
                    .model(model)
                    .requestBody(null)
                    .responseBody(responseBody)
                    .promptTokens(promptTokens)
                    .completionTokens(completionTokens)
                    .totalTokens(totalTokens)
                    .hitCount(0)
                    .createdAt(now)
                    .expiresAt(expiresAt)
                    .build());
        } catch (Exception e) {
            log.warn("Semantic cache store failed");
        }
    }

    private boolean atCapacity() {
        return repository.stats().get("entries") instanceof Number n && n.longValue() >= settings.getMaxEntries();
    }

    /** 管理台：最近缓存列表 */
    public List<SemanticCacheEntity> listRecent(int limit) {
        return repository.listRecent(limit);
    }

    /** 管理台：清空全部缓存条目 */
    public boolean clear() {
        return repository.clear();
    }

    /** 管理台：条目数/命中数等统计信息 */
    public Map<String, Object> stats() {
        return repository.stats();
    }

}
