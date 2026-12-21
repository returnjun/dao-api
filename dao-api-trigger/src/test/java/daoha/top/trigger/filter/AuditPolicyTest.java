package daoha.top.trigger.filter;

import daoha.top.api.dto.TestModelResultDTO;
import daoha.top.api.response.Response;
import daoha.top.trigger.auth.LoginThrottle;
import daoha.top.types.enums.ResponseCode;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.ZonedDateTime;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class AuditPolicyTest {
    @Test
    void expiryUsesTheEndOfTheLocalDateOrTheExactTimestampAndRejectsInvalidDates() {
        var now = ZonedDateTime.parse("2026-12-16T23:59:59+08:00[Asia/Shanghai]");
        assertNull(ApiKeyAuthFilter.expiryDenial(null, now));
        assertNull(ApiKeyAuthFilter.expiryDenial("  ", now));
        assertNull(ApiKeyAuthFilter.expiryDenial("2026-12-16", now.plusNanos(999_999_999)));
        assertEquals("KEY_EXPIRED", ApiKeyAuthFilter.expiryDenial("2026-12-16", now.plusSeconds(1)));
        assertEquals("KEY_EXPIRED", ApiKeyAuthFilter.expiryDenial("2026-12-16 23:59:59", now));
        assertNull(ApiKeyAuthFilter.expiryDenial("2026-12-17T00:00:00", now));
        assertEquals("KEY_EXPIRED", ApiKeyAuthFilter.expiryDenial("2026-12-16T15:59:59Z", now));
        assertNull(ApiKeyAuthFilter.expiryDenial("2026-12-16T16:00:00Z", now));
        assertEquals("KEY_EXPIRY_INVALID", ApiKeyAuthFilter.expiryDenial("2027-02-29", now));
        assertEquals("KEY_EXPIRY_INVALID", ApiKeyAuthFilter.expiryDenial("2027-02-29 00:00:00", now));
        assertEquals("KEY_EXPIRY_INVALID", ApiKeyAuthFilter.expiryDenial("invalid", now));
        assertEquals("API_KEY_AUTH", AuditOperations.denialAction("KEY_EXPIRY_INVALID"));
    }

    @Test
    void httpSuccessDoesNotOverrideBusinessFailure() {
        assertEquals("BUSINESS_ERROR", AuditOutcomeAdvice.failure(Response.fail(ResponseCode.UNAUTHORIZED)));
        assertEquals("NOT_APPLIED", AuditOutcomeAdvice.failure(Response.success(false)));
        var failed = TestModelResultDTO.builder().success(false).message("upstream detail").build();
        assertEquals("MODEL_TEST_FAILED", AuditOutcomeAdvice.failure(Response.success(failed)));
        assertEquals("MODEL_TEST_FAILED", AuditOutcomeAdvice.failure(failed));
        assertNull(AuditOutcomeAdvice.failure(Response.success(true)));
    }

    @Test
    void externalIdentifiersAreFingerprintedAndReasonsAreAllowlisted() {
        String entity = UUID.randomUUID().toString();
        assertEquals(entity, AuditEventFilter.safeId(entity));
        String logId = entity.replace("-", "");
        assertEquals(logId, AuditEventFilter.safeId(logId));
        String unsafe = "untrusted/path?token=" + entity;
        assertTrue(AuditEventFilter.safeId(unsafe).matches("sha256:[0-9a-f]{24}"));
        assertNull(AuditOperations.denialAction(unsafe));
        assertEquals("API_KEY_AUTH", AuditOperations.denialAction("KEY_MISSING"));
        assertEquals("BUDGET", AuditOperations.denialAction("BUDGET_EXCEEDED"));
        assertEquals("AUTHORIZATION", AuditOperations.denialAction("MODEL_FORBIDDEN"));
        assertEquals("RATE_LIMIT", AuditOperations.denialAction("RATE_LIMIT"));
    }

    @Test
    void concurrentLoginAttemptsShareOneWindowAndSuccessClearsOnlyThatAddress() {
        LoginThrottle throttle = new LoginThrottle();
        assertEquals(10L, IntStream.range(0, 100).parallel()
                .filter(i -> throttle.tryAcquire("127.0.0.1")).count());
        assertTrue(throttle.tryAcquire("::1"));
        throttle.reset("::1");
        assertFalse(throttle.tryAcquire("127.0.0.1"));
        throttle.reset("127.0.0.1");
        assertTrue(throttle.tryAcquire("127.0.0.1"));
    }

    @Test
    void limitsUtf8ByBytesAndConsumesAtMostOneExtraByte() throws IOException {
        byte[] content = "{\"model\":\"中文🌍\"}".getBytes(StandardCharsets.UTF_8);
        var guard = new GatewayRequestGuard(content.length, 16);
        assertArrayEquals(content, guard.readBounded(new ByteArrayInputStream(content)));
        var larger = new ByteArrayInputStream(new byte[content.length + 100]);
        assertEquals(content.length + 1, guard.readBounded(larger).length);
        assertEquals(99, larger.available());
        assertThrows(IllegalArgumentException.class, () -> new GatewayRequestGuard(Integer.MAX_VALUE, 0));
    }

    @Test
    void concurrencyIsIsolatedAndSlotsAreReusable() {
        var guard = new GatewayRequestGuard(1024, 16);
        for (int round = 0; round < 10; round++) {
            assertEquals(16L, IntStream.range(0, 100).parallel()
                    .filter(i -> guard.tryAcquire("key:1")).count());
            assertFalse(guard.tryAcquire("key:1"));
            assertTrue(guard.tryAcquire("key:2"));
            assertTrue(guard.tryAcquire("console"));
            guard.release("console");
            guard.release("key:2");
            IntStream.range(0, 16).parallel().forEach(i -> guard.release("key:1"));
        }
    }
}
