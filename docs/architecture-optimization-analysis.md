# 参考 ai-mcp-gateway 的架构与设计优化分析

> 对比对象：`/Users/fuzhengwei/coding/gitcode/KnowledgePlanet/ai-mcp-gateway/ai-mcp-gateway`（xfg-frame-archetype v2.2，小傅哥 MCP 网关项目）
> 被分析对象：`dao-api`（同为 COLA 风格 DDD 脚手架，模块结构一致：api / app / case / domain / infrastructure / trigger / types）
> 日期：2026-10-02

两个项目是同一套脚手架体系，模块划分完全对齐，因此 ai-mcp-gateway 的设计模式可以**低成本平移**。以下按"可直接采纳 → 建议演进 → 仅作参考"三档给出结论。

---

## 一、可直接采纳的优化（收益明确、改动局部）

### 1. MCP 消息分发改用策略注册表（IRequestHandler）

**ai-mcp-gateway 做法**：domain 层定义 `IRequestHandler` 接口，`InitializeHandler` / `ToolsListHandler` / `ToolsCallHandler` / `ResourcesListHandler` 各自独立成类，按 JSON-RPC `method` 分发。每个 handler 单一职责、可独立单测。

**dao-api 现状**：`McpServiceCase`（521 行）单类承载 29 个工具的分发、会话管理、心跳管理，职责过重。

**建议**：在 `domain/mcp/service/handler/` 下按工具域拆分 handler（KB 13 个 + Wiki 16 个可按域聚合为 2~4 个 handler 类），case 层只保留"分发 + 会话生命周期"。这与已存在的 `RoutePlan → PlanExecutor` 拆分思路同构，改动可控。

### 2. 独立限流域（当前完全缺失）

**ai-mcp-gateway 做法**：`domain/auth/service/ratelimit/AuthRateLimitService`，Guava `Cache<gatewayId_apiKey, RateLimiter>` + `RateLimiter.tryAcquire()`，速率来自 auth 配置（次/小时换算为次/秒），缓存 1 小时过期回收。

**dao-api 现状**：全工程无 `RateLimiter` 实现；`ApiKeyAuthFilter` 的 429 仅来自配额累计超限，没有实时速率限制。单个 Key 瞬时打满会直接穿透到上游渠道。

**建议**：新增 `domain/auth` 限流服务 + `ApiKeyEntity` 增加 rateLimit 字段（表已无此列需迁移），Filter 校验链中在配额检查前插入速率检查。改动小、防御价值高，**优先级最高**。

### 3. Port/Adapter 防腐层，消除 case 层 servlet 依赖

**ai-mcp-gateway 做法**：domain 定义 `ISessionPort`，infrastructure 实现 `SessionPort`（247 行），注释明确"六边形架构中唯一的 Redis 通信入口"。Redis、外部 HTTP 工具调用全部挡在 domain 之外。

**dao-api 现状**：此前 DDD 审查确认的不规范之一——`ProxyServiceCase` / `IProxyService` 依赖 `jakarta.servlet`（流式输出需要 `HttpServletResponse` / emitter）。

**建议**：在 domain 定义流式输出端口（如 `IStreamPort`：onData / onComplete / onError / onTimeout 语义），infrastructure 用 SseEmitter/HttpServletResponse 实现该端口。这样 case 层回到纯业务编排，也是四个 DDD 不规范中最值得修的一个。`Filter 塞 request attribute 隐式传参`可顺带改为 ThreadLocal 上下文或显式参数对象。

### 4. OkHttpClient 配置 Bean 化

**ai-mcp-gateway 做法**：`app/config/HTTPClientConfig.java` 集中声明 HTTP 客户端（含超时、连接池），`ThreadPoolConfig` / `GuavaConfig` / `RedisClientConfig` 同理，全部配置属性类化。

**dao-api 现状**：`BaseHttpAdaptor` 内部 `protected static final OkHttpClient client = new OkHttpClient.Builder()...` 硬编码，超时参数不可按环境调整，且 MCP 工具调用与 LLM 转发可能各自持有客户端。

**建议**：把 OkHttp 客户端移到 `dao-api-app/config/OkHttpConfig`，以 `@ConfigurationProperties` 暴露 connect/read/write 超时与连接池参数，adaptor 注入使用。改动半天以内。

---

## 二、建议演进（收益大，但涉及结构调整）

### 5. 响应式 Flux<ServerSentEvent> 替代 Servlet SseEmitter + 手工线程

**ai-mcp-gateway 做法**：MCP 两个 Controller 直接返回 `Flux<ServerSentEvent<String>>` / `Mono<ResponseEntity<Void>>`，SSE 生命周期由 Reactor 托管，无心跳线程池、无 onCompletion/onTimeout/onError 三重手工取消。

