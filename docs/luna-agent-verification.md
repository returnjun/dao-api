# gpt-6-luna 的工具调用、流式输出与渠道追踪

2026-12-17 在本机隔离的 DaoApi 实例上，通过 OpenAI 官方渠道完成了两轮 Chat Completions 和两轮 Responses 请求。每种协议都由模型先发起函数调用，客户端实际执行函数，将结果交回模型，再核对模型的流式答案。以下截图的端口和标识都属于临时验收实例。

## 为什么普通测试成功，工作台却收到 429

原库中 13:53:26 至 13:55:43 的 8 条失败记录都走流式 Chat。安全审计均为 `Allow / Clean`，用量为零。网关运行日志显示，首选的官方渠道在首个数据块之前抛出 `UpstreamHttpException`，随后备用渠道返回 429。13:54:39 的管理台测试是简单的非流式请求，返回 200、15 Token。

旧版流式路由在首帧前遇到异常就换渠道，主日志只保留了最终状态。首选渠道当时的精确状态和参数已无法从这 8 条记录还原，备用渠道的 429 也不能直接确定为周额度耗尽。

工作台那条文档流程使用流式结构化生成，没有发起工具调用。以下为使用独立输入、参考工作台参数直连同一官方模型的实际结果，未重发业务文档。

| 控制变量 | 官方接口返回 |
| --- | --- |
| 合法严格 Schema，`max_tokens=16000`、`temperature=0` | 400 · `unsupported_parameter` · `max_tokens` |
| 只换成 `max_completion_tokens=16000` | 400 · `unsupported_value` · `temperature` |
| 保留零温度，再加 `reasoning_effort=none` | 200 · 9 个数据帧，收到 `[DONE]` |
| 参数已兼容，严格 Schema 中有属性未列入 `required` | 400 · `invalid_request_error` · `response_format` |
| 另一组 Chat 测试，强制调用函数，未指定推理档位 | 400 · `invalid_request_error` · `reasoning_effort` |
| 为函数请求加上 `reasoning_effort=none` | 200 · 收到工具调用和 `[DONE]` |

