# 其他项目如何调用 DaoApi

业务项目通过 HTTP 调用 DaoApi，由网关选择上游渠道。已有模型配置界面的项目可以直接选择 **OpenAI 兼容 / Chat Completions**，填写以下三项。

| 配置项 | 填写内容 |
| --- | --- |
| Base URL | 服务器授权容器使用 `http://dao-api:8091/v1`，本机开发默认使用 `http://127.0.0.1:8899/v1`。控制台侧栏的「复制地址」和「接入示例」页面可复制当前实例的地址。 |
| API Key | 登录 DaoApi 控制台，在「API 密钥」中找到项目，点密钥旁的「复制」即可取得完整值，无需显示明文。新建时可在「添加密钥」弹窗中直接复制，点「确认」保存后生效。供应商密钥由网关管理员在「渠道管理」维护。 |
| Model | 选择这把密钥可以调用的**聊天模型 ID**。下面使用 `deepseek-flash` 举例，可用 ID 以 `GET /v1/models/accessible` 返回的 `data[].id` 为准。 |

客户端最终应向 `POST /v1/chat/completions` 发请求。如果配置项要求**完整 Endpoint**，本机填写 `http://127.0.0.1:8899/v1/chat/completions`。如果框架已自带完整的 `/v1/chat/completions` 路径，主机地址填到端口即可。真实密钥放在业务后端的环境变量或密钥配置中，浏览器前端通过自己的后端调用。

## 在调用方验证连接

以下命令适用于 Windows PowerShell。先设置地址，粘贴项目密钥，再列出它能访问的模型。查询模型列表不会发起推理。

```powershell
$env:DAOAPI_BASE_URL = 'http://127.0.0.1:8899/v1'
$secret = Read-Host '粘贴 DaoApi 项目密钥' -AsSecureString
$env:DAOAPI_API_KEY = [System.Net.NetworkCredential]::new('', $secret).Password
$headers = @{ Authorization = "Bearer $env:DAOAPI_API_KEY" }

$catalog = Invoke-RestMethod -Uri "$env:DAOAPI_BASE_URL/models/accessible" -Headers $headers
$catalog.data | Select-Object -ExpandProperty id
```

在同一窗口把模型名换成上一步列出的聊天模型，发送一次非流式请求。这一步会使用该项目的调用额度。

```powershell
$env:DAOAPI_MODEL = 'deepseek-flash'
$body = @{
    model    = $env:DAOAPI_MODEL
    messages = @(@{ role = 'user'; content = '请只回复 OK' })
    stream   = $false
} | ConvertTo-Json -Depth 5

$reply = Invoke-RestMethod -Method Post -Uri "$env:DAOAPI_BASE_URL/chat/completions" -Headers $headers -ContentType 'application/json; charset=utf-8' -Body ([Text.Encoding]::UTF8.GetBytes($body))
$reply.choices[0].message.content
```

成功时最后一行打印模型的回复正文。可到管理台「请求日志」按模型和时间核对渠道、状态及耗时。以下示例沿用 `DAOAPI_BASE_URL`、`DAOAPI_API_KEY`、`DAOAPI_MODEL` 三个环境变量。通过 IDE、容器或服务启动时，请把这三项填入对应的启动配置。

在 Bash 中，设置好 `DAOAPI_BASE_URL` 和 `DAOAPI_API_KEY` 后，也可以直接用 cURL。将 JSON 中的模型 ID 换成该密钥可用的聊天模型即可。

```bash
curl -sS "$DAOAPI_BASE_URL/chat/completions" \
  -H "Authorization: Bearer $DAOAPI_API_KEY" \
  -H 'Content-Type: application/json' \
  --data '{"model":"deepseek-flash","messages":[{"role":"user","content":"你好"}],"stream":false}'
```

## Java 项目

