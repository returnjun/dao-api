# 其他项目如何调用 DaoApi

业务项目通过 HTTP 调用 DaoApi，由网关选择上游渠道。已有模型配置界面的项目可以直接选择 **OpenAI 兼容 / Chat Completions**，填写以下三项。

| 配置项 | 填写内容 |
| --- | --- |
| Base URL | 本机开发默认使用 `http://127.0.0.1:8899/v1`。控制台侧栏的「复制地址」和「接入示例」页面可复制当前实例的地址。 |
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

## 从另一台机器或容器连接

| 调用方的位置 | Base URL |
| --- | --- |
| 与网关运行在同一台主机，双方都是普通进程 | `http://127.0.0.1:8899/v1` |
| 另一台机器，访问开发实例 | `http://<网关所在机器的内网 IP>:8899/v1`。网关须监听该网络接口，调用方须能访问该端口。已部署 HTTPS 的环境填写 `https://<网关域名>/v1`。 |
| Windows 或 macOS Docker Desktop 容器访问宿主机上的开发实例 | `http://host.docker.internal:8899/v1`。[Docker Desktop 网络说明](https://docs.docker.com/desktop/features/networking/networking-how-tos/) |
| 业务容器和本仓库 Compose 中的网关服务加入同一 Docker 网络 | `http://dao-api:8091/v1`。这里使用仓库 Compose 的服务名和容器端口。[仓库 Compose 配置](dev-ops/docker-compose-app.yml) · [Compose 网络说明](https://docs.docker.com/compose/how-tos/networking/) |

## 常见连接问题

| 现象 | 先检查什么 |
| --- | --- |
| 连接被拒绝或超时 | 从**业务项目所在机器或容器**请求网关根地址下的 `GET /health`。返回 `status: ok` 表示能连到网关，随后再用密钥查询可用模型。 |
| HTTP 401 或 403 | 确认使用已启用的 DaoApi 项目密钥，传入 `Authorization: Bearer <密钥>`。按错误正文检查密钥有效期、模型权限或安全策略。 |
| HTTP 404 | 查看客户端实际请求 URL，确保路径中只有一个 `/v1`，聊天请求最终落到 `/v1/chat/completions`。 |
| HTTP 429 | 项目密钥限流或预算不足时检查密钥设置。上游渠道返回 429 时，网关会按优先级尝试同一模型的下一条授权渠道。所有候选均返回 429 时，客户端会收到 429。 |
| HTTP 502 或 503 | 到「请求日志」查看上游错误，再确认「渠道管理」中至少有一个此密钥允许使用且支持所选模型的启用渠道。 |
