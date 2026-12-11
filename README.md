<p align="center">
  <img src="dao-api-app/src/main/resources/static/favicon.svg" width="72" height="72" alt="DaoApi 路由图标">
</p>

<h1 align="center">DaoApi</h1>

<p align="center"><strong>统一接入大模型，按项目管理密钥与用量。</strong></p>

<p align="center">
  <a href="#本地部署">本地部署</a> ·
  <a href="#接入已有网关">接入已有网关</a> ·
  <a href="docs/gateway-integration.md">代码示例</a><br>
  <a href="#管理渠道和密钥">渠道与密钥</a> ·
  <a href="#测试与游客目录">测试与游客目录</a> ·
  <a href="#排查一次请求">日志排查</a>
</p>

![DaoApi 管理台，展示累计请求、Token 用量、响应耗时、启用渠道、成功率与模型调用排行](docs/images/overview.jpg)

一个业务项目只需保存 **DaoApi 地址、项目密钥和模型 ID**。管理员在网关集中维护供应商密钥，按模型分配流量，必要时切换上游。只想了解模型可用情况的同事，可以免密进入游客目录。

上图来自本地实例的 **1,221 条历史记录**，其中 585 条为对话、636 条为模型测试。网关共记录 902,632 个 Token，1,059 次返回 HTTP 2xx，累计成功率为 86.7%。这些数值包含失败测试，不能用于推算并发容量或线上可用率。

> 截图中的渠道和项目已改用编号，上游地址、密钥、请求正文及客户端信息已隐去。实拍实例使用 `8900` 端口，下文使用默认端口 `8899`。

## 接入已有网关

已有网关时，先向管理员领取一把项目密钥。使用支持 OpenAI Chat Completions 的客户端，按下表配置。

| 客户端配置 | 本机示例 | 如何确认 |
| --- | --- | --- |
| Base URL | `http://127.0.0.1:8899/v1` | 在管理台侧栏点「复制地址」。跨机器访问时换成客户端能访问的网关地址。 |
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

从返回的 `data[].id` 取模型 ID。**公开目录和项目权限可能不同**。例如，实拍实例的 `GET /v1/models` 返回 79 个模型，限制到 `deepseek-flash` 的项目密钥查询 `GET /v1/models/accessible` 时只返回这一个。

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

「接入示例」提供 OpenAI Chat、OpenAI Responses 和 Anthropic Messages 三种协议的示例，可切换 cURL、JavaScript、TypeScript 和 Java。左侧选择项目密钥和模型后，可以直接发送测试。

![接入示例页，左侧选择项目和模型，右侧切换协议和语言](docs/images/integration.jpg)

</details>

使用 PowerShell、Java、Python 或容器部署的项目，请看 [完整接入指南](docs/gateway-integration.md)。如果客户端要求完整 Endpoint，填 `http://127.0.0.1:8899/v1/chat/completions`，避免重复拼接 `/v1`。

## 管理渠道和密钥

### 为同一个模型配置多条线路

进入「渠道管理 → 添加渠道」，填写渠道类型、上游 Base URL、供应商密钥和模型列表。多个模型用英文逗号分隔。OpenAI 兼容渠道的地址通常填到 `/v1`，适配器会拼接 `/chat/completions`。

![三条已启用的渠道，列表展示渠道类型、支持的模型、优先级、权重和操作入口](docs/images/channels.jpg)

| 你想达到的效果 | 配置和实际行为 |
| --- | --- |
| 主渠道优先，备用渠道兜底 | 让两个渠道提供同一模型或对应别名。网关先筛出密钥有权使用的候选渠道，优先尝试优先级数值更大的渠道。 |
| 同级渠道分摊请求 | 将优先级设为相同，再按权重随机选择。权重影响被选中的概率，短时间内的请求数可能有波动。 |
| 上游故障时切换 | 非流式请求遇到网络异常或上游 5xx 时可尝试下一候选渠道，4xx 直接返回。流式请求只在首个数据块发出前允许切换。 |
| 让业务侧保持固定模型名 | 通过渠道的模型映射配置别名。管理员可在请求日志对照客户端模型名和实际上游模型名。 |

### 给每个项目单独发放密钥

在「API 密钥 → 添加密钥」中按项目命名，设置额度，点「确认」保存。额度填 `0` 表示不限额。新增弹窗和列表都提供「复制」按钮，密钥保持遮挡时也能一键复制完整值。项目下线时可单独停用对应密钥，其他项目无需更换配置。

![项目密钥列表，密钥掩码旁提供复制和显示按钮](docs/images/project-keys.jpg)

管理接口还支持按密钥设置模型范围、渠道范围、有效期和每分钟请求速率。[密钥字段定义](dao-api-api/src/main/java/daoha/top/api/dto/ApiKeyDTO.java) 中的 `rateLimit` 按**单个网关实例**生效。部署多个副本时，各实例独立计数。

## 测试与游客目录