以下示例适用于使用 `spring-boot-starter-web` 的 Spring Boot 3.4 项目。在业务项目中运行 `DaoApiExample` 即可。[Spring HTTP 客户端文档](https://docs.spring.io/spring-framework/reference/integration/rest-clients.html)

```java
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

public class DaoApiExample {
    public static void main(String[] args) {
        var body = Map.of(
                "model", System.getenv("DAOAPI_MODEL"),
                "messages", List.of(Map.of("role", "user", "content", "你好")),
                "stream", false);
        JsonNode reply = RestClient.create().post()
                .uri(System.getenv("DAOAPI_BASE_URL") + "/chat/completions")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + System.getenv("DAOAPI_API_KEY"))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(JsonNode.class);
        System.out.println(reply.required("choices").required(0).required("message").required("content").asText());
    }
}
```

## Python 项目

在业务项目的 Python 环境中安装 `python -m pip install openai`。已有 OpenAI Python 客户端的项目可以直接配置 `base_url` 和 `api_key`。[Chat Completions 方法文档](https://developers.openai.com/api/reference/python/resources/chat/subresources/completions/methods/create)

```python
import os
from openai import OpenAI

client = OpenAI(base_url=os.environ["DAOAPI_BASE_URL"], api_key=os.environ["DAOAPI_API_KEY"])
reply = client.chat.completions.create(
    model=os.environ["DAOAPI_MODEL"],
    messages=[{"role": "user", "content": "你好"}],
    stream=False,
)
print(reply.choices[0].message.content)
```

## Windows 本地开发与 Docker Desktop

Windows 上从 IDE 运行 DaoApi 时，浏览器使用 `http://127.0.0.1:8899`。在本体工作台的桌面版打开「模型管理 → 更改连接」，填写 `http://127.0.0.1:8899/v1` 和 **DaoApi 项目密钥**。点击「预览模型列表」，选择构建和问答模型后再保存。切换地址时需重新输入对应密钥。

桌面工作台通过 `deploy/compose.desktop.yaml` 启用 `ONTOLOGY_DESKTOP_DAOAPI=1`，把上述地址转换为 `http://host.docker.internal:8899/v1`。保存后显示此地址属于正常行为。其他 Docker 客户端需自行配置可达的宿主机地址。不要为了本地调试把管理台改为监听所有网卡。

本地开发实例的 `GET /v1/models` 可匿名查看。请用带项目密钥的 `GET /v1/models/accessible` 验证授权，再用模型测试验证生成和额度。工作台的自动转换仅适用于本机开发环境。服务器私有部署的 8899 只用于管理。

## 服务器容器接入

服务器上只给指定业务后端加入 `daoapi_clients` 并分配白名单内的固定地址。管理台通过 SSH 隧道登录，游客功能关闭，禁止将网关端口暴露给其他机器。详见[部署和业务 Compose 示例](private-deployment.md)。

在授权容器内使用 `http://dao-api:8091/v1`。将独立的项目密钥作为运行时机密注入应用，避免使用网关管理员密码、供应商密钥或将密钥嵌入前端。对接前从容器中携带密钥查询 `GET /v1/models/accessible`，确认返回了预期模型。仅在开发机上直接运行的程序使用 `http://127.0.0.1:8899/v1`。

## Agent 工具调用和流式输出

当前使用 OpenAI 官方渠道的 `gpt-6-luna` 时，可以通过 `/v1/responses` 发送原生工具定义。消费 `response.function_call_arguments.delta`，核对完整参数后再执行工具，用相同 `call_id` 回传 `function_call_output`。对于无状态请求，下一轮还需带上上轮输出项。核对 `response.completed` 和最终用量。

也可通过 `/v1/chat/completions` 使用 `tools`。按索引拼接 `delta.tool_calls`，保留助手的 `tool_calls`，用 `role: tool` 和相同 `tool_call_id` 回填。建议显式使用 `max_completion_tokens` 和 `reasoning_effort: "none"`。网关在匹配官方渠道和该上游模型时会兼容旧字段，具体条件及可执行脚本见[验证记录](luna-agent-verification.md)。

客户端须同时检查 HTTP 状态、流内错误和终止事件。流中收到错误后停止处理，避免再次执行有副作用的工具。保留响应头 `X-Trace-Id` 供管理员排查。

## 使用 Anthropic Messages

Anthropic SDK 的 `baseURL` 填本机 `http://127.0.0.1:8899` 或私有网络内的 `http://dao-api:8091`。SDK 自带 `/v1/messages` 路径。使用 DaoApi 项目密钥，直接用 HTTP 时可按下面的方式检查实际事件。

```bash
curl -N -sS http://127.0.0.1:8899/v1/messages \
  -H "x-api-key: $DAOAPI_API_KEY" \
  -H "anthropic-version: 2023-06-01" \
  -H "Content-Type: application/json" \
  -d '{"model":"deepseek-flash","max_tokens":256,"stream":true,"messages":[{"role":"user","content":"请只回复你好。"}]}'
```

常规成功流从 `message_start` 开始，经内容块和 `message_delta`，以 `message_stop` 结束。若遇到 `event: error` 或提前断开，停止处理。工具参数按内容块索引拼接 `input_json_delta.partial_json`，核验完整参数、工具权限和 `stop_reason=tool_use` 后再执行。下一轮保留完整助手消息，用户消息用 `tool_result.tool_use_id` 引用上一次的 `tool_use.id`。参见[两轮工具调用和真实接口验收](anthropic-verification.md)。

在「请求日志」按 Trace ID 展开渠道尝试。`Messages (native)` 表示上游支持原生 Messages，`Messages -> Chat -> Messages` 表示网关执行了协议转换。当前 Chat 转换支持常规文本和函数工具。需要签名推理块、服务端工具等扩展能力时，请使用具备相应能力的原生上游。

## 常见连接问题

| 现象 | 先检查什么 |
| --- | --- |
| 连接被拒绝或超时 | 检查容器是否连接指定网络，使用 `http://dao-api:8091/v1/models` 携带密钥验证。`/health` 只用于本地和管理入口。 |
| HTTP 400 | 检查 `error.code`、`error.param` 及 `trace_id`。`response_format` 指向输出格式约束，严格 Schema 要求对象属性全部列入 `required`。`reasoning_effort` 可能表示当前推理档位与工具调用不兼容。 |
| HTTP 401 或 403 | 确认使用已启用的 DaoApi 项目密钥，传入 `Authorization: Bearer <密钥>`。私有模式收到 403 时先核对容器固定地址和白名单，再检查密钥有效期、模型权限和安全策略。 |
| HTTP 404 | 查看客户端实际请求 URL，确保路径中只有一个 `/v1`，聊天请求最终落到 `/v1/chat/completions`。 |
| HTTP 429 | 项目密钥限流或预算不足时检查密钥设置。上游渠道返回 429 时，网关会按优先级尝试同一模型的下一条授权渠道。所有候选均返回 429 时，客户端会收到 429。 |
| HTTP 502 或 503 | 到「请求日志」查看上游错误，再确认「渠道管理」中至少有一个此密钥允许使用且支持所选模型的启用渠道。 |
