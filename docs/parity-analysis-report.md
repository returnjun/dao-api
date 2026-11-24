# dao-api 与 WaLiAPI(Rust) 对齐差距分析报告

> 生成时间：2026-10-02（第二轮：遗留项全部完成） ｜ 对照基线：Rust v0.3.8（AGENTS.md / CHANGELOG / 源码）

## 一、两版定位

两版均为**多协议 LLM API 网关**：下游统一接受 OpenAI Chat/Responses、Anthropic Messages 协议，转发至 OpenAI/Claude/DeepSeek/Gemini/智谱/通义/Moonshot/豆包/Ollama 等上游，配套渠道调度、API Key 管理、安全审计、知识库 RAG、Wiki 知识引擎、MCP Server 与管理台。

- Rust 版：Tauri 2 桌面端 + headless 服务端双产物，SQLite，约 690 个测试。
- Java 版：Spring Boot 3.4.3 + Java 17，DDD 七模块（app/trigger/case/domain/infrastructure/api/types），MyBatis + MySQL（22 张表 + 3 张迁移新增表 = 25 张）。

## 二、结构设计对齐评估（最终状态）

| 设计点 | Rust 版 | Java 版（当前状态） |
|---|---|---|
| 调度架构 | route_plan → plan_executor → attempt 三段式 | ✅ RoutePlanVO + PlanExecutor，计划与执行分离 |
| 负载均衡 | 优先级分组 + 组内加权随机 | ✅ weightedExpand 无放回加权抽样 |
| 故障切换 | 逐 attempt 切换，流式首块前可切换 | ✅ 4xx 不重试、流式首块发出后不回退（有测试覆盖） |
| 渠道多 Key 池 | Channel 1—N Key（weight/enable/轮换） | ✅ channel_api_keys 表 + 加权轮换 + 独立启停 |
| 主动健康探测 | last_probe_* 定时探测 | ✅ 定时探测任务（可配置）+ 手动全量探测端点 |
| 语义缓存 | v0.3.1 语义缓存 | ✅ 规范化哈希精确缓存（TTL/容量/命中统计） |
| Prompt 模板 | 模板存储与应用 | ✅ CRUD + {{变量}} 渲染 |
| MCP 工具 | 29 个（KB 13 + Wiki 16） | ✅ 29 个（KB 13 + Wiki 16），工具数量对齐 |
| 凭证域 | 数据面 Key / ADMIN_TOKEN / MCP_TOKEN | ✅ 数据面 Key 真实校验 + MCP_TOKEN 独立域 |
| 导入导出 | 渠道 JSON 导入导出（掩码 Key 回填） | ✅ 掩码导出 + 导入时掩码识别（保留/跳过/告警） |
| 双产物 | feature 门控单代码库（桌面/headless） | ➖ 纯服务端，无对应需求 |
| OAuth 账号域 | Codex/Kimi/Antigravity OAuth | ➖ 未实现（见「五、未实现项说明」） |
| 测试 | 约 690 个 | 🟡 核心链路 32 个单元测试（第一版从 0 起步） |

## 三、第一轮已完成的完善

1. **API Key 真实鉴权**：存在性/启用状态/有效期/配额余量校验，401/403/429 区分返回。
2. **授权域生效**：allowedModels 拦截 403；allowedChannels 约束路由候选。
3. **配额累计闭环**：成功请求回写 quotaUsed，与鉴权闸门联动。
4. **动态 /v1/models**：聚合启用渠道 models + model_mapping 映射键。
5. **真实渠道连通性测试**：调用 adaptor.test() 并持久化结果；test 用渠道自身模型避免误判。
6. **RoutePlan + PlanExecutor 三段式调度**：优先级分组 + 组内权重随机展开 + 故障切换 + retry 标记。
7. **修复 model_mapping 失效 bug**（body.model 未重写）与 **createApiKey 误 setId bug**。
8. **流式日志补齐渠道归属**（channelId/channelName/upstreamModel/retry）。

## 四、第二轮完成的遗留项（本次全部完成）

### 1. 渠道多 Key 池（对齐 Rust ChannelApiKey）
- 新表 `channel_api_keys`；`ChannelApiKeyEntity` + `IChannelRepository` 扩展 + `IChannelApiKeyDao` + mapper + Repository 实现。
- `Dispatcher.planRoute` 为每个 attempt 从 Key 池**按权重随机**选一个启用 Key（停用 Key 不参与）；池为空回退渠道主 Key。
- `PlanExecutor` 通过浅拷贝应用 Key（不篡改共享 ChannelEntity，并发安全）；渠道删除时级联清理 Key 池。
- 管理端点：`GET/POST /api/v1/channels/{id}/keys`、`PUT /api/v1/channels/keys`、`DELETE /api/v1/channels/keys/{keyId}`。

### 2. 主动健康探测
- `ChannelProbeScheduler`：默认开启、每 5 分钟探测所有启用渠道并回写 last_test_at/last_test_ok；`waliapi.probe.enabled=false` 可关闭，`interval-ms` 可调。
- 手动全量探测端点：`POST /api/v1/channels/probe/all`。

### 3. 渠道导入导出
- `GET /api/v1/channels/export`：全量渠道（含 Key 池）JSON 导出，Key 掩码（前缀 + **** + 末 4 位）。
- `POST /api/v1/channels/import`：按 id 优先、name 次之 upsert；**掩码 Key 自动识别**——已存在渠道保留原 Key，新渠道置空并输出告警；Key 池掩码条目跳过。