### 管理员按渠道测试

在「模型测试」里先选渠道，再按模型能力选择对话、Responses 对话、向量嵌入、重排或图片生成。图中选中了「向量嵌入」，可以点击 `text-embedding-3-small` 所在行的「测试」，单独验证这个模型。

![模型测试页，已选择渠道 03 和向量嵌入测试方式](docs/images/model-tests.jpg)

「测试全部」会按当前方式测试整个渠道，最多同时发出 4 个请求。同一渠道混有对话、向量和图片模型时，建议按类型分别测试，避免因协议不匹配而误判。测试会实际访问上游，可能产生费用。

管理台这张表展示当前页面发起的测试，重新打开时可能显示「未测试」。要查上一次保存的结果，可以打开游客目录或按模型检索请求日志。

### 游客免密查结果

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

| 指标 | 统计范围 |
| --- | --- |
| 累计请求、Token 用量、平均响应耗时、请求成功率 | 全部入库记录。成功率按 HTTP 2xx 计算，平均耗时按有计时的记录计算。 |
| P95 和模型调用排行 | 取最近 50 条记录。P95 只使用其中有耗时的样本，约 95% 的样本耗时不超过这个值。 |
| 请求分析 | 按入库顺序展示最近 7 次请求，每根柱子对应一次请求。 |

<details>
<summary>查看安全审计与自定义规则</summary>

「安全审计」集中展示规则和安全发现。添加自定义规则时可以填写名称、规则类型、匹配模式和严重度。排查请求时，结合日志中的风险等级和安全动作判断处理结果。实际扫描范围以服务端配置为准。

<p align="center"><img src="docs/images/audit-rule.jpg" width="470" alt="安全审计中的添加自定义规则窗口"></p>

</details>

## 本地部署

准备 JDK 17、Maven 3.6.3 或更高版本、MySQL 8 和 MySQL 命令行客户端。以下命令从仓库根目录执行，Windows 可用 Git Bash。管理台随 Spring Boot 一起打包，无需单独构建前端。

### 1. 初始化新库

**仅用于全新安装。** 已有 DaoApi 数据库时跳过本步。原始 `waliapi.sql` 含清表语句和历史数据，下面只抽取 6 张基础表的建表语句，再补齐限流字段和 3 张扩展表。

```bash
sql=docs/dev-ops/mysql/sql
(
  echo 'CREATE DATABASE daoapi CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;'
  echo 'USE daoapi;'
  sed -n '/^CREATE TABLE /,/^) ENGINE=/p' "$sql/waliapi.sql"
  cat "$sql/migration_20261002_ratelimit.sql" "$sql/migration_20261002_parity.sql"
  echo 'SHOW TABLES;'
) | mysql --default-character-set=utf8mb4 -u root -p
```

成功后应看到 10 张表。应用使用的数据库账号需要对 `daoapi` 库有读写权限。

已有数据库升级美元预算时，在重新启动 DaoApi 前执行 [预算迁移](docs/dev-ops/mysql/migrations/migration_20261211_api_key_budgets.sql)。

```bash
mysql --default-character-set=utf8mb4 -u root -p daoapi < docs/dev-ops/mysql/migrations/migration_20261211_api_key_budgets.sql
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
  admin:
    username: "admin"
    password: "请设置独立的管理员密码"

waliapi:
  probe:
    enabled: false
```

仓库已忽略该文件。管理员密码也可用环境变量 `DAOAPI_ADMIN_PASSWORD` 设置。上述示例关闭了定时探测，避免初次配置时自动访问上游。若启用探测，默认启动约 1 分钟后进行首轮检测，每轮结束 5 分钟后再检测已启用渠道。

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
| `GET /health` | 服务存活检查，免密钥。 |
| `GET /v1/models` | 查看启用渠道的模型和别名，免密钥。 |
| `GET /v1/models/accessible` | 查看当前项目密钥可访问的模型。 |
| `POST /v1/chat/completions` | 聊天调用，提供非流式与 SSE 流式入口。 |
| `POST /v1/models/test` | 发起真实模型测试。 |
| `POST /v1/completions`、`/v1/responses`、`/v1/messages` | 文本补全、Responses 与 Messages 协议入口。 |
| `POST /v1/embeddings`、`/v1/images/generations` | 向量与图片生成入口。 |
| `POST /v1/audio/transcriptions`、`/v1/audio/speech` | 语音转写与合成入口。 |

受保护的接口使用 `Authorization: Bearer <项目密钥>` 或 `x-api-key`。表中列出的是 [网关注册的路由](dao-api-trigger/src/main/java/daoha/top/trigger/http/gateway/GatewayController.java)。实际转发取决于[渠道适配器](dao-api-infrastructure/src/main/java/daoha/top/infrastructure/adapter/port)与上游。当前 OpenAI 适配器的普通转发默认拼接 `/chat/completions`，其他协议、文件上传和二进制音频需要按渠道单独验证。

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
