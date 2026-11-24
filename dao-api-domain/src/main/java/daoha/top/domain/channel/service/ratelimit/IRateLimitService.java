package daoha.top.domain.channel.service.ratelimit;

/**
 * API Key 实时限流服务（领域服务接口）。
 * <p>
 * 设计参考 ai-mcp-gateway 的 AuthRateLimitService（Guava RateLimiter 令牌桶），
 * 但修正了其语义反转问题：该方法采用正向语义，返回 true 表示放行。
 * <p>
 * 与配额（quota_limit，累计总量）的区别：
 * <ul>
 *   <li>配额 —— 生命周期内的累计请求/费用总量，耗尽后 Key 长期不可用（需管理员调整）；</li>
 *   <li>限流 —— 单位时间内的瞬时请求速率，超限仅等待下一个令牌周期即可恢复。</li>
 * </ul>
 * 两者互补：配额防"总量超用"，限流防"瞬时打满穿透到上游渠道"。
 *
 * @author daohaha
 */
public interface IRateLimitService {

    /**
     * 尝试为指定 API Key 获取一个请求令牌。
     *
     * @param apiKey             API Key 标识（限流粒度为 Key 级）
     * @param rateLimitPerMinute 每分钟允许的请求数；null 或 <=0 表示不限速，直接放行
     * @return true=放行（拿到令牌或不限速）；false=被限流（应返回 429）
     */
    boolean tryAcquire(String apiKey, Integer rateLimitPerMinute);
}
