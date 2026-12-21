<p align="center">
  <img src="dao-api-app/src/main/resources/static/favicon.svg" width="72" height="72" alt="DaoApi 路由图标">
</p>

<h1 align="center">DaoApi</h1>

<p align="center"><strong>统一接入大模型，按项目管理密钥与用量。</strong></p>

<p align="center">
  <a href="docs/private-deployment.md">服务器私有部署</a> ·
  <a href="#本地部署">本地部署</a> ·
  <a href="#接入已有网关">接入已有网关</a> ·
  <a href="docs/gateway-integration.md">代码示例</a><br>
  <a href="#管理渠道和密钥">渠道与密钥</a> ·
  <a href="#测试与游客目录">测试与游客目录</a> ·
  <a href="#排查一次请求">日志排查</a>
</p>

> **服务器只允许本机指定的业务容器调用。** 使用[私有部署指南](docs/private-deployment.md)启动。网关和 MySQL 不发布端口，业务端同时校验容器来源与项目密钥，管理台只绑定服务器回环地址。上线前运行[隔离验收](docs/private-verification.md)。

![DaoApi 管理台，展示累计请求、Token 用量、响应耗时、启用渠道、成功率与模型调用排行](docs/images/overview.jpg)

一个业务项目只需保存 **DaoApi 地址、项目密钥和模型 ID**。管理员在网关集中维护供应商密钥，按模型分配流量，必要时切换上游。本地开发实例支持游客查看目录，服务器私有模式关闭游客入口。

上图来自本地实例的 **1,221 条历史记录**，其中 585 条为对话、636 条为模型测试。网关共记录 902,632 个 Token，1,059 次返回 HTTP 2xx，累计成功率为 86.7%。这些数值包含失败测试，不能用于推算并发容量或线上可用率。

> 截图中的渠道和项目已改用编号，上游地址、密钥、请求正文及客户端信息已隐去。实拍实例使用 `8900` 端口，下文使用默认端口 `8899`。

## 接入已有网关

已有网关时，先向管理员领取一把项目密钥。使用支持 OpenAI Chat Completions 的客户端，按下表配置。

| 客户端配置 | 本机示例 | 如何确认 |
| --- | --- | --- |
| Base URL | `http://127.0.0.1:8899/v1` | 在管理台侧栏点「复制地址」。服务器上的授权容器使用 `http://dao-api:8091/v1`，管理台端口不能用于推理。 |
| API Key | `sk-daoapi-…` | 由「API 密钥」页面签发，保存在业务后端。旧密钥可继续使用。 |
| Model | `deepseek-flash` | 从当前密钥可访问的模型中选一个支持对话的 ID。 |

### 先确认模型权限

在 Bash 或 Git Bash 中运行以下命令。查询只读取网关配置，不发起模型推理。

```bash
DAOAPI_BASE_URL='http://127.0.0.1:8899/v1'
read -rsp '粘贴 DaoApi 项目密钥后按回车 ' DAOAPI_API_KEY
echo
curl -sS "$DAOAPI_BASE_URL/models/accessible" \
  -H "Authorization: Bearer $DAOAPI_API_KEY"
```

从返回的 `data[].id` 取模型 ID。服务器私有模式下，两个模型目录都需要项目密钥，只显示授权范围。本地开发模式保留公开目录，例如截图实例的 `GET /v1/models` 返回 79 个模型，限制到 `deepseek-flash` 的项目密钥查询 `GET /v1/models/accessible` 时只返回这一个。

### 模型权限与美元预算

在 **API 密钥 → 模型计价** 输入网关模型的输入和输出单价，单位是 **USD / 百万 Token**。填写能覆盖该模型实际用量的输入和输出 Token 上限。模型别名按对客户端公开的模型 ID 配置单价。

添加或编辑密钥时可勾选允许使用的模型，并设置累计美元预算。预算填 `0` 表示不限。网关使用设定的输入上限和请求的输出上限做预扣，按上游报告的输入和输出 Token 结算。余额不足返回 HTTP `429`。预算密钥无法调用未计价的模型或使用其他计费单位的接口；已授权的缓存命中不产生上游费用。

