package daoha.top.trigger.auth;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** 按直连地址限制登录尝试。固定窗口从首次尝试起计，拒绝不会延长窗口，成功立即释放。 */
@Component
public class LoginThrottle {
    private final Cache<String, AtomicInteger> attempts = CacheBuilder.newBuilder()
            .maximumSize(10_000)
            .expireAfterWrite(60, TimeUnit.SECONDS)
            .build();

    public boolean tryAcquire(String ip) {
        var initial = new AtomicInteger();
        var previous = attempts.asMap().putIfAbsent(ip, initial);
        return (previous == null ? initial : previous).incrementAndGet() <= 10;
    }

    public void reset(String ip) {
        attempts.invalidate(ip);
    }
}
