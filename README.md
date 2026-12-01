# DaoApi

专注于多协议模型接入的 API 网关。支持渠道调度、故障切换、API 密钥、模型测试、请求日志、安全审计和调用统计。

## 启动

需要 Java 17+、Maven 3.6.3+ 和 MySQL。数据库连接配置位于 `dao-api-app/src/main/resources/application-dev.yml`，本地密码放在根目录 `application-local.yml`，请勿提交。

执行 `mvn clean package -DskipTests` 后运行 `java -jar dao-api-app/target/dao-api-app.jar`，访问 http://localhost:8899。

## 游客访问

打开登录页，直接点击「以游客身份查看」即可进入模型目录。可按名称搜索已启用渠道提供的模型和别名，查看每个模型最近一次测试的时间、耗时和结果。失败会标明「失败」，没有历史记录的模型显示「未测试」。浏览目录只读取已有记录。

游客会话仅享有目录浏览权限。密钥、渠道配置、请求日志、模型调用和发起测试均受服务端鉴权保护。点击「退出游客模式」即可返回登录页，管理员照常使用原账号登录。

本机管理员密码保存在根目录私有配置 `application-local.yml` 的 `daoapi.admin.password` 中。其他部署也可通过环境变量 `DAOAPI_ADMIN_PASSWORD` 设置管理员密码。

## 其他项目接入

在业务项目中选择 OpenAI 兼容的 Chat Completions，填写网关 Base URL、DaoApi 签发的 API Key 和可用的聊天模型。本机开发的 Base URL 为 `http://127.0.0.1:8899/v1`。[接入指南与 Java、Python 示例](docs/gateway-integration.md)

## 范围

管理台统一使用 DaoApi 品牌及原创 SVG 路由图标，提供浅色、深色和移动端布局。Agent、RAG 知识库、Wiki 及其专用 MCP 工具已从源代码移除。数据库历史内容清理脚本位于 `docs/dev-ops/mysql/migrations/migration_20261124_gateway_only.sql`，执行前请备份；该脚本不会由应用自动运行。当前本地 daoapi 数据库已核对，不存在这些历史功能表。