上游返回 `4xx` 时退回预扣。用量缺失或调用结果未知时保留预扣金额。管理台的已用金额包含正在处理的预扣，按网关维护的美元单价计算。如果实际用量超过配置的 Token 上限，网关记录实际金额，余额不足时拒绝后续付费调用。需要升级已有数据库时，先执行下方的预算迁移。

### 发送一条对话

在同一终端执行。把 `deepseek-flash` 换成刚查到的聊天模型。此操作会发送真实请求，可能产生上游费用。

```bash
curl -sS "$DAOAPI_BASE_URL/chat/completions" \
  -H "Authorization: Bearer $DAOAPI_API_KEY" \
  -H 'Content-Type: application/json' \
  -d '{
    "model": "deepseek-flash",
    "messages": [{"role": "user", "content": "请只回复 OK"}],
    "stream": false
  }'
```

非流式回复正文位于 `choices[0].message.content`。如需逐段读取，在支持流式输出的渠道上把 `stream` 改为 `true` 并给 cURL 加上 `-N`。

仓库保留了一次 [真实调用记录](docs/verification/live-gateway-response.json)。`deepseek-flash` 返回了 `OK`，HTTP 状态码为 `200`，用量为 55 Token，耗时 1,039 毫秒。这是一次历史调用的结果，耗时会随模型和上游负载变化。

<details>
<summary>查看管理台里的在线测试和代码示例</summary>

「接入示例」支持 OpenAI Chat、OpenAI Responses 和 Anthropic Messages。选择项目密钥、模型和协议，勾选「流式输出」即可直接测试 SSE，也可以关闭流式查看同步结果。测试页显示用量、耗时和 Trace ID，示例支持 cURL、JavaScript、TypeScript 和 Java。

![接入示例页使用 Anthropic Messages 流式调用 DeepSeek](docs/images/anthropic-usage.png)

</details>

使用 PowerShell、Java、Python 或容器部署的项目，请看[完整接入指南](docs/gateway-integration.md)。OpenAI Chat 完整地址为 `http://127.0.0.1:8899/v1/chat/completions`。Anthropic SDK 的 `baseURL` 填 `http://127.0.0.1:8899`，SDK 自行拼接 `/v1/messages`。详见[流式工具调用与验证记录](docs/anthropic-verification.md)。

## 管理渠道和密钥

### 为同一个模型配置多条线路

进入「渠道管理 → 添加渠道」，填写名称、类型、上游 Base URL 和供应商密钥。确认目标地址后点击 **检测模型**。网关只读取上游目录，不逐个调用模型。支持按名称搜索、按类型筛选、全选当前结果，也可勾选「只看已选」复核清单。

![添加渠道时选择上游目录中的模型](docs/images/catalog-select.png)

检测模式默认全选，至少保留一个模型。点「保存渠道」后，每日同步会保留本次排除的模型，后续出现的新 ID 仍会自动加入。只允许固定清单时，请关闭「每日同步新模型」。已保存的排除项可以在编辑时取消。若供应商没有模型目录，可切换「手动填写模型」。新建手动渠道时需明确勾选通配才会允许所有模型。

OpenAI 官方根地址会自动补全 `/v1`。第三方 OpenAI 兼容渠道建议填写完整 API 根路径。内网来源设置、手机截图和接口验收见[模型发现与测试记录](docs/model-discovery-verification.md)。

![三条已启用的渠道，列表展示渠道类型、支持的模型、优先级、权重和操作入口](docs/images/channels.jpg)

| 你想达到的效果 | 配置和实际行为 |
| --- | --- |
| 主渠道优先，备用渠道兜底 | 让两个渠道提供同一模型或对应别名。网关先筛出密钥有权使用的候选渠道，优先尝试优先级数值更大的渠道。 |
| 同级渠道分摊请求 | 将优先级设为相同，再按权重随机选择。权重影响被选中的概率，短时间内的请求数可能有波动。 |
| 上游故障时切换 | 普通请求和流式请求在输出前遇到网络异常、上游 408、429 或 5xx 时可尝试下一条授权渠道。参数错误等其他 4xx 直接返回。已经发出的工具调用和文本不会被跨渠道重放。 |
| 让业务侧保持固定模型名 | 通过渠道的模型映射配置别名。管理员可在请求日志对照客户端模型名和实际上游模型名。 |

