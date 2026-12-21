# 单机私有网关验收记录

2026 年 12 月 16 日，Windows Docker Desktop 的 Linux 容器引擎 29.4.0、Compose 5.1.2、Java 17、真实 MySQL、Nginx、Ollama 和 Chrome。使用独立的 Compose 项目、临时凭据、全新数据卷和本地模型。管理台绑定 `127.0.0.1:18916` 以避开已有开发端口。没有使用业务密钥或付费模型。下列记录与[本机开发模式的安全测试](security-verification.md)分开计数。

## 问题与修改

| 发现 | 修改位置和处理原则 |
| --- | --- |
| 部署入口曾共享宿主端口，管理、业务和游客可见范围不适合单机私有服务 | [Compose](dev-ops/docker-compose-app.yml) 将数据库、业务和管理分网，旧环境入口统一引用。仅[管理代理](dev-ops/app/console.conf)发布回环端口。[镜像](../dao-api-app/Dockerfile)默认以低权限用户运行生产配置 |
| 项目密钥只能证明持有凭据，不能证明请求来自指定容器 | [DeploymentAccess](../dao-api-trigger/src/main/java/daoha/top/trigger/auth/DeploymentAccess.java) 统一校验直连地址和关键配置。[PrivateNetworkFilter](../dao-api-trigger/src/main/java/daoha/top/trigger/filter/PrivateNetworkFilter.java) 在读取请求体前检查，再由 [ConsoleAccess](../dao-api-trigger/src/main/java/daoha/top/trigger/auth/ConsoleAccess.java) 按实际控制器复核 |
| 模型目录曾具备免密入口，浏览器与业务共用地址 | [ApiKeyAuthFilter](../dao-api-trigger/src/main/java/daoha/top/trigger/filter/ApiKeyAuthFilter.java) 与 [GatewayController](../dao-api-trigger/src/main/java/daoha/top/trigger/http/gateway/GatewayController.java) 在生产模式对两份目录执行同一授权。登录页和[接入示例](../dao-api-app/src/main/resources/static/js/pages/usage.js)读取实际部署模式 |
| 授权、缓存、价格和异常路径需要采用相同的检查顺序 | [ProxyServiceCase](../dao-api-case/src/main/java/daoha/top/cases/gateway/ProxyServiceCase.java)、[缓存](../dao-api-case/src/main/java/daoha/top/cases/cache/SemanticCacheServiceCase.java)、[计费](../dao-api-domain/src/main/java/daoha/top/domain/gateway/service/billing/) 在返回缓存前检查有效授权和预算计价，缓存响应也执行响应审计 |
| 流式分片和调试正文可能造成审计遗漏或超期展示 | [GatewayAudit](../dao-api-case/src/main/java/daoha/top/cases/security/GatewayAudit.java)、[StreamAuditBuffer](../dao-api-case/src/main/java/daoha/top/cases/security/StreamAuditBuffer.java) 与[日志查询](../dao-api-app/src/main/resources/mybatis/mapper/log_mapper.xml)统一处理流式审计、脱敏和读取期限 |
| 默认凭据和数据库权限需要单独管理 | [初始化脚本](dev-ops/app/init-secrets.sh)、[生产配置](../dao-api-app/src/main/resources/application-prod.yml)和[数据库权限](dev-ops/mysql/sql/private_grants.sql)使用独立机密和按表授权，审计两表仅可插入与查询 |

## 实测结果

第一轮在独立测试栈使用 `llama2:7b`，显式授权两个来源，调低并发和体积阈值以触发边界，开启缓存并关闭后台探测与同步。第二轮重新初始化空卷，使用仓库默认生产策略和 `smollm2:135m`，实际 MySQL 版本为 8.4.13。只覆盖测试项目名、镜像标签、机密路径和管理端口。两轮都通过真实容器发出 HTTP 请求。

