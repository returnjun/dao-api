# DaoApi 网关收敛验收

新版绿色控制台的实时指标、桌面与手机实拍和操作回归见[网关概览验收](overview-review.md)。

验证日期：2026-11-24。最终验证实例：http://localhost:8900。

## 改动与原因

原项目将网关与 Agent、RAG 知识库、Wiki 及其 MCP 工具耦合在同一启动装配和管理台中，前端也仍使用旧品牌。仅隐藏菜单无法达到专用网关目标。

此次从 API、case、domain、infrastructure、trigger、Bean 装配、MyBatis 映射、页面与状态、CSS、依赖与初始化 SQL 整条依赖链移除这些功能，共移除 170 个功能源文件；同时删除过时的功能分析文档。完整改动文件见 changed-files.txt，删除功能清单见 removed-features.txt。既有本地配置、用户修改和无关数据库表保持原状。

品牌采用 DaoApi，原创 SVG 将 D 与入口箭头组合；登录页、图标、标题、侧栏、首页、色彩与移动端样式统一更新。导航改为可键盘操作的按钮。

不是隐藏入口或特判路径：被移除的 Controller、服务和持久化映射实际不存在；通用异常处理保留 Spring ErrorResponse 的原始 HTTP 状态，因此所有不存在路径统一返回 404，未知服务器异常返回 500。

## 数据与 API 证据

- database-tables-before.txt 与 database-after.txt：当前 daoapi 数据库原本无 agent_/kb_/wiki_ 表，没有执行删表或生成新备份。保留 2 个渠道、2 个密钥及 327 条既有请求日志。提供显式历史库清理 SQL，不自动执行。
- dashboard-response.json：真实首页接口 code=0000，模型调用后 totalRequests=328、activeChannels=2、activeApiKeys=2。
- live-gateway-response.json：前端发起真实 deepseek-flash 调用，路由成功且落库，statusCode=200，响应 OK，55 tokens，耗时 1039ms。记录数从 327 增至 328。
- api-checks.json：15/15 HTTP 检查通过，包括网关管理接口 200、删除接口及 JS 资源 404、任意未知路径 404、未登录访问 401。

## 前端与回归

- 实际浏览器登录，并逐一打开仪表盘、渠道、模型测试、密钥、日志、安全审计、接入示例。
- DaoApi 品牌与原创图标显示正确，无 Agent、知识库、Wiki 菜单；真实数据与 API 一致。
- daoapi-desktop.jpg、daoapi-dark.jpg、daoapi-mobile.jpg：桌面、深色主题、390px 手机布局；手机菜单另有现场检查，品牌图标不再被菜单按钮遮挡。
- daoapi-live-call.jpg：真实上游返回 OK 的页面证据。
- regression.log：RateLimitServiceTest 7 项通过，0 失败；该测试直接使用真实限流实现，无 mock。其余既有使用仓储桩的测试未运行，以遵守禁止 mock 的要求。
- 所有保留前端 JS 语法检查通过；Maven 3.9.12 clean package 成功。构建不代替上述流程验证。

## 边界

此次真实上游回归覆盖一次非流式 Chat 调用，未声称所有上游模型、流式、图片、音频协议均已逐一回归。当前数据保留原有 67 次历史错误，此次未修改历史数据或供应商配置。
