package daoha.top.domain.gateway.adapter.repository;

import daoha.top.domain.gateway.model.entity.SemanticCacheEntity;

import java.util.List;

/**
 * 语义缓存仓储端口
 * <p>
 * 注意：当前命中策略为缓存键精确匹配（SHA-256），
 * 「语义」近似召回留待向量检索扩展，本接口是唯一需要替换的端口。
 *
 * @author daohaha
 */
public interface ISemanticCacheRepository {

    /** 按缓存键查询（未过期） */
    SemanticCacheEntity getByKey(String cacheKey);

    /** 写入/刷新缓存 */
    void upsert(SemanticCacheEntity entity);

    /** 记录命中 */
    boolean recordHit(String id);

    /** 最近缓存列表（管理台） */
    List<SemanticCacheEntity> listRecent(int limit);

    /** 清空缓存 */
    boolean clear();

    /** 清理过期条目，返回清理数量 */
    int evictExpired();

    /** 统计信息：entries/hits */
    java.util.Map<String, Object> stats();
}
