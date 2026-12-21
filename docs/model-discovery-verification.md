# 渠道模型发现与智能测试

2026-12-18 使用本机回环端口 `18942`、独立的 MySQL 测试库和已配置的真实上游做验收。临时进程关闭了定时任务，手动触发目录同步和探活。测试不向原有业务库增删渠道，不修改项目密钥的权限和预算。

## 添加渠道

1. 用管理员身份进入「渠道管理 → 添加渠道」。核对地址后填写供应商密钥，点「检测模型」。向导只会读取模型列表。目录可能是供应商公开的完整清单，读到模型名不保证账户有推理权限。
2. 在第二步筛选类型或搜索模型名。默认全选，「全选当前」只影响筛选范围，「清空选择」作用于完整目录。用「只看已选」核对后保存。未勾选的模型会保留在该渠道的排除清单中。
3. 选择「保存并前往测试」可直接打开该渠道。按需确认批量测试，或手动指定单个模型的测试方式。新建渠道保存后按启用状态参与路由，生产环境请先核对允许使用它的项目范围和优先级。
4. 健康探测对通过检测导入的渠道只读取目录。每日同步会追加符合条件的全新模型，跳过已排除的 ID。若要固定清单，关闭每日同步。想重新发现已排除的模型时，在「编辑」中取消原有排除并同步。原有手动配置渠道保留各自的探活设置。

![填写渠道连接信息](images/catalog-connect.png)

![从真实目录复核已选模型](images/catalog-select.png)

[查看手机尺寸截图](images/catalog-mobile.png)

## 为什么需要拆分发现和测试

原有保存接口只写入用户输入的清单。空清单表示通配，因此定时任务会跳过。测试页又把同一个接口用于整批模型，可能把协议不匹配误判成模型不可用。

新增的发现接口和每日同步共享目录解析、分页完整性校验与去重机制。勾选结果与原始目录的差集存入已有渠道配置 `modelSyncExcluded`。同步合并时，在完整目录的交集中扣除该差集，保留现有多密钥和连续缺失 30 天的条件。预览时没有渠道 ID，不能借用已存凭据。

模型预览和测试共用同一套能力推断。按渠道测试时由服务端再次解析实际模型和别名，自动模式跳过不支持的类型。测试按协议检查响应结构，包括助手文本、向量数值、审核结果等。渠道健康、上游目录、历史测试和业务密钥授权分别判断。管理员能直接测试的上游协议仍可能缺少面向业务的转发入口。

## 管理接口及内网配置

| 管理员接口 | 行为 |
| --- | --- |
| `POST /api/v1/channels/discover-models` | 以 JSON 提交 `type`、`baseUrl`、`apiKey`。成功数据包含实际根地址、模型清单及按 ID 索引的 `capabilities`。 |
| `POST /api/v1/channels` | 保存时用 `discoveredModels` 传完整目录、`models` 传非空选择。直接调用原有手工创建 API 时可省略 `discoveredModels`。 |
| `GET /api/v1/model-tests/channels` | 每个渠道返回 `capabilities` 与 `latestTests`，历史结果从请求及渠道尝试日志中读取。 |
| `POST /api/v1/model-tests/channels/{id}` | 提交 `model` 和 `type`。自动测试使用 `auto`，应同时检查外层 `code`、`data.success` 和实际 `data.statusCode`。 |
| `POST /api/v1/channels/{id}/sync-models` | 重新读取目录，按排除项和原有同步策略更新。 |

预览默认允许公网 HTTPS 和本机标准端口的 Ollama。允许特定内网服务时，在网关进程配置 `DAOAPI_CATALOG_ALLOWED_ORIGINS`，例如 `http://ollama:11434,http://internal-api:8080`。按协议、主机和端口精确匹配，不填写路径。只登记受信任的服务。容器内的 localhost 指向该容器自身。预览不跟随重定向，禁止把凭据放在地址的用户信息、查询串或片段里。

## 实际验收

