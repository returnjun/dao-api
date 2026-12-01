# DaoApi 游客模式验收

2026 年 11 月 27 日在本机 8899 端口运行打包后的 DaoApi，连接现有 MySQL 数据库 `daoapi`。验证实例只监听本机地址，后台自动探测已关闭。

## 身份与数据来源

旧登录只区分已登录和未登录，登录页还提供管理员凭据。管理台测试页从当前浏览器内存读取刚执行的结果，新访客无法借此查看历史耗时。

现在由服务器会话记录管理员或游客身份，切换身份和退出都会使旧会话失效。管理接口默认要求管理员。游客有独立的只读目录接口，直接访问密钥、渠道导出、配置、测试及推理接口时也会被拒绝。管理员保留原密码，密码由本机私有配置提供。曾获知原密码的人仍可使用它登录管理员账号。

目录复用网关调度器的模型清单，包含已启用渠道配置的模型和别名。一次只读事务读取目录与测试记录。对每个公开模型名，取启用渠道上最后写入的 `model_test` 记录，成功和失败都计入。返回字段仅有模型名、测试时间、耗时及结果。没有测试记录时返回 `lastTest: null`，页面显示「未测试」。

## 数据库与页面对照

独立查询 3 个启用渠道和 494 条历史测试，按模型重新计算最新一条，逐项比对接口内的模型名、顺序、时间、耗时和结果。79 个模型全部相符，其中最近一次成功 58 个，失败 21 个。该库的 79 个模型均有历史记录。两次对照之间进行了游客浏览、搜索和退出，历史测试数均为 494。[数据库对照](guest-models.json)

| 模型 | 最近测试时间 | 数据库耗时 | 游客页实测 |
| --- | --- | ---: | --- |
| `deepseek-v4-pro` | 2026-11-26 16:48:57 | 2342 ms | 2,342 ms，成功 |
| `wan2.6-i2v-flash` | 2026-11-25 15:16:08 | 2564 ms | 2,564 ms，失败 |

浏览器实际从空白登录框进入，列表共 79 行。按模型名搜索会缩小结果，无匹配时给出提示。手机宽度 390 像素时，内容宽度与可视区域一致。退出后回到登录页，在第二个标签页退出也会让第一个标签页同步返回登录。最终浏览器复查未记录脚本错误。[登录页实拍](guest-login.jpg) · [桌面实拍](guest-desktop.jpg) · [手机实拍](guest-mobile.jpg)

## 接口与回归

| 实际请求 | 验证结果 |
| --- | --- |
| 未登录访问游客目录接口 | 401 |
| 免密进入，读取游客目录 | 200，返回 79 个模型。响应字段逐项核验 |
| 游客直接打开管理台首页 | 302，跳转到游客目录 |
| 游客读取 API Key、渠道及其导出、日志或安全设置 | 403，响应数据为空 |
| 游客修改密钥、创建渠道、发起测试或调用聊天接口 | 403，请求在业务处理前被拒绝 |
| 游客退出后再次用旧会话访问目录 | 401 |
| 游客改用原管理员密码登录 | 管理台返回 200，旧游客会话返回 401 |
| 管理员切换成游客 | 原管理会话返回 401，新游客请求密钥返回 403 |

37 项游客与身份切换 HTTP 检查、15 项原有网关管理与路由回归、7 项限流实现测试均通过。16 个前端脚本通过语法检查。游客验证读取现有数据，没有向上游发起新推理。[游客接口原始记录](guest-http.json) · [网关回归记录](guest-admin-regression.json)

在项目根目录运行 `node docs/verification/check-guest.cjs` 可复验游客接口，设置 `DAOAPI_ADMIN_PASSWORD` 后还会验证管理员身份切换。运行 `node docs/verification/check-guest-db.cjs` 可独立核对本机数据库，使用本地 MySQL 客户端登录配置，也可通过 `MYSQL_BIN`、`MYSQL_USER`、`MYSQL_DATABASE` 与 `MYSQL_PWD` 指定本机连接。

## 本次改动文件

| 部分 | 文件 |
| --- | --- |
| 登录与游客前端 | `static/login.html`、`static/guest.html`、`static/index.html`、`static/css/login.css`、`static/css/guest.css`、`static/js/login.js`、`static/js/guest.js`、`static/js/session.js`、`static/js/helpers.js` |
| 会话与接口权限 | `ConsoleSession.java`、`ConsoleAccess.java`、`LoginController.java`、`GuestCatalogController.java`、`ApiKeyAuthFilter.java`、`ModelTestController.java`。移除被统一鉴权替代的 `LoginAuthFilter.java` |
| 目录与测试记录 | `GuestModelDTO.java`、`IDashboardService.java`、`DashboardServiceCase.java`、`dao-api-case/pom.xml`、`IChannelRepository.java`、`Dispatcher.java`、`IStatsRepository.java`、`ModelTestSample.java` |
| 数据读取 | `ChannelRepository.java`、`StatsRepository.java`、`IChannelDao.java`、`ILogDao.java`、`channel_mapper.xml`、`log_mapper.xml` |
| 配置与使用说明 | `application.yml`、本机私有的 `application-local.yml`、`README.md` |
| 验证 | `check-guest.cjs`、`check-guest-db.cjs`、`check-api.cjs`，以及本页所列对照结果和实拍 |