### 给每个项目单独发放密钥

在「API 密钥 → 添加密钥」中按项目命名，设置额度，点「确认」保存。额度填 `0` 表示不限额。新增弹窗和列表都提供「复制」按钮，密钥保持遮挡时也能一键复制完整值。项目下线时可单独停用对应密钥，其他项目无需更换配置。

![项目密钥列表，密钥掩码旁提供复制和显示按钮](docs/images/project-keys.jpg)

管理接口还支持按密钥设置模型范围、渠道范围、有效期和每分钟请求速率。[密钥字段定义](dao-api-api/src/main/java/daoha/top/api/dto/ApiKeyDTO.java) 中的 `rateLimit` 按**单个网关实例**生效。部署多个副本时，各实例独立计数。

## 测试与游客目录

### 按渠道同步模型

在「渠道管理」点击 **同步模型** 可立即更新该渠道。在「编辑」窗口可以查看最近一次同步时间、结果和模型数量，也可以关闭该渠道的每日自动同步。停用渠道不会同步。模型列表留空表示允许全部模型，自动同步会跳过这类渠道，手动同步会请求确认后再填入具体模型。

默认启动 30 秒后首次同步，每轮结束 24 小时后再检查。后台读取上游目录，不批量发起模型生成。OpenAI 兼容渠道使用 Base URL 下的 `/models`，Claude、Gemini 和 Ollama 使用各自的模型列表接口。目录只能说明上游列出了该模型，具体调用还取决于协议、账户权限和剩余额度。

| 同步时的情况 | 网关行为 |
| --- | --- |
| 发现新 ID | 保留原有顺序，追加新模型，去重。多密钥轮换渠道只自动新增每把启用密钥都列出的模型。 |
| 模型缺失 | 所有启用密钥的完整目录都不再列出该模型时，记录该渠道首次缺失的时间。连续缺失**超过 30 天**，再次取得完整目录且期间没有成功调用，才从该渠道移除。 |
| 恢复或成功调用 | 任一密钥的目录重新列出该模型，或请求日志记录同渠道、同上游模型成功调用，会重置缺失计时。已移除的模型重新满足新增条件时自动加回。 |
| 无调用、限流、连接失败、空目录、不完整分页或某把密钥无法读取目录 | 不据此移除模型。失败的同步保留原列表。 |

模型别名及其映射目标受到保护。同步不修改项目密钥白名单、预算、价格或历史日志。若管理员需要固定的手工列表，可关闭此渠道的自动同步。仅管理员能访问 `POST /api/v1/channels/{id}/sync-models` 和 `GET /api/v1/channels/{id}/model-sync`。手动替换通配配置需要显式传入 `?replaceWildcard=true`。请检查返回体中的 `data.success` 和 `data.message`。

### 管理员按渠道测试

「保存并前往测试」打开刚添加的渠道，不会自动发起付费调用。「模型测试」默认根据上游模型名、渠道类型和地址匹配协议，单项测试也可以手动指定。协议建议是推断结果，需结合实际响应判断账户权限和上游可用性。

![同一渠道使用不同协议进行真实测试并保留最近结果](docs/images/catalog-tests.png)

「测试全部」始终逐项匹配协议，输入关键词后仅测试当前筛选结果。确认弹窗会列出预计调用数和跳过数，最多同时发出 4 个请求，可以停止后续排队任务。图片和搜索需单项确认，音频、实时、未识别及不支持的模型不参加批量测试。真实调用可能产生费用。

管理台按渠道、模型及当前别名映射显示最近一次实测的时间、状态、协议和耗时。刷新页面会重新读取请求日志，清理相应日志后历史结果也会消失。

