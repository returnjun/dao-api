package daoha.top.trigger.filter;

import daoha.top.domain.channel.model.entity.ApiKeyEntity;
import daoha.top.trigger.auth.ConsoleSession;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** 鉴权后、MVC 反序列化之前限制请求资源。同步网关和 SSE 占用名额直到过滤器链返回。 */
@Component
@Order(2)
public class GatewayRequestGuard extends OncePerRequestFilter {
    private static final String TESTS = "/api/v1/model-tests";
    private static final String CONSOLE = "console";
    private final int maxBytes;
    private final int maxConcurrency;
    private final Map<String, Integer> active = new HashMap<>();

    public GatewayRequestGuard(
            @Value("${daoapi.gateway.max-request-bytes:${DAOAPI_MAX_REQUEST_BYTES:8388608}}") int maxBytes,
            @Value("${daoapi.gateway.max-concurrency-per-key:${DAOAPI_MAX_CONCURRENCY_PER_KEY:16}}") int maxConcurrency) {
        if (maxBytes < 1 || maxBytes == Integer.MAX_VALUE || maxConcurrency < 1) {
            throw new IllegalArgumentException("请求体上限须为 1 至 2147483646 字节，并发上限须为正数");
        }
        this.maxBytes = maxBytes;
        this.maxConcurrency = maxConcurrency;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !"POST".equals(request.getMethod());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String owner = owner(request);
        if (owner == null) {
            chain.doFilter(request, response);
            return;
        }
        long length = request.getContentLengthLong();
        if (length > maxBytes) {
            deny(request, response, owner, 413);
            return;
        }
        if (!tryAcquire(owner)) {
            deny(request, response, owner, 429);
            return;
        }
        try {
            // 容器保证定长流的长度。对未知长度的流，先校验完整边界，再原样交给消息转换器。
            if (length < 0) {
                byte[] bytes = readBounded(request.getInputStream());
                if (bytes.length > maxBytes) {
                    deny(request, response, owner, 413);
                    return;
                }
                request = new BufferedRequest(request, bytes);
            }
            chain.doFilter(request, response);
        } finally {
            release(owner);
        }
    }

    private static String owner(HttpServletRequest request) {
        String path = UrlPathHelper.defaultInstance.getPathWithinApplication(request);
        if (path.startsWith("/v1/") && request.getAttribute("apiKeyEntity") instanceof ApiKeyEntity key) {
            return "key:" + key.getId();
        }
        if ((TESTS.equals(path) || path.startsWith(TESTS + "/") || "/api/v1/channels/discover-models".equals(path))
                && ConsoleSession.role(request) == ConsoleSession.ADMIN) {
            return CONSOLE;
        }
        return null;
    }

    byte[] readBounded(InputStream input) throws IOException {
        return input.readNBytes(maxBytes + 1);
    }

    // 仅在计数期间持锁，读请求、转发和写响应均在锁外。最后一个名额归还时移除映射。
    synchronized boolean tryAcquire(String owner) {
        int used = active.getOrDefault(owner, 0);
        if (used >= maxConcurrency) return false;
        active.put(owner, used + 1);
        return true;
    }

    synchronized void release(String owner) {
        active.computeIfPresent(owner, (id, count) -> count == 1 ? null : count - 1);
    }

    private static void deny(HttpServletRequest request, HttpServletResponse response, String owner, int status)
            throws IOException {
        boolean tooLarge = status == 413;
        request.setAttribute("daoapi.denial", tooLarge ? "INPUT_LIMIT" : "CONCURRENCY_LIMIT");
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        response.setHeader("Cache-Control", "no-store");
        if ("/v1/messages".equals(request.getServletPath())) {
            response.getWriter().write(daoha.top.domain.protocol.service.protocol.MessagesError.encode(status,
                    tooLarge ? "Request body too large" : "Concurrent request limit reached",
                    (String) request.getAttribute("daoapi.traceId")));
        } else if (CONSOLE.equals(owner)) {
            response.getWriter().write(tooLarge
                    ? "{\"code\":\"0002\",\"info\":\"请求体超过大小上限\",\"data\":null}"
                    : "{\"code\":\"0007\",\"info\":\"并发测试已达上限，请稍后重试\",\"data\":null}");
        } else {
            response.getWriter().write(tooLarge
                    ? "{\"error\":{\"type\":\"invalid_request_error\",\"message\":\"Request body too large\"}}"
                    : "{\"error\":{\"type\":\"rate_limit_error\",\"message\":\"Concurrent request limit reached\"}}");
        }
    }

    /** 网关使用同步 Servlet I/O，保留原始编码和字节，避免把流转成字符串再编码。 */
    private static final class BufferedRequest extends HttpServletRequestWrapper {
        private final byte[] bytes;
        private final ServletInputStream stream;

        BufferedRequest(HttpServletRequest request, byte[] bytes) {
            super(request);
            this.bytes = bytes;
            ByteArrayInputStream input = new ByteArrayInputStream(bytes);
            stream = new ServletInputStream() {
                @Override public int read() { return input.read(); }
                @Override public int read(byte[] b, int off, int len) { return input.read(b, off, len); }
                @Override public int available() { return input.available(); }
                @Override public boolean isFinished() { return input.available() == 0; }
                @Override public boolean isReady() { return true; }
                @Override public void setReadListener(ReadListener listener) {
                    throw new IllegalStateException("网关入口仅支持同步读取");
                }
            };
        }

        @Override public int getContentLength() { return bytes.length; }
        @Override public long getContentLengthLong() { return bytes.length; }
        @Override public ServletInputStream getInputStream() { return stream; }
        @Override public BufferedReader getReader() throws IOException {
            String charset = getCharacterEncoding();
            return new BufferedReader(new InputStreamReader(stream,
                    charset == null ? StandardCharsets.UTF_8.name() : charset));
        }
    }
}
