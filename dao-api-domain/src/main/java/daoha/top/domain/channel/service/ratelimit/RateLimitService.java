package daoha.top.domain.channel.service.ratelimit;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.common.util.concurrent.RateLimiter;
import org.springframework.stereotype.Service;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

/**
 * API Key 实时限流服务（Guava 令牌桶实现）。
 * <p>
 * 设计要点（参考 ai-mcp-gateway AuthRateLimitService 并做三处修正）：
 * <ol>
 *   <li><b>语义正向</b> —— 其 rateLimit() 返回 !tryAcquire()（true=被限），
 *       调用方极易写反；本实现直接暴露 tryAcquire() 正向语义。</li>
 *   <li><b>缓存键携带限速值</b> —— 键为 "apiKey:rateLimit" 而非仅 apiKey。
 *       管理员调整限速后立即生效（新键新建限流器），旧条目靠
 *       expireAfterAccess(1h) 自然回收，无需失效广播。</li>
 *   <li><b>限速值随调用传入</b> —— 不在本服务内反查仓储，避免每次请求都查库；
 *       实体由过滤器一次性查出后传递，服务保持纯内存、无 I/O，便于单测。</li>
 * </ol>
 * 限速换算：rateLimitPerMinute（次/分钟）÷ 60 = permitsPerSecond（次/秒）。
 * Guava RateLimiter 为平滑限速（令牌桶初始为空，闲置时按速率累积，
 * 最大突发存量约 1 秒的配额）：请求间隔低于 1/rate 秒时会被拒绝，
 * 闲置一段时间后可恢复最多约 1 秒配额的突发。瞬时超限请求由
 * tryAcquire 非阻塞拒绝（返回 429），绝不在 servlet 线程上阻塞等待。
 * <p>
 * 线程安全性：RateLimiter 本身线程安全；Guava Cache 的 get(key, Callable)
 * 对同一键保证至多一次加载，并发请求不会重复创建限流器。
 *
 * @author daohaha
 */
@Service
public class RateLimitService implements IRateLimitService {

    /**
     * 限流器缓存：键 = "apiKey:rateLimitPerMinute"，值 = 对应速率的令牌桶。
     * expireAfterAccess(1h)：1 小时未访问的 Key 自动回收，
     * 避免大量历史 Key 的限流器常驻内存。
     */
    private final Cache<String, RateLimiter> limiterCache = CacheBuilder.newBuilder()
            .expireAfterAccess(1, TimeUnit.HOURS)
            .build();

    @Override
    public boolean tryAcquire(String apiKey, Integer rateLimitPerMinute) {
        // 未配置限速（NULL/0/负数）→ 不限速，直接放行
        if (apiKey == null || apiKey.isEmpty() || rateLimitPerMinute == null || rateLimitPerMinute <= 0) {
            return true;
        }

        String permitsKey = apiKey + ":" + rateLimitPerMinute;
        double permitsPerSecond = rateLimitPerMinute / 60.0;

        try {
            RateLimiter limiter = limiterCache.get(permitsKey, () -> RateLimiter.create(permitsPerSecond));
            // tryAcquire 非阻塞：拿不到令牌立即返回 false（过滤器据此返回 429），
            // 绝不在 servlet 线程上阻塞等待，避免拖垮容器线程池
            return limiter.tryAcquire();
        } catch (ExecutionException e) {
            // 限流器创建失败属于基础设施异常：放行并记录，
            // 与过滤器"宁可放行不误杀"的过期判断策略保持一致
            return true;
        }
    }
}