[OpenAI 的 Luna 模型说明](https://developers.openai.com/api/docs/models/gpt-6-luna)限定了 Chat 的函数调用推理档位。需要保留推理能力时，优先评估 Responses。使用 [Structured Outputs 严格模式](https://developers.openai.com/api/docs/guides/structured-outputs#all-fields-must-be-required) 时，每个对象的属性都要列入 `required`。业务上可选的字段可在契约允许时使用可空类型。

## 网关怎样处理

* 每个候选渠道获取独立的请求副本。官方 HTTPS `api.openai.com/v1` 渠道、映射后上游模型为 `gpt-6-luna`、请求是 Chat 时，若仅有旧上限字段，等值转换为 `max_completion_tokens`。在存在工具、工具调用历史或非默认温度且调用方没指定推理档位时，补 `reasoning_effort=none`。保留显式的推理配置、温度、工具参数和 Schema。原生 Responses 请求沿用其自身字段。
* 同步和流式请求共用路由、预算预扣和尝试记录。网络异常、上游 408 / 429 / 5xx 可以在输出前切换授权渠道。上游 400 直接返回错误参数。开始输出后禁止跨渠道重放。识别流内错误及缺失的协议结束标记，避免把半段工具参数当作完整结果。客户端仍须校验工具、参数和结束原因，处理 `response.incomplete`。
* 调用方保存响应头 `X-Trace-Id`。若上游在首帧前拒绝，错误 JSON 还包含 `trace_id` 和经过筛选的 `error.code`、`error.param`。上游原始错误、渠道密钥、提示词和工具实参均不进入渠道尝试表。流已经发出后，HTTP 状态无法更改，客户端需要处理流内错误。
* 管理员可在「请求日志」输入完整 Trace ID，展开「渠道尝试」。管理接口 `GET /api/v1/logs/{id}?includeContent=false` 返回 `attempts`，按 `sequence` 排序。`retryable` 表示可否尝试下一渠道，`switched` 表示是否实际发生了下一次尝试。日志正文有独立的读取入口。

## 实际客户端和数据库结果

通过现有工作台容器的 `GatewayClient.complete_json` 请求本机验收网关，开启流式输出并使用 `max_tokens=16000`。严格 Schema 留一个未列入 `required` 的字段。第一次收到 `400 response_format`，工作台执行已有的 `omit_response_format` 兼容处理，第二次得到 200、154 Token、可解析的预期 JSON。普通 `json_object` 请求一次成功，消耗 43 Token。网关不擅自放宽 Schema。这里验证了客户端请求与重试，没有启动完整业务文档导入。

![工作台收到能识别的 response_format 参数错误](images/luna-invalid.png)

工具测试生成随机字符串，只允许函数 `fingerprint` 处理完全匹配的参数。客户端执行 SHA-256 并取前 16 个十六进制字符，按原始调用 ID 回传。两种协议均从实际增量拼接出正确的最终值，且终止事件和上游用量都已校验。

先使用单一官方渠道验证两种协议，再将未监听的本机端口设为高优先级候选，验证连接失败后能否继续。下表摘录最终版本第二轮的真实记录。每行首个渠道都出现实际连接失败，网关记作 502，随后官方返回 200。两种协议各做一次本地工具执行。

| 协议与阶段 | Trace ID 前缀 | HTTP | SSE 数据帧 | 相关增量帧 | Token |
| --- | --- | ---: | ---: | ---: | ---: |
| Chat 发起工具调用 | `f6a72c04` | 200 | 16 | 14 条工具增量 | 195 |
| Chat 回传结果 | `b50430d0` | 200 | 13 | 10 条文本增量 | 229 |
| Responses 发起工具调用 | `221f65ec` | 200 | 18 | 12 条参数增量 | 190 |
| Responses 回传结果 | `55843cbb` | 200 | 19 | 11 条文本增量 | 227 |

![Chat 首个渠道连接失败，切换后官方渠道收到兼容参数](images/luna-switch.png)

![Responses 以原生协议完成调用，未被套用 Chat 参数转换](images/luna-responses.png)

| 负向检查 | 接口、数据库或页面结果 |
| --- | --- |
| 显式指定 `reasoning_effort=high` 并发起 Chat 工具调用 | 同步和流式均为 400，`error.param=reasoning_effort`。保留显式选项，每次仅 1 条尝试，均未切换。 |
| 断连后第二次预算预扣失败 | 两种模式均返回 `429 budget_exceeded`。只保存第一次 502，`is_retry=0`、`switched=0`。这是项目预算拒绝。未人为耗尽供应商额度。 |
| 日志权限和正文 | 管理员查看详情成功。未登录返回 401，游客返回 403。浏览器按完整 ID 搜索并展开三条日志，均仅取元数据，正文请求数为 0，无页面脚本错误。 |
| 记录完整性 | 两轮隔离验收合计 24 条 `request_logs`、32 条 `request_log_attempts`，非空请求和响应正文均为 0。上游直连排查不计入网关日志。 |
| 回归 | 90 项定向 Maven 测试通过，涵盖路由、协议适配、SSE、用量、审计、映射和访问控制。真实网关与工作台另行验收。 |

## 复测

使用 Node.js 20 或更新版本，通过运行环境注入 `DAOAPI_API_KEY`，使用仅授权目标模型的项目密钥。默认访问本机 8899，另可通过 `DAOAPI_BASE_URL` 选择可信的 HTTPS 地址或回环地址，路径以 `/v1` 结尾。脚本真实调用模型并产生费用。默认验证两种协议，共 4 次请求。可在命令末尾追加 `chat` 或 `responses` 只验证其一。

```powershell
$env:DAOAPI_BASE_URL = 'http://127.0.0.1:8899/v1'
node scripts/verify-luna-agent.cjs
```

已有库执行[增量迁移](dev-ops/mysql/migrations/migration_20261217_request_log_attempts.sql)，应用账号需新表的 SELECT 和 INSERT 权限。重新启动当前版本后再复测。按本次输出中的完整 Trace ID 核查，早期没有记录的错误无法补录。

```sql
SELECT r.trace_id, r.status_code AS final_status, r.total_tokens, a.attempt_no,
       a.channel_name, a.protocol, a.status_code AS attempt_status, a.error_code,
       a.error_param, a.switched, a.output_started, a.adjustments
FROM request_logs r
LEFT JOIN request_log_attempts a ON a.log_id = r.id
WHERE r.trace_id = '<本次返回的完整 Trace ID>'
ORDER BY a.attempt_no;
```

## 修改文件

| 范围 | 文件 |
| --- | --- |
| 协议、路由和执行结果 | `OpenAIRequestCompatibility.java`、`PlanExecutor.java`、`ProxyRequestEntity.java`、`ProxyResponseEntity.java`、`ChannelAttempt.java`、`UpstreamHttpException.java`、`BaseHttpAdaptor.java`、`UpstreamProblem.java` |
| 请求处理和审计 | `ProxyServiceCase.java`、`GatewayAudit.java` |
| 日志持久化 | `RequestLogEntity.java`、`ILogRepository.java`、`LogService.java`、`ILogDao.java`、`LogRepository.java`、`log_mapper.xml` |
| 管理接口和页面 | `RequestLogDTO.java`、`IDashboardService.java`、`DashboardServiceCase.java`、`DashboardController.java`、`logs.js`、`pages.css` |
| 数据库 | `waliapi.sql`、`private_grants.sql`、`migration_20261217_request_log_attempts.sql` |
| 回归与复测 | `OpenAIRequestCompatibilityTest.java`、`PlanExecutorTest.java`、`UpstreamProblemTest.java`、`ChannelAttemptMapperTest.java`、[verify-luna-agent.cjs](../scripts/verify-luna-agent.cjs) |
| 使用说明 | [README](../README.md)、[调用说明](gateway-integration.md)、本文及上述三张实测截图 |