### 游客免密查结果（仅本地开发）

在登录页点「以游客身份查看」，即可按名称搜索已启用渠道提供的模型和别名，查看每个模型最近一次测试的时间、耗时和结果。没有历史记录的模型显示「未测试」。

![游客模型目录，展示可访问模型数量、最近一次测试耗时和模型列表](docs/images/guest-catalog.jpg)

游客只能浏览目录。服务端会拒绝游客访问密钥、渠道配置、请求日志和管理操作，也不允许发起推理或重新测试。浏览目录不会消耗上游额度。**目录反映最近的测试记录**，实际调用权限以项目密钥为准。

<details>
<summary>查看登录入口和手机端布局</summary>

![DaoApi 登录页提供管理员登录和免密游客入口](docs/images/login.jpg)

<p align="center">
  <img src="docs/images/mobile-overview.jpg" width="42%" alt="手机端管理台，查看请求量、Token 和成功率">
  &nbsp;&nbsp;
  <img src="docs/images/mobile-guest.jpg" width="42%" alt="手机端游客搜索 qwen3.6，看到两条成功和一条失败">
</p>

</details>

### 为什么 242 毫秒的模型反而显示失败

在游客目录搜索 `qwen3.6`，再由管理员在「请求日志」的**搜索关键词**中输入相同内容，可以对上三条测试记录。

![关键词 qwen3.6 的日志，显示同一批测试中的 HTTP 200 和 503](docs/images/test-history.jpg)

这批测试中，`qwen3.6-flash` 用了 1,977 毫秒，返回 HTTP 200。`qwen3.6-max-preview` 只用了 242 毫秒就返回 HTTP 503，输出为零。**先确认请求成功，再比较相同测试方式下的耗时。**

## 排查一次请求

从首页「请求分析」选中一根柱子，记录时间和模型名。切换「耗时」与「Token」，可以判断哪次调用响应较慢、消耗了多少 Token。下图最后一条 `glm-5.3-flash` 请求耗时约 17.71 秒。

![深色主题下的请求耗时视图，最后一次调用为 17.71 秒](docs/images/overview-dark.jpg)

进入「请求日志」，把完整 ID 填入**模型筛选**。首行能对上这笔请求，渠道为「渠道 01」，状态码为 `200`，耗时 17,708 毫秒。点开该行还可以看到输入 228、输出 82，合计 310 Token。

![按完整模型 ID 筛选日志，首行显示 200、310 Token、17708 毫秒和安全状态](docs/images/request-logs.jpg)

调用方可以保存响应头 `X-Trace-Id`。管理员用它搜索并展开「请求日志 → 渠道尝试」，按顺序核对每次尝试的协议、模型、耗时、状态、参数调整和上游请求 ID。展开这部分只读取诊断元数据。下图中首选渠道连接失败，第二个渠道成功完成了流式请求。

![首选渠道断连后切至 OpenAI 官方渠道的实际追踪](docs/images/luna-switch.png)

参见 [gpt-6-luna 两种协议的工具调用、流式输出和错误复现](docs/luna-agent-verification.md)。其中包含可重复运行的真实调用脚本。

| 指标 | 统计范围 |
| --- | --- |
| 累计请求、Token 用量、平均响应耗时、请求成功率 | 全部入库记录。成功率按 HTTP 2xx 计算，平均耗时按有计时的记录计算。 |
| P95 和模型调用排行 | 取最近 50 条记录。P95 只使用其中有耗时的样本，约 95% 的样本耗时不超过这个值。 |
| 请求分析 | 按入库顺序展示最近 7 次请求，每根柱子对应一次请求。 |

## 安全审计

管理员进入「安全审计」，查看全局策略、规则命中和管理事件。首次启动默认为**仅审计**，保存策略后下一次请求使用新配置，其他实例最多延迟 2 秒。升级后可先观察正常业务的命中情况，再按需切换模式。游客无法访问该页面和相应接口。

![安全策略与规则命中](docs/images/security-policy.png)

