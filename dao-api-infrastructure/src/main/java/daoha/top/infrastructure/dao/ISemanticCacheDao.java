package daoha.top.infrastructure.dao;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import daoha.top.infrastructure.dao.po.SemanticCachePO;

import java.util.List;
import java.util.Map;

/**
 * 语义缓存 DAO
 *
 * @author daohaha
 */
@Mapper
public interface ISemanticCacheDao {

    /**
     * 按 cache_key 查询未过期的缓存条目（SQL 内同时校验 expires_at），精确命中时调用。
     */
    SemanticCachePO getByKey(@Param("cacheKey") String cacheKey);

    /**
     * 写入或覆盖缓存条目：cache_key 唯一键冲突时更新响应体与 token 统计（ON DUPLICATE KEY UPDATE）。
     */
    int upsert(SemanticCachePO po);

    /**
     * 命中后回写统计：hit_count 自增并刷新 last_hit_at，用于评估缓存收益。
     */
    int recordHit(@Param("id") String id, @Param("lastHitAt") String lastHitAt);

    /**
     * 按创建时间倒序取最近 limit 条缓存，供管理端查看。
     */
    List<SemanticCachePO> listRecent(@Param("limit") int limit);

    /**
     * 清空全部缓存（手动触发或达到 max-entries 上限时的兜底策略）。
     */
    int clear();

    /**
     * 物理删除已过期（expires_at <= NOW()）的条目，供定时清理复用空间。
     */
    int evictExpired();

    /**
     * 汇总统计：条目数与累计命中次数。
     */
    Map<String, Object> stats();
}
