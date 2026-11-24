package daoha.top.infrastructure.dao.po;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 语义缓存 PO，对应表 semantic_cache。
 * <p>
 * 网关对（model + 规范化后的 messages）做 SHA-256 得到 cache_key 作为唯一键，
 * 精确命中时直接回放缓存的响应体，省去一次上游调用与 token 消耗。
 * <p>
 * 字段含义：
 * <ul>
 *   <li>id —— 主键（UUID）</li>
 *   <li>cacheKey —— 缓存键，SHA-256(model + 规范化请求内容)，表内唯一索引</li>
 *   <li>model —— 请求模型（参与哈希，不同模型不共享缓存）</li>
 *   <li>requestBody —— 原始请求体（便于排查与审计）</li>
 *   <li>responseBody —— 缓存的上游响应体，命中时原样返回</li>
 *   <li>promptTokens / completionTokens / totalTokens —— 首次真实调用产生的 token 消耗</li>
 *   <li>hitCount —— 累计命中次数，用于统计缓存收益</li>
 *   <li>createdAt / lastHitAt —— 创建/最后命中时间</li>
 *   <li>expiresAt —— 过期时间（TTL），NULL 表示不过期；过期条目由定时清理回收</li>
 * </ul>
 *
 * @author daohaha
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SemanticCachePO {
    private String id;
    private String cacheKey;
    private String model;
    private String requestBody;
    private String responseBody;
    private Long promptTokens;
    private Long completionTokens;
    private Long totalTokens;
    private Long hitCount;
    private String createdAt;
    private String lastHitAt;
    private String expiresAt;
}