| 处置模式 | 普通请求与开启扫描的非流式响应 |
| --- | --- |
| 仅审计 | 记录命中规则，原样放行。 |
| 告警 | 记录告警和追踪 ID，原样放行。 |
| 脱敏 | 打开「敏感信息脱敏」后，用 `[REDACTED]` 替换命中的凭据、隐私字段和指定脱敏的自定义匹配。 |
| 阻断 | 拒绝明确设为阻断的自定义匹配。打开「阻断高危及严重风险」后，任意一条高危或严重规则命中即返回 HTTP 403。其余自定义脱敏规则仍可生效。 |

- 内置 68 条规则，覆盖凭据、隐私、本地路径、网络请求、工具调用、提示词注入、Unicode 混淆等信号。支持自定义关键词和 RE2/J 正则。关键词忽略大小写，正则不支持反向引用和环视，匹配内容最长 512 字符。规则的名称和匹配表达式会保存在配置表中，请勿填入真实密钥。
- 请求在选路前检查。请求被拦截时不会调用上游。非流式响应在返回前检查，响应被拦截时已经发生的上游用量仍计费。SSE 请求同样执行入口策略，流式响应只审计前 65,536 个字符的文本增量，无法撤回已经发送的数据。规则匹配可能误报或漏报。
- 从客户端响应头取得 `X-Trace-Id`，在「请求日志」搜索该值，或点击安全发现中的关联日志。一个请求可命中多条规则，统计卡片按发现条数计算。每阶段保留至多 128 条发现，证据使用掩码和摘要。日志写入失败会在安全页提示当前实例的累计次数。
- 「管理审计」记录登录、权限拒绝、密钥读取、策略和渠道修改等事件。清空请求日志不会清空管理审计。生产环境可将应用对 `audit_events` 的数据库权限限制到 `SELECT` 和 `INSERT`，应用内的追加写入不能阻止数据库管理员修改记录。

[查看阻断请求与关联证据](docs/images/security-log.png) · [查看管理事件](docs/images/security-events.png) · [查看验证记录和代码入口](docs/security-verification.md)

### 数据留存与密钥

默认不保存请求、响应正文。启用「保留脱敏正文片段」后，单条正文超过 65,536 字符、请求被拦截、扫描异常或流式响应时，相关正文会跳过。调试正文会再次单独脱敏，仍可能含有未被规则识别的私密信息。保留期为 1 至 365 天，默认 30 天，到期停止展示，后台按小时分批清理。留存期限只作用于新版调试正文。历史日志正文和旧缓存需要由数据所有者另行处理。

| 设置 | 默认行为 |
| --- | --- |
| `DAOAPI_MAX_CONCURRENCY_PER_KEY` | 每个项目密钥每个实例最多 16 个在途请求，超过返回 429，流式请求占用至结束。管理台模型测试使用独立计数。 |
| `DAOAPI_MAX_REQUEST_BYTES` | 网关和模型测试 POST 请求体上限 8 MiB，超过返回 413，包含分块传输。 |
| `WALIAPI_SEMANTIC_CACHE_ENABLED` | 默认关闭。显式开启后按项目密钥、授权渠道和接口隔离缓存，跳过风险命中，缓存只保存响应和元数据。命中后仍执行响应策略。 |
| `DAOAPI_CHANNEL_MASTER_KEY` | 私有部署必填，本地开发可选。由密钥管理工具提供随机 32 字节的标准 Base64 编码，启用 AES-256-GCM 加密新写入的渠道凭据、密钥池和扩展配置。所有实例需使用同一主密钥，妥善备份，切勿提交到仓库。 |

仅本地开发允许未配置主密钥时按原格式写入。启用前先更新全部实例，避免旧版本读取密文。启用后需重新填写已有渠道凭据才能将其加密，当前密钥列加密后最多容纳 347 字节原文。此开关不加密本地项目密钥。列表只返回掩码，管理员点击显示或复制时才读取完整项目密钥，该读取会被审计。渠道列表和导出不含上游密钥，导入时需重新提供凭据。

