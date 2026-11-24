package daoha.top.trigger.http.mcp;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import daoha.top.cases.mcp.McpServiceCase;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * MCP Server 端点。
 * <p>
 * 独立凭证域：配置 waliapi.mcp.token 后，所有 /api/mcp 请求需携带
 * Authorization: Bearer &lt;token&gt; 或 X-MCP-Token: &lt;token&gt;；
 * 未配置时保持开放（本地开发兼容）。
 *
 * @author daohaha
 */
@Slf4j
@RestController
@RequestMapping("/api/mcp")
public class McpController {

    private final McpServiceCase mcpServiceCase;
    private final ScheduledExecutorService sseScheduler = Executors.newScheduledThreadPool(2);

    @Value("${waliapi.mcp.token:}")
    private String mcpToken;

    public McpController(McpServiceCase mcpServiceCase) {
        this.mcpServiceCase = mcpServiceCase;
    }

    /**
     * SSE 端点 - 建立 MCP 连接。
     * <p>
     * Token 校验失败时返回 401 且不建立连接；连接建立后先推送 connected
     * 事件确认握手，再由调度线程每 30s 推送 ping 心跳维持链路。
     * 心跳任务持有 ScheduledFuture，在连接关闭/超时/出错三个回调中统一取消，
     * 防止断连后任务残留导致调度线程池被慢性耗尽。
     * emitter 超时设为 0 表示不超时，长连接生命周期由客户端控制。
     */
    @GetMapping(value = "/sse", produces = "text/event-stream")
    public SseEmitter sse(HttpServletRequest request, HttpServletResponse response) {
        if (!verifyToken(request)) {
            writeUnauthorized(response);
            return null;
        }
        SseEmitter emitter = new SseEmitter(0L); // 无超时

        // 发送初始连接事件
        try {
            emitter.send(SseEmitter.event()
                    .name("connected")
                    .data("{\"status\":\"connected\",\"server\":\"WaLiAPI-MCP\",\"version\":\"1.0\"}"));
        } catch (Exception e) {
            log.error("SSE 连接发送失败", e);
        }

        // 心跳保持连接（future 经 AtomicReference 回填，断连时取消，避免任务泄漏）
        java.util.concurrent.atomic.AtomicReference<ScheduledFuture<?>> heartbeatRef =
                new java.util.concurrent.atomic.AtomicReference<>();
        ScheduledFuture<?> heartbeat = sseScheduler.scheduleAtFixedRate(() -> {
            try {
                emitter.send(SseEmitter.event()
                        .name("ping")
                        .data("{\"type\":\"ping\"}"));
            } catch (Exception e) {
                // 发送失败说明客户端已断开，主动取消心跳并完成 emitter
                log.debug("SSE 心跳失败，客户端可能已断开，取消心跳任务");
                ScheduledFuture<?> self = heartbeatRef.get();
                if (self != null) self.cancel(false);
                emitter.complete();
            }
        }, 30, 30, TimeUnit.SECONDS);
        heartbeatRef.set(heartbeat);

        Runnable cancelHeartbeat = () -> {
            heartbeat.cancel(false);
            log.info("SSE 连接结束，心跳任务已取消");
        };
        emitter.onCompletion(cancelHeartbeat);
        emitter.onTimeout(cancelHeartbeat);
        emitter.onError(e -> {
            log.debug("SSE 连接错误: {}", e.getMessage());
            cancelHeartbeat.run();
        });

        return emitter;
    }

    /**
     * 列出可用工具。
     * <p>
     * 返回 MCP 协议 tools/list 结构：29 个工具（知识库 13 + Wiki 16），
     * 每个含 name/description/inputSchema（JSON Schema），供客户端做工具发现。
     */
    @PostMapping("/tools/list")
    public Map<String, Object> listTools(HttpServletRequest request, HttpServletResponse response) {
        if (!verifyToken(request)) {
            return unauthorizedResult(response);
        }
        return mcpServiceCase.listTools();
    }

    /**
     * 调用工具。
     * <p>
     * 请求体为 {name, arguments}；未知名或执行异常不抛 HTTP 错误，
     * 而是返回 MCP 约定的 isError=true 结果体（LLM 可读），保持协议层自洽。
     */
    @PostMapping("/tools/call")
    public Map<String, Object> callTool(@RequestBody Map<String, Object> request,
                                        HttpServletRequest httpRequest,
                                        HttpServletResponse httpResponse) {
        if (!verifyToken(httpRequest)) {
            return unauthorizedResult(httpResponse);
        }
        String toolName = (String) request.get("name");
        @SuppressWarnings("unchecked")
        Map<String, Object> arguments = (Map<String, Object>) request.get("arguments");
        if (arguments == null) {
            arguments = Map.of();
        }
        return mcpServiceCase.callTool(toolName, arguments);
    }

    /**
     * MCP Server 信息（免 Token，供客户端探测能力）。
     * authRequired 字段如实反映当前 Token 配置状态，客户端据此决定是否附带凭证。
     */
    @GetMapping("/info")
    public Map<String, Object> info() {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("name", "WaLiAPI MCP Server");
        info.put("version", "1.0.0");
        info.put("transport", "sse");
        info.put("toolCount", 29);
        info.put("authRequired", mcpToken != null && !mcpToken.isEmpty());
        info.put("categories", List.of("knowledge_base", "wiki"));
        return info;
    }

    // ==================== Token 校验 ====================

    /**
     * MCP 独立 Token 校验：Authorization: Bearer &lt;token&gt; 或 X-MCP-Token 均可。
     * 未配置 waliapi.mcp.token 时视为开放模式（本地开发兼容）；
     * MCP 与数据面 sk-waliapi Key 属两个独立凭证域，互不复用。
     */
    private boolean verifyToken(HttpServletRequest request) {
        if (mcpToken == null || mcpToken.isEmpty()) {
            return true; // 未配置 Token 时开放（本地开发兼容）
        }
        String auth = request.getHeader("Authorization");
        if (auth != null && auth.startsWith("Bearer ") && mcpToken.equals(auth.substring(7).trim())) {
            return true;
        }
        String headerToken = request.getHeader("X-MCP-Token");
        return headerToken != null && mcpToken.equals(headerToken.trim());
    }

    /** SSE 握手阶段的 401 出口：直接写错误 JSON，连接尚未建立所以无需 MCP 结果体。 */
    private void writeUnauthorized(HttpServletResponse response) {
        try {
            response.setStatus(401);
            response.setContentType("application/json");
            response.getWriter().write("{\"error\":\"Unauthorized: invalid or missing MCP token\"}");
        } catch (Exception ignored) {}
    }

    /** tools/* 端点的 401 出口：返回 MCP isError 结果体（HTTP 状态仍为 401），保持协议响应结构一致。 */
    private Map<String, Object> unauthorizedResult(HttpServletResponse response) {
        response.setStatus(401);
        return Map.of(
                "content", List.of(Map.of("type", "text", "text", "Unauthorized: invalid or missing MCP token")),
                "isError", true
        );
    }
}