| 条件 | 观测结果 |
| --- | --- |
| 查看实际 Docker 端口映射 | 网关、MySQL 均无宿主机端口。管理台仅 `127.0.0.1:18916` |
| 授权容器携带项目密钥访问两个模型目录 | 200，返回范围仅为获准的一个模型 |
| 授权容器缺少密钥访问两个目录或对话，或大小写不匹配 | 401 |
| 非白名单容器带有效测试密钥 | 403。默认部署自动分配到 `10.246.89.129`，该来源也返回 403 |
| 另一个独立内部网络中的客户端 | 无法建立连接，curl 退出码 28 |
| 业务容器访问管理接口、登录页，或管理台访问业务目录 | 403 |
| 游客登录、游客页面、游客目录、跨源请求 | 403。未登录查看安全设置返回 401 |
| 普通及流式调用未授权模型，或命中请求阻断规则 | 403，阻断日志未关联上游渠道 |
| 体积限制调为 65,536 字节，并发限制调为 1 | 过大请求 413。同一密钥的并发请求分别为 200 和 429 |
| 普通请求、真实流式响应与用量登记 | 200。首轮 SSE 收到 `[DONE]`，上游用量与日志均为 48 Token |
| 切换项目、停用渠道、重新设置拦截规则 | 另一密钥未复用缓存。停用后返回 403。缓存、直连响应重新命中阻断都为 403 |
| 启用美元预算 | 缺价 403，预算不足 429。一次真实 35 Token 调用按测试单价记账 0.000039 美元 |
| 调试正文隐私及到期 | 脱敏处显示 `[REDACTED]`。关闭后不可读。将独立测试记录时间调整至 40 天前，查询隐藏，后台清理正文 |
| 依次缺少渠道主密钥、管理密码、业务来源列表 | 三个独立生产进程分别退出，退出码均为 1。重复初始化未覆盖主密钥 |
| 重启和重新构建 | 保留密钥、渠道、策略和审计。最终镜像真实推理 200，规则阻断 403 |

## 数据证据

首轮阻断请求通过同一条 32 位追踪 ID 关联 `request_logs`、`security_findings` 和 `audit_events`，同时满足未选渠道、请求正文为空、证据已脱敏和事件拒绝的记录为 1 条。安全汇总与表内分组一致。

```json
{"total":8,"high":7,"blocked":4,"redacted":2,"warned":1,"events":76,"failedWrites":0}
```

第二轮全新库共 12 张表。初始策略为仅审计，默认不存正文，同样的两个请求均没有命中缓存。切换阻断策略并重建服务后，再次核对了以下数据。审计页面截图拍在最后两次请求之前，事件数会随管理操作增加。

| 核对项 | 最终结果 |
| --- | --- |
| 请求日志总数、非空请求正文数、非空响应正文数 | 6、0、0 |
| 含加密前缀的上游渠道凭据数 | 1，共 1 条 |
| 安全发现、已阻断、管理事件、审计写入失败数 | 2、2、22、0 |
| 应用用户对 `audit_events` 和 `security_findings` 的表权限 | 均为 `INSERT, SELECT` |

## 浏览器验收

Chrome 实际登录后检查了项目密钥默认遮挡和复制结果、接入地址、示例换行与审计列表。该流程浏览器直连 `/v1/` 请求为 0，页面脚本报错为 0。

![生产登录页关闭游客入口](images/private-login.png)

![业务容器接入地址和环境变量示例](images/private-usage.png)

![阻断策略和管理审计中的来源拒绝记录](images/private-security.png)

## 回归与复核范围

本轮定向 JUnit 用例共 62 项，领域层 25、应用用例层 13、基础设施层 14、入口层 10，失败、错误和跳过均为 0。应用模块默认跳过 Maven 测试，全流程另行运行打包后的真实服务。三份 Compose 文件校验及五份 Shell 脚本语法校验通过。在第二轮实际执行启动和[隔离脚本](dev-ops/app/check-isolation.sh)，管理健康检查 200、未登录安全设置 401、游客和管理入口模型目录 403、非白名单临时容器 403。测试容器、凭据、网络、数据卷与项目镜像已清理。

在目标服务器按[私有部署指南](private-deployment.md)再做验收。隔离脚本只覆盖部署边界，真实业务还需从指定容器核对模型、计费和审计。此次未连接目标服务器，未验证其公网路由、安全组、IPv6、其他代理或已有容器。未对全部厂商协议或极限负载做验证。已发出的 SSE 响应只能审计，无法撤回。审计表写权限收窄不防数据库管理员篡改，也不保证日志写入永远成功。
