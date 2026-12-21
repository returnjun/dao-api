# DaoApi 安全验证记录

2026 年 12 月 16 日使用 Java 17、MySQL 8.0.13、Ollama 本地模型 `llama2:7b` 与 Chrome 验证。应用监听 `127.0.0.1:8916`，采用新建的空库、临时管理员密码和临时密钥。测试关闭了渠道探测和自动同步，没有向业务渠道发送对话。截图中的请求、策略和计数来自隔离实例。

## 代码入口

| 路径 | 负责的工作 |
| --- | --- |
| [SecurityPolicyService](../dao-api-case/src/main/java/daoha/top/cases/security/SecurityPolicyService.java) 和 [SecurityServiceCase](../dao-api-case/src/main/java/daoha/top/cases/security/SecurityServiceCase.java) | 首次配置、持久化、并发版本检查、规则管理、留存期 |
| [扫描器](../dao-api-domain/src/main/java/daoha/top/domain/security/service/scanner) 和 [规则校验](../dao-api-domain/src/main/java/daoha/top/domain/security/service/SecurityRuleValidator.java) | 规则定义、JSON 字段扫描和实际替换、证据掩码 |
| [ProxyServiceCase](../dao-api-case/src/main/java/daoha/top/cases/gateway/ProxyServiceCase.java) 和 [GatewayAudit](../dao-api-case/src/main/java/daoha/top/cases/security/GatewayAudit.java) | 请求入站、上游及缓存响应、流式文本审计 |
| [RequestJournal](../dao-api-case/src/main/java/daoha/top/cases/security/RequestJournal.java) 和 [日志映射](../dao-api-app/src/main/resources/mybatis/mapper/log_mapper.xml) | 日志与风险明细原子提交、旧数据读保护、按追踪 ID 搜索 |
| [访问过滤器](../dao-api-trigger/src/main/java/daoha/top/trigger/filter) 和 [管理接口](../dao-api-trigger/src/main/java/daoha/top/trigger/http/admin) | 认证、登录限流、单密钥并发、请求体上限、审计事件 |
| [ChannelSecretCipher](../dao-api-infrastructure/src/main/java/daoha/top/infrastructure/adapter/repository/ChannelSecretCipher.java) 和 [ChannelRepository](../dao-api-infrastructure/src/main/java/daoha/top/infrastructure/adapter/repository/ChannelRepository.java) | 渠道凭据及扩展配置的可选加密 |
| [管理台页面](../dao-api-app/src/main/resources/static/js/pages) | 安全审计、日志、密钥、渠道页面 |
| [安全策略迁移](dev-ops/mysql/migrations/migration_20261216_security_policy.sql) 和 [管理事件迁移](dev-ops/mysql/migrations/migration_20261216_audit_events.sql) | 旧库升级，新库直接使用 [初始化脚本](dev-ops/mysql/sql/waliapi.sql) 及 README 中两份扩展脚本 |

旧实现中，控制台规则、转发执行和请求日志各自处理安全状态。新版使用同一份策略快照处理同一请求的各阶段，通过同一个服务端追踪 ID 关联元数据、规则命中和管理事件。上游转发脱敏与调试日志脱敏各自执行，关闭转发脱敏不会自动允许日志记录敏感数据。

## 定向回归

以下 8 个测试类共运行 45 项，失败、错误和跳过均为 0。这里的数量仅包含列出的测试类。另行启动可执行 JAR 验证了应用流程。

```bash
mvn -Dtest=GatewayAuditTest,SecurityScannerTest,AuditPolicyTest,ChannelSecretCipherTest,ModelCatalogPolicyTest,ModelPriceTest,ModelCatalogPortTest,OpenAIAdaptorTest -Dsurefire.failIfNoSpecifiedTests=false package
```

| 验证场景 | 实测结果 |
| --- | --- |
| 从零初始化、重复运行升级脚本 | 12 张表，首次启动注册 68 条内置规则，重启后保留管理员保存的策略及自定义规则 |
| 未登录、游客、跨站请求读取审计 | 分别返回 401、403、403。跨站查询公开模型列表返回 200 |
| 项目密钥和有效期 | 原值查询授权模型 200，改变大小写后 401，已过期的日期型密钥 403 |
| 体积与并发 | 测试值设为 65,536 字节，定长及分块超限均为 413。测试并发上限设为 1，同密钥两次并发分别为 200、429，随后仍可调用 |
| 请求阻断 | 同步和流式入口均返回 403。以响应头中的追踪 ID 联查请求、风险和事件得到 1 条记录，渠道为空，风险证据为 `[REDACTED]` |
| 仅审计、脱敏、告警 | 仅审计返回真实模型的 200，数据库请求和响应正文为空。脱敏模式下详情只出现掩码，列表无正文。流式告警收到 200 及结束帧 |
| 缓存安全 | 显式开启后同一密钥第二次命中，另一密钥未命中，缓存中请求正文非空行数为 0。新增响应阻断规则后，上游返回和缓存命中均被阻断 |
| 密钥与历史数据 | 新建渠道使用加密存储，列表和详情无原密钥，编辑留空保留加密值。旧日志的密钥引用、正文和错误详情不可从接口读取，迁移保留关联及正文 |
| 留存 | 测试库中人为调早一条真实请求的时间，详情立刻停止返回过期正文，清理任务将正文置空并保留元数据 |
| 浏览器 | 保存全局策略，按追踪 ID 查询到一行并展开掩码证据。点击复制后剪贴板与临时项目密钥相符，列表保持遮挡。新增自定义规则后下一次调用为 403，重启后仍为 403 |

在浏览器新增最后一条规则之前，MySQL 按动作分组得到 4 条阻断、2 条脱敏、1 条告警和 1 条放行。管理接口 `GET /api/v1/security/summary` 同一时点返回如下数据。浏览器随后读取日志或修改配置会继续生成管理事件。

```json
{"total":8,"high":7,"blocked":4,"redacted":2,"warned":1,"events":51,"failedWrites":0}
```

[策略和发现](images/security-policy.png) · [管理事件](images/security-events.png) · [关联请求日志](images/security-log.png)

测试未覆盖多节点一致性、长时间压力、所有上游协议或外部服务商的真实凭据。SSE 输出已发出的内容无法撤回。启用自定义规则前，应先用业务样本检查误报。