### 4. 语义缓存（对齐 Rust v0.3.1 semantic_cache）
- 新表 `semantic_cache`；`SemanticCacheService`（domain）以 **SHA-256(model + 规范化请求体)** 为键做精确命中，命中返回缓存响应并累计 hit_count，响应头 `X-WaliAPI-Cache: hit`；流式不缓存。
- 配置：`waliapi.semantic-cache.enabled / ttl-minutes(默认1440) / max-entries(默认10000)`；超容量时清理过期条目。
- 管理端点：`GET/DELETE /api/v1/semantic-cache`、`GET /api/v1/semantic-cache/stats`。
- 与网关集成：ProxyServiceCase 在安全扫描后、转发前查缓存；成功后回填。

### 5. Prompt 模板
- 新表 `prompt_templates`；CRUD + `{{变量}}` 提取与渲染（缺参时保留占位符）。
- 端点：`/api/v1/prompt-templates`（list/get/create/update/delete）+ `POST /{name}/render`。

### 6. MCP Token 鉴权 + 工具补齐至 29 个
- 独立凭证域：配置 `waliapi.mcp.token` 后，/api/mcp 全部端点要求 `Authorization: Bearer <token>` 或 `X-MCP-Token`；未配置时保持开放（本地开发兼容）。
- 工具从 3 个扩展到 **29 个**（KB 13：列表/详情/搜索/问答/深研/文档/统计/标签/来源/索引状态/任务/会话；Wiki 16：项目/页面/搜索/问答/图谱/子图/图谱统计/洞察/重建/标签/统计/来源/队列/任务）。

### 7. 核心链路单元测试（32 个，全部通过）
- `DispatcherTest`（7）：优先级排序、模型映射、白名单过滤、禁用渠道跳过、空计划、Key 池加权采样分布（200 次统计校验）、池空回退。
- `PlanExecutorTest`（10）：首 attempt 成功、5xx 故障切换 + retry 标记、4xx 不重试、body.model 重写（含映射）、Key 池 Key 应用且共享实体不被篡改、全部失败返回最后错误、流式首块前切换 / 首块后不切换 / 全部失败上抛最后错误、渠道选定回调。
- `ApiKeyAuthFilterTest`（10）：有效放行、缺失 401、未知 401、停用 403、过期 403、未过期放行、配额超限 429、白名单路径跳过、/v1/models 公开、x-api-key 头兼容。
- `PromptTemplateServiceTest`（5）：变量提取、渲染、缺参保留、重名拒绝、模板不存在。

数据库迁移脚本：`docs/dev-ops/mysql/sql/migration_20261002_parity.sql`（channel_api_keys / semantic_cache / prompt_templates，可重复执行）。

## 五、未实现项说明

**OAuth 账号域（Codex/Kimi/Antigravity 登录、Token 刷新、额度查询）**：该能力依赖三个外部服务的交互式 OAuth 设备码/授权码流程，无法在无真实凭据的环境下验证；盲目实现会产出不可验证的假代码。建议作为独立迭代，先明确产品是否需要 Java 版承载桌面端账号托管职责。

**语义缓存的向量相似度命中**：当前为规范化哈希精确命中；Rust 版支持 embedding 相似度近似命中。如需要，可基于 Java 版已有的 EmbedderPort 扩展，属于增量工作。

## 六、构建提示

本机 `mvn`（Homebrew）默认走 JDK 24，与 Lombok 1.18.36 不兼容（报 `TypeTag` 错），编译/测试需：

```bash
JAVA_HOME=$HOME/Library/Java/JavaVirtualMachines/ms-17.0.15/Contents/Home mvn test
```

测试运行结果：`Tests run: 32, Failures: 0, Errors: 0`。

## 七、文件变更清单

**第一轮**（11 个文件）：
- 新增：`RoutePlanVO`、`PlanExecutor`
- 修改：`IDispatcher`、`Dispatcher`、`ProxyService`、`IGatewayService`、`ApiKeyAuthFilter`、`GatewayController`、`ProxyServiceCase`、`ChannelServiceCase`、`BaseHttpAdaptor`

**第二轮**：
- 新增 domain：`ChannelApiKeyEntity`、`SemanticCacheEntity`、`SemanticCacheSettings`、`ISemanticCacheRepository`、`SemanticCacheService`、`PromptTemplateEntity`、`IPromptTemplateRepository`、`PromptTemplateService`
- 新增 infrastructure：`ChannelApiKeyPO`、`IChannelApiKeyDao`、`SemanticCachePO`、`ISemanticCacheDao`、`PromptTemplatePO`、`IPromptTemplateDao`、`SemanticCacheRepository`、`PromptTemplateRepository`
- 新增 mapper XML：`channel_api_key_mapper.xml`、`semantic_cache_mapper.xml`、`prompt_template_mapper.xml`
- 新增 api：`ChannelApiKeyDTO`、`ChannelImportResultDTO`、`PromptTemplateDTO`、`ISemanticCacheService`、`IPromptTemplateService`
- 新增 case：`SemanticCacheServiceCase`、`PromptTemplateServiceCase`
- 新增 trigger：`SemanticCacheController`、`PromptTemplateController`
- 新增 app：`CacheConfig`、`ChannelProbeScheduler`
- 修改：`IChannelRepository`、`ChannelRepository`、`DispatchResultVO`、`Dispatcher`、`PlanExecutor`、`IChannelService`、`ChannelServiceCase`、`ChannelController`、`ProxyServiceCase`、`McpController`、`McpServiceCase`、`Application`、`dao-api-domain/pom.xml`、`dao-api-trigger/pom.xml`
- SQL：`docs/dev-ops/mysql/sql/migration_20261002_parity.sql`
- 测试：`DispatcherTest`、`PlanExecutorTest`、`PromptTemplateServiceTest`、`ApiKeyAuthFilterTest`
