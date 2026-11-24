package daoha.top.infrastructure.adapter.repository;

import com.alibaba.fastjson.JSON;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Repository;
import daoha.top.domain.gateway.adapter.repository.ISemanticCacheRepository;
import daoha.top.domain.gateway.model.entity.SemanticCacheEntity;
import daoha.top.infrastructure.dao.ISemanticCacheDao;
import daoha.top.infrastructure.dao.po.SemanticCachePO;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 语义缓存仓储实现，实现领域端口 ISemanticCacheRepository。
 * <p>
 * 语义缓存以 cache_key（SHA-256(model + 规范化请求)）做精确命中，
 * 本类负责 semantic_cache 表的读写、命中统计回写与过期/清空操作，
 * 并在 PO 与领域实体间转换（NULL 数值字段归一为 0，避免上层空指针）。
 *
 * @author daohaha
 */
@Slf4j
@Repository
public class SemanticCacheRepository implements ISemanticCacheRepository {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final ISemanticCacheDao dao;

    public SemanticCacheRepository(ISemanticCacheDao dao) {
        this.dao = dao;
    }

    @Override
    public SemanticCacheEntity getByKey(String cacheKey) {
        SemanticCachePO po = dao.getByKey(cacheKey);
        return po != null ? toEntity(po) : null;
    }

    @Override
    public void upsert(SemanticCacheEntity entity) {
        dao.upsert(toPO(entity));
    }

    @Override
    public boolean recordHit(String id) {
        // 命中即回写 hit_count+1 与 last_hit_at，评估缓存节省的调用量
        return dao.recordHit(id, java.time.LocalDateTime.now().format(FMT)) > 0;
    }

    @Override
    public List<SemanticCacheEntity> listRecent(int limit) {
        return dao.listRecent(limit).stream().map(this::toEntity).collect(Collectors.toList());
    }

    @Override
    public boolean clear() {
        // DELETE 全表返回受影响行数，0 行也视为清空成功，故用 >= 0 判定
        return dao.clear() >= 0;
    }

    @Override
    public int evictExpired() {
        return dao.evictExpired();
    }

    @Override
    public Map<String, Object> stats() {
        return dao.stats();
    }

    private SemanticCacheEntity toEntity(SemanticCachePO po) {
        return SemanticCacheEntity.builder()
                .id(po.getId())
                .cacheKey(po.getCacheKey())
                .model(po.getModel())
                .requestBody(po.getRequestBody())
                .responseBody(po.getResponseBody())
                .promptTokens(po.getPromptTokens() != null ? po.getPromptTokens() : 0)
                .completionTokens(po.getCompletionTokens() != null ? po.getCompletionTokens() : 0)
                .totalTokens(po.getTotalTokens() != null ? po.getTotalTokens() : 0)
                .hitCount(po.getHitCount() != null ? po.getHitCount() : 0)
                .createdAt(po.getCreatedAt())
                .lastHitAt(po.getLastHitAt())
                .expiresAt(po.getExpiresAt())
                .build();
    }

    private SemanticCachePO toPO(SemanticCacheEntity entity) {
        return SemanticCachePO.builder()
                .id(entity.getId())
                .cacheKey(entity.getCacheKey())
                .model(entity.getModel())
                .requestBody(entity.getRequestBody())
                .responseBody(entity.getResponseBody())
                .promptTokens(entity.getPromptTokens())
                .completionTokens(entity.getCompletionTokens())
                .totalTokens(entity.getTotalTokens())
                .hitCount(entity.getHitCount())
                .createdAt(entity.getCreatedAt())
                .lastHitAt(entity.getLastHitAt())
                .expiresAt(entity.getExpiresAt())
                .build();
    }
}