**dao-api 现状**：`McpController` 用 SseEmitter + ScheduledExecutor 心跳 + AtomicReference 持有 future 手工取消——这正是我们刚修过心跳泄漏的地方。同类问题属于"结构性存在，修一次还会再犯"。

**建议**：作为中期重构。注意本工程网关数据面（`/v1/chat/completions` 流式转发）目前依赖 servlet 阻塞式写出（我们为此专门把 okhttp 从 enqueue 改为 execute），整体迁 WebFlux 影响面大；可只对 **MCP SSE 端点**单独做响应式化，或至少把心跳/取消逻辑沉淀为一个 `HeartbeatEmitter` 封装类统一管理，避免每个端点重复手写。

### 6. MCP Streamable HTTP 传输（能力补齐）

**ai-mcp-gateway 做法**：SSE 与 Streamable HTTP 双传输并存（`McpSSEGatewayController` / `McpStreamableGatewayController`），case 层 `sse/` 与 `streamable/` 两套对称的工厂+节点实现，可对比差异复用。

**dao-api 现状**：仅 SSE 单传输。Rust 版 WaLiAPI 的 MCP 支持情况需核对，若 Rust 侧也无 streamable 则暂缓；若对齐目标含 streamable，可参考其 session/message 节点树结构。

### 7. 多实例分布式会话（架构前瞻）

**ai-mcp-gateway 做法**：
- Redis Map 持久化会话元数据（重启全量恢复）
- Redis Topic 广播 CREATE/REMOVE 增量事件 + `SessionRedisListener` 订阅
- `removeSessionSyncInfoSilently` 区分"本节点清理"与"广播删除"，避免多节点误删活跃会话——细节设计很讲究
- Redisson 分布式锁（`IDistributedService`）

**dao-api 现状**：单机内存（会话、语义缓存、Key 轮换状态）。当前单实例部署无问题，但若网关要水平扩容，语义缓存与 Key 池状态同样需要 Redis 化。

**建议**：暂不实施，但新建表/缓存时预留"可替换为 Redis 实现"的仓储接口边界（现有 IChannelRepository 等接口已天然满足，保持即可）。

---

## 三、仅作参考（有可取处，也有反面教材）

### 8. 责任树模式（xfg-wrench StrategyHandler）建 MCP 会话

`RootNode → VerifyNode(鉴权) → SessionNode(建会话) → EndNode(注册+推送)`，每节点 `doApply` + `get(router)` 路由。**优点**：流程步骤清晰可插拔。**权衡**：WaLiAPI 的网关请求链路（鉴权→配额→缓存→调度→转发）是线性管道，用普通 Filter/Service 编排即可，不必为 4 步流程引入树框架；MCP 会话建立若后续步骤增多（如加限流节点、租户节点）再引入不迟。

### 9. 协议解析策略模式（IProtocolAnalysisStrategy）

OpenAPI → MCP 工具映射的 `ParametersAnalysisStrategy` / `RequestBodyAnalysisStrategy`，公共递归解析抽到抽象类。若 WaLiAPI 后续做"导入 OpenAPI 自动生成 MCP 工具"功能，此设计可直接抄。

### 10. 该项目的反面教材（不要照搬）

- `VerifyNode` 等 case 层节点混用 `javax.annotation.Resource`（Spring Boot 3 应为 `jakarta.annotation`），存在新旧依赖混杂；
- `AuthRateLimitService.rateLimit()` 返回 `!tryAcquire()`，方法名与语义相反（true=被限流），易误用——我们实现时应命名为 `tryAcquire(): boolean` 之类的正向语义；
- domain 层同样存在 fastjson 直接使用（与 WaLiAPI 同病），说明这不是本项目独有问题，属脚手架通病；
- `SessionPort.toolCall` 中 `assert` 做生产校验（默认关闭，无效防护）。

---

## 四、优先级汇总

| # | 优化项 | 档位 | 工作量 | 优先级 |
|---|--------|------|--------|--------|
| 1 | MCP 工具 handler 策略化拆分 | 直接采纳 | 1~2 天 | P1 |
| 2 | Guava RateLimiter 实时限流 | 直接采纳 | 半天 | **P0** |
| 3 | IStreamPort 消除 case 层 servlet 依赖 | 直接采纳 | 1 天 | P1 |
| 4 | OkHttp 配置 Bean 化 | 直接采纳 | 半天 | P2 |
| 5 | MCP SSE 端点响应式化 / 心跳封装 | 演进 | 2~3 天 | P2 |
| 6 | Streamable HTTP 传输 | 演进 | 3~5 天 | P3（先核对 Rust 版是否具备） |
| 7 | Redis 多实例会话同步 | 参考 | 1 周+ | P3（预留边界即可） |
| 8 | 责任树 / 协议解析策略 | 参考 | - | 按需 |
