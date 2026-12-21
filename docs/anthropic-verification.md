# DaoApi 的 Anthropic Messages 接入与验收

2026-12-18 在本机完成了原始 HTTP、官方 SDK、浏览器和 MySQL 交叉验证。使用同一组已配置的真实渠道和项目密钥。请求内容为短文本和本地摘要计算，测试会产生上游用量。本文的短编号是 Trace ID 的前八位。

## 故障复现与处理

在旧版 `8899` 请求 `POST /v1/messages` 并启用 `stream: true`。Trace `13d31e41` 的 HTTP 状态为 200，响应声明为 `application/json`，正文却含 OpenAI 的 `chat.completion.chunk` 和 `[DONE]`。客户端把最后一项当成 JSON 解析就会遇到 `malformed SSE payload: [DONE]`。数据库第 9485 条请求被归为 `mode=chat`、`stream=0`、用量 0。此前同一模型还有 8 条 Messages 记录具有相同的非流式和零用量特征。

根因涉及三个环节。入口一直使用同步分支，DeepSeek 适配器固定选择 Chat 路径，返回端没有按客户端协议生成事件。即使删掉最后一行，客户端也收不到开始事件、工具块、结束原因和用量。

1. 入口按请求路径确定客户端协议。文本接口依据顶层 `stream` 决定返回 JSON 或 SSE。仅在省略该字段时才检查是否显式接受 SSE。空请求和非布尔值走参数错误处理。
2. 对每个已授权渠道独立构造上游请求。Claude 和指向官方 HTTPS 地址的 DeepSeek 使用原生 Messages。Chat 兼容渠道转换请求体中的系统提示、文本、图片和函数工具，并将响应转换回 Messages。官方 DeepSeek 的协议地址见 [DeepSeek 接入说明](https://api-docs.deepseek.com/guides/anthropic_api/)。
3. 转换器按请求维护状态，串行输出内容块，保留工具 ID，校验参数和停止原因。遇到交错的工具增量时按索引归并，在结束前读取尾部用量。成功流按 [Anthropic 流式协议](https://platform.claude.com/docs/en/build-with-claude/streaming) 发出具名事件，不追加 OpenAI 的结束标记。
4. 首次输出前可按现有策略对 429、5xx 和网络异常切换候选。已输出时停止重试，流内错误不发送成功结束帧。发现客户端断开则终止上游读取，记录 499。该状态是网关内部记录，客户端已收到的 HTTP 响应头不会改写。
5. 限制原生请求头转发，禁用上游重定向。密钥验证、模型授权、请求限制与上游错误按客户端协议返回。Messages 和带工具上下文的 Chat 不复用语义缓存。原生缓存读取及写入 Token 计入总输入，当前仍按既有输入单价计算。

## 开发端口 8899 的实测

原始 SSE 测试均为 HTTP 200、`text/event-stream;charset=UTF-8`。逐帧比对了 `event` 与 JSON 的 `type`，能拼出中文“你好”。首尾分别为 `message_start` 和 `message_stop`，没有 Chat 分片或 `[DONE]`。DeepSeek 的 7 个事件中包含一次 `ping`，Luna 返回 6 个事件。

| 实际调用 | Trace 前缀 | HTTP | 数据库输入 / 输出 Token | 客户端证据 |
| --- | --- | --- | --- | --- |
| DeepSeek 原生流 | `5dacdca3` | 200 | 11 / 1 | 7 个事件 |
| Luna 转换流 | `4542bd00` | 200 | 13 / 17 | 6 个事件 |
| DeepSeek 同步 | `106758e9` | 200 | 8 / 1 | `end_turn` |
| DeepSeek 工具请求 | `454355a8` | 200 | 310 / 39 | 19 帧，14 个增量，`tool_use` |
| DeepSeek 工具回填 | `76977259` | 200 | 371 / 10 | 15 帧，`end_turn`，摘要一致 |
| Luna 同步 | `ca2d7080` | 200 | 10 / 16 | `end_turn` |
| Luna 工具请求 | `5d9c8f20` | 200 | 161 / 26 | 19 帧，14 个增量，`tool_use` |
| Luna 工具回填 | `3b8d8d8f` | 200 | 207 / 12 | 14 帧，`end_turn`，摘要一致 |

SDK 在 DeepSeek 工具请求中分别报告普通输入 182、缓存命中 128，数据库总输入为 310。第二轮普通输入 243、命中 128，数据库总输入为 371。可使用以下只读查询复核。

```sql
SELECT r.seq, LEFT(r.trace_id,8) AS trace, r.model, r.protocol_type,
       r.stream, r.status_code, r.prompt_tokens, r.completion_tokens,
       a.channel_name, a.adjustments, a.output_started, a.error_code
FROM request_logs r
LEFT JOIN request_log_attempts a ON a.log_id = r.id
WHERE LEFT(r.trace_id,8) IN ('13d31e41','5dacdca3','4542bd00','106758e9','454355a8',
    '76977259','ca2d7080','5d9c8f20','3b8d8d8f','d6265173','57750fa6')
ORDER BY r.seq;
```

## 最新构建与反向测试

开发端口在 10:08 启动。后续增加了空请求体、Accept 协商和原生响应结构校验。10:11 对照时，开发实例的空请求仍为 HTTP 500。下面用回环端口 `18941` 运行包含全部修改的构建，连接相同数据库和实际渠道，单独关闭定时探测和同步。该端口仅用于验收。

| 场景 | 验证结果 |
| --- | --- |
| 两个模型的完整 SDK 脚本 | 均完成同步、流式调用和结果回填 |
| 空请求、非法 JSON、缺少模型 | 400，`invalid_request_error` |
| 明确指定同步、仅在嵌套字段出现 stream、Accept 中 SSE 权重为 0 | 均返回 JSON |
| 省略 stream 并显式接受 SSE | `8f788674` 收到 `message_stop` |
| 缺少密钥、超出模型授权 | 401 `authentication_error`，403 `permission_error` |
| 开发模式带受限密钥访问模型目录、无效密钥访问 | 仅返回获授权的 1 个模型，无效密钥返回 401 |
| Chat 转换不支持的扩展推理 | 400，未选择上游 |
| DeepSeek Responses、OpenAI 向量和审核 | `da5b24e2` 收到 `response.completed`，`490b1178` 返回 32 维向量，`816bd711` 返回 1 条审核结果 |
| 向不支持的渠道请求向量、请求语音合成 | 501，无错误的 Chat 请求 |

同一验收端口还测试了主动中断和截断。收到首帧即断开时，`57750fa6` 记录 `output_started=1`、`client_disconnected`、499，未重试。两个模型均在 8 Token 上限返回 `stop_reason=max_tokens` 和 8 个输出 Token，见 `be02120d`、`b61ccb0c`。

### 管理台验收

浏览器通过临时实例测试了 Messages 流式与同步、Responses 流式和 Chat 流式。四项均返回 200，页面能显示中文、Token 和对应 Trace ID，未观察到页面脚本异常。接入页 `d6265173` 显示 59 Token，与数据库 39 + 20 一致。客户端计时包含浏览器往返开销。

![Messages 流式在线测试](images/anthropic-usage.png)

在同一管理台查询开发端口发出的 `5d9c8f20`，可以看到渠道、协议转换、Luna 参数调整、上游请求 ID 和 187 Token。

![Luna 工具调用的渠道追踪](images/anthropic-trace.png)

## 复测方法

准备 Node.js 20 或更高版本，在环境中注入一把有模型权限和可用预算的 `DAOAPI_API_KEY`。从仓库根目录执行。安装位置仅用于运行验证脚本，Java 服务无需该依赖。

```powershell
npm install --prefix ./data/messages-sdk --ignore-scripts --no-package-lock @anthropic-ai/sdk@1.22.0
$env:NODE_PATH = (Resolve-Path ./data/messages-sdk/node_modules).Path
$env:DAOAPI_BASE_URL = "http://127.0.0.1:8899/v1"
node ./scripts/verify-messages.cjs deepseek-flash
node ./scripts/verify-messages.cjs gpt-6-luna
```

[脚本](../scripts/verify-messages.cjs) 自动去掉 SDK 地址末尾的 `/v1`。每个模型发起三次真实请求，禁用 SDK 重试。脚本校验同步响应、内容块索引、工具参数和调用 ID，再计算随机字符串的 SHA-256 摘要，回填前 16 位十六进制字符并核对最终输出。仅允许执行脚本内定义的本地摘要函数。

## 改动范围与限制

| 模块 | 文件 |
| --- | --- |
| HTTP 入口及前置校验 | `GatewayController.java`、`ApiKeyAuthFilter.java`、`AuditEventFilter.java`、`GatewayRequestGuard.java`、`PrivateNetworkFilter.java` |
| 转发和路由 | `ProxyServiceCase.java`、`GatewayEndpoint.java`、`ProxyRequestEntity.java`、`ProtocolRoute.java`、`PlanExecutor.java` |
| 转换与用量 | `AnthropicConverter.java`、`AnthropicStreamConverter.java`、`MessagesError.java`、`TokenUsage.java` |
| 上游适配 | `BaseHttpAdaptor.java`、`ClaudeAdaptor.java`、`DeepSeekAdaptor.java`、`OpenAIAdaptor.java` |
| 管理台 | `usage.js`、`logs.js` |
| 回归测试 | `GatewayEndpointNegotiationTest.java`、`GatewayEndpointTest.java`、`ProtocolRouteTest.java`、`AnthropicConverterTest.java`、`AnthropicStreamConverterTest.java`、`MessagesUsageTest.java`、`scripts/verify-messages.cjs` |
| 文档与截图 | `README.md`、`docs/gateway-integration.md`、本文件、`images/anthropic-usage.png`、`images/anthropic-trace.png` |

Maven 定向回归共 22 个测试类、117 项，失败 0、错误 0、跳过 0。另对两个前端脚本和 SDK 脚本执行了 Node 语法检查。

本次原生上游实测使用 DeepSeek，未直连 Claude。传统补全和图片生成验证了路由，未实际生成图片或调用传统补全。Chat 转换不提供签名推理块、服务端工具等完整 Claude 专有语义。当前没有反向的 Chat 到原生 Claude 或 Gemini 转换、音频文件传输、实时 WebSocket 代理或独立缓存费率。本次验证覆盖网关接口和管理台，未提交工作台的业务文档。