登录尝试按直连来源 IP 在单实例限流，管理员成功登录后重置。管理台接口限定同源，私有部署使用独立管理代理，禁止信任转发来源头。多实例部署时并发与登录限流分别计数。

## 本地部署

以下流程用于本机开发，默认只接受回环连接。服务器按[私有部署指南](docs/private-deployment.md)使用 `prod` 配置。

准备 JDK 17、Maven 3.6.3 或更高版本、MySQL 8 和 MySQL 命令行客户端。以下命令从仓库根目录执行，Windows 可用 Git Bash。管理台随 Spring Boot 一起打包，无需单独构建前端。

### 1. 初始化新库

**仅用于全新安装。** 已有 DaoApi 数据库时跳过本步。初始化脚本只建立空表，不附带项目密钥、上游地址和历史请求。

```bash
sql=docs/dev-ops/mysql/sql
(
  echo 'CREATE DATABASE daoapi CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;'
  echo 'USE daoapi;'
  cat "$sql/waliapi.sql"
  cat "$sql/migration_20261002_ratelimit.sql" "$sql/migration_20261002_parity.sql"
  echo 'SHOW TABLES;'
) | mysql --default-character-set=utf8mb4 -u root -p
```

成功后应看到 13 张表。应用账号的最小权限见 [private_grants.sql](docs/dev-ops/mysql/sql/private_grants.sql)。

已有数据库启用逐次渠道追踪时，执行[渠道尝试迁移](docs/dev-ops/mysql/migrations/migration_20261217_request_log_attempts.sql)，为应用账号授予新表的 `SELECT` 和 `INSERT` 权限，再启动新版。旧请求无法回填未保存的尝试记录。

已有数据库升级美元预算时，在重新启动 DaoApi 前执行 [预算迁移](docs/dev-ops/mysql/migrations/migration_20261211_api_key_budgets.sql)。

```bash
mysql --default-character-set=utf8mb4 -u root -p daoapi < docs/dev-ops/mysql/migrations/migration_20261211_api_key_budgets.sql
```

已有数据库还需在启动新版前执行一次[模型同步迁移](docs/dev-ops/mysql/migrations/migration_20261216_channel_model_sync.sql)。它给 `channels` 增加可空的 `model_sync_state` 列，保存各渠道的检查结果和首次缺失时间。脚本可以重复执行。

```bash
mysql --default-character-set=utf8mb4 -u root -p daoapi < docs/dev-ops/mysql/migrations/migration_20261216_channel_model_sync.sql
```

升级安全审计时，先备份数据库，停止旧实例，然后执行以下两份可重复运行的迁移。第二份脚本只将旧日志中能与现有项目密钥精确匹配的引用改为密钥 ID。旧版明文正文、错误详情与无法关联的密钥引用不会从新版日志接口返回，脚本不会删除原有业务数据。

```bash
mysql --default-character-set=utf8mb4 -u root -p daoapi < docs/dev-ops/mysql/migrations/migration_20261216_audit_events.sql
mysql --default-character-set=utf8mb4 -u root -p daoapi < docs/dev-ops/mysql/migrations/migration_20261216_security_policy.sql
```

旧版项目如需移除 Agent、知识库和 Wiki 历史表，请先备份并审阅 [可选清理脚本](docs/dev-ops/mysql/migrations/migration_20261124_gateway_only.sql)。应用不会自动执行该脚本。

### 2. 配置本机数据库和管理台

在仓库根目录创建 `application-local.yml`。已有该文件时保留现有密码，按需补充配置。下方占位值需换成本机实际配置。

```yaml
spring:
  datasource:
    url: "jdbc:mysql://127.0.0.1:3306/daoapi?useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai"
    username: "数据库用户名"
    password: "数据库密码"

daoapi:
  model-sync:
    enabled: true
    initial-delay-ms: 30000
    interval-ms: 86400000
  admin:
    username: "admin"
    password: "请设置独立的管理员密码"

waliapi:
  probe:
    enabled: false
```