- OpenAI 官方目录返回 94 个模型，其中 52 个有自动测试建议。DeepSeek 官方目录返回 2 个模型。预览后渠道表、请求日志表均为 0 行，管理审计记录了 `CHANNEL_DISCOVER`。
- 匿名请求返回 401，游客返回 403。掩码密钥、错误类型、受限地址、携带用户信息的地址被拒绝。提交空选项和目录外的模型均返回业务码 `0002`，没有新增渠道。
- 浏览器筛选出 3 个向量模型，清空后跨多次搜索勾选 8 个模型。保存接口返回 8 个已选、86 个排除，以及 `probeMode=models`。隔离库中 `JSON_LENGTH(models)=8`。测试进程已配置临时主密钥，凭据和配置列均以密文保存。
- 探活成功。再次同步返回 `success=true, added=0, removed=0, total=8`。同名新渠道开始时未继承旧渠道的测试结果。图片、搜索、音频和实时测试提交 `auto` 时均返回 422。提交未配置模型返回 404。
- 最终构建中，筛选后批量确认显示 1 项。清除筛选后显示测试 4 项、跳过 4 项。取消图片单项确认未发出生成请求。批量执行的四条实际请求均有上游请求 ID，页面刷新后仍显示通过 4、失败 0。浏览器无脚本异常。

| Trace ID 前缀 | 模型 | 实际测试协议 | 上游状态 | 耗时 | 日志 Token |
| --- | --- | --- | --- | --- | --- |
| `b86b6e02` | text-embedding-3-small | embeddings | 200 | 1155 ms | 1 |
| `21a53ab4` | omni-moderation-latest | moderation | 200 | 1273 ms | 0 |
| `f2135bc4` | gpt-6-luna | responses | 200 | 1275 ms | 28 |
| `7df8f12c` | gpt-4o-mini | chat | 200 | 2098 ms | 14 |

![刷新后记录的协议、响应时间和最近测试结果](images/catalog-tests.png)

同一组四项在开发验收和最终打包验收中各执行了一次。没有逐个推理测试全部 94 个模型，没有生成付费图片或调用搜索。本文保存的是验收时的结果，测试库中的记录不属于业务库。

### 改动文件

| 模块 | 文件 |
| --- | --- |
| API 与数据结构 | `IModelSyncService.java`、`ChannelDTO.java`、`ModelCapabilityDTO.java`、`ModelDiscoveryDTO.java`、`ModelDiscoveryRequest.java`、`ModelTestChannelDTO.java`、`TestModelResultDTO.java` |
| 管理入口 | `ChannelController.java`、`GatewayRequestGuard.java`、`AuditOperations.java` |
| 用例 | `ChannelModelCapabilities.java`、`ModelSyncServiceCase.java`、`ChannelServiceCase.java`、`ProxyServiceCase.java` |
| 领域 | `IModelCatalogPort.java`、`ModelCatalogPolicy.java`、`ModelCapability.java`、`ModelTestTypeVO.java`、`IStatsRepository.java`、`ChannelModelTestSample.java` |
| 上游适配和记录 | `CatalogPreviewTarget.java`、`ModelCatalogPort.java`、`ModelCatalogReader.java`、`ModelTestResult.java`、`BaseHttpAdaptor.java`、`ClaudeAdaptor.java`、`DeepSeekAdaptor.java`、`GeminiAdaptor.java`、`OpenAIAdaptor.java`、`StatsRepository.java`、`ILogDao.java`、`log_mapper.xml` |
| 管理台 | `index.html`、`helpers.js`、`state.js`、`channel-discovery.js`、`channels.js`、`models.js`、`security.js`、`channel-discovery.css`、`model-tests.css` |
| 回归测试 | `ModelSelectionTest.java`、`ModelCapabilityTest.java`、`CatalogPreviewTargetTest.java`、`ModelTestAdaptorTest.java` |
| 文档 | `README.md`、本文、`images/catalog-connect.png`、`images/catalog-select.png`、`images/catalog-mobile.png`、`images/catalog-tests.png` |

定向 Maven 测试 26 个类共 130 项，失败、错误、跳过均为 0。所有修改的 JavaScript 文件通过 Node 语法检查。本次无需新增数据库表或执行迁移。
