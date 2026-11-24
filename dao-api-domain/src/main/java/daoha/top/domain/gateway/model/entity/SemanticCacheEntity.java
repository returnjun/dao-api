package daoha.top.domain.gateway.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 语义缓存条目实体
 *
 * @author daohaha
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SemanticCacheEntity {
    private String id;
    private String cacheKey;      // SHA-256(model + 规范化请求体)
    /** 产生该响应的上游模型 */
    private String model;
    /** 原始请求体（截断存储，用于管理台排查命中情况） */
    private String requestBody;
    /** 命中时直接返回给客户端的完整响应体 */
    private String responseBody;
    private long promptTokens;
    private long completionTokens;
    private long totalTokens;
    /** 累计命中次数，用于评估缓存收益 */
    private long hitCount;
    private String createdAt;
    /** 最近一次命中时间（首次写入后为空） */
    private String lastHitAt;
    /** 过期时间，超过后不再命中并等待 evictExpired 清理 */
    private String expiresAt;
}