仓库已忽略该文件。管理员密码也可用环境变量 `DAOAPI_ADMIN_PASSWORD` 设置。上述示例启用模型目录同步，关闭独立的定时连通性探测。若启用探测，默认启动约 1 分钟后进行首轮检测，每轮结束 5 分钟后再检测已启用渠道。若不希望自动访问上游，同时将 `daoapi.model-sync.enabled` 和 `waliapi.probe.enabled` 设为 `false`。

### 3. 打包并启动

```bash
mvn clean package -DskipTests
java -jar dao-api-app/target/dao-api-app.jar
```

在另一个终端执行以下检查。

```bash
curl -fsS http://127.0.0.1:8899/health
curl -fsS http://127.0.0.1:8899/v1/models
```

健康接口返回 `"status":"ok"` 表示服务已响应。空库的模型列表应为空。打开 [本机管理台](http://127.0.0.1:8899/login.html)，依次[添加渠道和项目密钥](#管理渠道和密钥)、[发送对话](#发送一条对话)，最后在[请求日志](#排查一次请求)中核对模型、渠道、状态和耗时。

## 接口速查

| 方法与路径 | 用途 |
| --- | --- |
| `GET /health` | 本地或管理入口检查服务存活，私有业务容器使用带密钥的模型目录验证。 |
| `GET /v1/models` | 私有模式必须携带项目密钥。开发模式允许匿名查询，传入密钥时同样校验并过滤授权模型。 |
| `GET /v1/models/accessible` | 查看当前项目密钥可访问的模型。 |
| `POST /v1/chat/completions` | 聊天调用，提供非流式与 SSE 流式入口。 |
| `POST /v1/models/test` | 发起真实模型测试。 |
| `POST /v1/messages` | Anthropic Messages 同步、具名 SSE 事件、工具调用与结果回填。支持原生渠道和 Chat 协议转换。 |
| `POST /v1/completions`、`/v1/responses` | 传统文本补全及 Responses，同步或流式。 |
| `POST /v1/embeddings`、`/v1/images/generations`、`/v1/moderations` | OpenAI 渠道向量、图片生成、内容审核的同步 JSON 请求。 |
| `POST /v1/audio/transcriptions`、`/v1/audio/speech` | 音频文件传输暂未实现，返回 HTTP 501。 |

受保护的接口使用 `Authorization: Bearer <项目密钥>` 或 `x-api-key`。表中列出[网关注册的路由](dao-api-trigger/src/main/java/daoha/top/trigger/http/gateway/GatewayController.java)。实际调用还取决于[渠道协议支持](dao-api-domain/src/main/java/daoha/top/domain/gateway/service/route/ProtocolRoute.java)和上游模型能力。模型同步只更新目录，无法自动增加音频传输或实时 WebSocket 等网关接口。

遇到 `401` 时检查项目密钥，`403` 时检查启用状态、有效期、授权范围和安全策略，`429` 时检查额度与请求速率。遇到 `5xx` 时先按模型和时间查询请求日志，再检查候选渠道和上游状态。

## 技术栈与源码

后端使用 Java 17、Spring Boot 3.4.3、Spring MVC、MyBatis、HikariCP、MySQL 8 和 OkHttp。管理台采用原生 HTML、CSS、JavaScript 与 SVG。

| 模块 | 主要职责 |
| --- | --- |
| [dao-api-app](dao-api-app) | 应用启动、配置装配、MyBatis 映射与管理台静态资源 |
| [dao-api-trigger](dao-api-trigger) | 网关与管理接口、会话校验、项目密钥鉴权 |
| [dao-api-case](dao-api-case) | 请求转发、模型测试、用量统计及管理用例编排 |
| [dao-api-domain](dao-api-domain) | 渠道调度、故障切换、限速、审计和缓存规则 |
| [dao-api-infrastructure](dao-api-infrastructure) | 数据访问、仓储实现与上游 HTTP 适配器 |
| [dao-api-api](dao-api-api) · [dao-api-types](dao-api-types) | 服务契约、传输对象、通用类型与错误定义 |
