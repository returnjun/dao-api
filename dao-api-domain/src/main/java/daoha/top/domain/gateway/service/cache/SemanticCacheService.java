package daoha.top.domain.gateway.service.cache;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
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
 * 以「model + 规范化请求体」计算 SHA-256 缓存键做精确命中；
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

    /**
     * 计算缓存键：model + 规范化后的请求体。
     * <p>
     * 剔除 stream/temperature/top_p 等不影响回答语义的字段，
     * 否则同一提问因随机采样参数不同而无法命中。
     * 规范化会对 JSON 对象做键排序（递归到嵌套层级），保证同一语义的请求
     * 即使字段顺序不同也生成相同键。解析失败返回 null（本次不做缓存）。
     */
    public String buildKey(String model, String requestBody) {
        try {
            JSONObject json = JSON.parseObject(requestBody);
            if (json != null) {
                json.remove("stream");
                json.remove("temperature");
                json.remove("top_p");
                json.remove("n");
                json.remove("user");
            }
            String canonicalBody = json != null
                    ? ((JSONObject) canonicalize(json)).toJSONString()
                    : String.valueOf(requestBody);
            String canonical = model + "|" + canonicalBody;
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(canonical.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            log.warn("Failed to build semantic cache key", e);
            return null;
        }
    }

    /**
     * JSON 键排序规范化：递归将 JSONObject 转为 TreeMap（按键的字典序），
     * JSONArray 保持元素原序（数组顺序本身有语义），确保序列化结果稳定。
     */
    @SuppressWarnings("unchecked")
    private Object canonicalize(Object value) {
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
            log.warn("Semantic cache lookup failed", e);
            return null;
        }
    }

    /**
     * 回填缓存（仅非流式成功响应）。
     * 写入路径同样只做尽力而为：条数超限时先尝试清过期，失败不影响主请求。
     */
    public void store(String model, String requestBody, String responseBody,
                      long promptTokens, long completionTokens, long totalTokens) {
        if (!settings.isEnabled() || responseBody == null || responseBody.isEmpty()) return;
        try {
            // 超容量时先清理过期
            Map<String, Object> stats = repository.stats();
            long entries = stats.get("entries") instanceof Number n ? n.longValue() : 0;
            if (settings.getMaxEntries() > 0 && entries >= settings.getMaxEntries()) {
                repository.evictExpired();
            }

            String key = buildKey(model, requestBody);
            if (key == null) return;

            String now = LocalDateTime.now().format(FMT);
            String expiresAt = LocalDateTime.now().plusMinutes(settings.getTtlMinutes()).format(FMT);
            repository.upsert(SemanticCacheEntity.builder()
                    .id(UUID.randomUUID().toString().replace("-", ""))
                    .cacheKey(key)
                    .model(model)
                    .requestBody(truncate(requestBody))
                    .responseBody(truncate(responseBody))
                    .promptTokens(promptTokens)
                    .completionTokens(completionTokens)
                    .totalTokens(totalTokens)
                    .hitCount(0)
                    .createdAt(now)
                    .expiresAt(expiresAt)
                    .build());
        } catch (Exception e) {
            log.warn("Semantic cache store failed", e);
        }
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

    /** 超长内容截断到 64KB 后再入库，防止大响应把存储撑爆 */
    private String truncate(String s) {
        if (s != null && s.length() > 65536) {
            return s.substring(0, 65536);
        }
        return s;
    }
}
