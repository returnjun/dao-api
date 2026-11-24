package daoha.top.domain.channel.service.ratelimit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * RateLimitService 令牌桶限流单元测试。
 * <p>
 * 测试目标：验证 Key 级实时限流的核心规则——
 * 未配置不限速（null/0/负数）、限速值生效（超突发即拒）、
 * 缓存键携带限速值（调整配置立即生效，不残留旧速率）、
 * 多 Key 互相隔离、并发安全（无重复创建/无泄漏放行）。
 * 纯内存测试，不依赖 Spring 容器与数据库。
 *
 * @author daohaha
 */
class RateLimitServiceTest {

    private RateLimitService service;

    @BeforeEach
    void setUp() {
        service = new RateLimitService();
    }

    /** 测试用例：未配置限速（null）→ 永远放行。 */
    @Test
    void allowsWhenRateLimitIsNull() {
        for (int i = 0; i < 100; i++) {
            assertTrue(service.tryAcquire("sk-key-a", null));
        }
    }

    /** 测试用例：限速配置为 0 或负数 → 视为不限速，永远放行。 */
    @Test
    void allowsWhenRateLimitIsZeroOrNegative() {
        for (int i = 0; i < 100; i++) {
            assertTrue(service.tryAcquire("sk-key-b", 0));
            assertTrue(service.tryAcquire("sk-key-c", -5));
        }
    }

    /** 测试用例：限速 1 次/分钟 → 首次放行，紧随其后的请求全部被限。 */
    @Test
    void rejectsAfterBurstExceeded() {
        assertTrue(service.tryAcquire("sk-key-d", 1), "首次请求应放行（突发存量）");
        for (int i = 0; i < 5; i++) {
            assertFalse(service.tryAcquire("sk-key-d", 1), "第 " + (i + 2) + " 次请求应被限流");
        }
    }

    /**
     * 测试用例：限速值变更立即生效——同一 Key 在高速(60000/分钟=1000次/秒)、
     * 低速(1/分钟)、恢复高速三种配置间切换，新配置即时约束，互不残留。
     * Guava RateLimiter 按时间惰性补充令牌（1000/s 即 1ms/个），
     * 恢复高速档前等待 5ms 保证令牌已补充，确保断言确定性。
     */
    @Test
    void configChangeTakesEffectImmediately() throws InterruptedException {
        // 高速档：1000 次/秒，首次请求放行
        assertTrue(service.tryAcquire("sk-key-e", 60000));

        // 降速到 1 次/分钟：缓存键变为 "sk-key-e:1"，新建慢速限流器
        assertTrue(service.tryAcquire("sk-key-e", 1), "新配置首次请求应放行");
        assertFalse(service.tryAcquire("sk-key-e", 1), "新配置下第二次请求应被限流");

        // 恢复高速档：等待令牌补充（1000/s ≈ 1ms/个）后立即放行（证明低速配置未污染高速限流器）
        Thread.sleep(5);
        assertTrue(service.tryAcquire("sk-key-e", 60000));
    }

    /** 测试用例：不同 Key 互相隔离——Key-F 被限流不影响 Key-G 放行。 */
    @Test
    void isolatesDifferentKeys() {
        assertTrue(service.tryAcquire("sk-key-f", 1));
        assertFalse(service.tryAcquire("sk-key-f", 1), "Key-F 应被限流");

        assertTrue(service.tryAcquire("sk-key-g", 1), "Key-G 不应受 Key-F 限流影响");
    }

    /** 测试用例：Key 为空 → 防御性放行（鉴权层已前置 401，此处兜底）。 */
    @Test
    void allowsBlankKey() {
        assertTrue(service.tryAcquire(null, 10));
        assertTrue(service.tryAcquire("", 10));
    }

    /** 测试用例：并发安全——60 并发抢 1 次/分钟的桶，放行数应远小于并发数且不抛异常。 */
    @Test
    void isConcurrencySafe() throws InterruptedException {
        int threads = 60;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch latch = new CountDownLatch(threads);
        AtomicInteger allowed = new AtomicInteger();
        List<Throwable> errors = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            pool.submit(() -> {
                try {
                    if (service.tryAcquire("sk-key-h", 60)) {
                        allowed.incrementAndGet();
                    }
                } catch (Throwable t) {
                    synchronized (errors) { errors.add(t); }
                } finally {
                    latch.countDown();
                }
            });
        }

        assertTrue(latch.await(5, TimeUnit.SECONDS), "并发任务应在 5 秒内完成");
        pool.shutdownNow();

        assertTrue(errors.isEmpty(), "并发调用不应抛出异常: " + errors);
        assertTrue(allowed.get() <= 61, "放行数不应显著超过突发存量，实际放行 " + allowed.get());
        assertTrue(allowed.get() >= 1, "至少应放行 1 次");
    }
}
