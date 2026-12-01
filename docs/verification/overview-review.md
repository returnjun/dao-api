# DaoApi 网关概览验收

2026 年 11 月 24 日，在本机 8900 端口运行项目打包后的应用，连接现有 MySQL 数据库 `daoapi`。使用真实管理员会话和已入库的调用记录。

## 界面与统计口径

参考图中的深绿主卡用于累计请求，胶囊柱图用于逐次查看耗时或 Token，半圆图用于累计请求成功率。页面展示最近四条请求，长模型名在卡片内截断，可悬停查看全名。原先“服务可用率”取自启用渠道比例，容易误读。新版单列启用渠道，使用 HTTP 200 至 299 的请求数除以总数计算成功率。

首页接口在同一只读事务中读取全库累计值和按入库序号倒序的最近 50 条摘要。摘要只包含模型、渠道名、状态、耗时、Token 和时间。P95 使用该样本中有耗时的记录排序，取向上取整的第 95 百分位；模型排行按该样本中的调用次数排列。浏览器只对摘要做展示计算，连接指示灯读取独立的健康接口。

## 数据库、接口与页面对照

使用独立 SQL 查询 `request_logs`、`channels` 和 `api_keys`，比对接口的 11 项累计值以及 50 条摘要的六个字段和顺序。另外在 MySQL 中独立计算 P95 和模型排行。数据库与接口快照见 [overview-metrics.json](overview-metrics.json)。

| 项目 | 数据库 | 浏览器显示 |
| --- | --- | --- |
| 请求数和模型数 | 328 次，71 个模型 | 328，已调用 71 个模型 |
| 成功请求 | HTTP 2xx 共 261 次，其他 67 次 | 79.6%，成功 261，其他 67 |
| Token | 146,868，平均约 448 个 | 14.69 万，平均 448 Token / 请求 |
| 耗时 | 328 条有耗时，平均 9,559.8476 ms；最近 50 条 P95 为 6,633 ms | 平均 9.56 s，P95 6.63 s |
| 接入资源 | 2 个渠道全部启用，2 把密钥启用 | 2 / 2，已启用 2 把密钥 |
| 流式调用 | 0 / 328 | 0%，0 次 |
| 样本内模型排行 | deepseek-flash 共 3 次，随后三个模型各 1 次 | 四项名称、顺序与次数相符 |

## 操作回归

- 13 项 HTTP 检查通过。登录后概览返回 HTTP 200、业务码 `0000`，未登录返回 401。渠道、密钥、模型测试渠道、请求日志、安全规则及身份查询正常，健康接口返回 `ok`。Agent、知识库、Wiki 和专用 MCP 四个旧入口返回 404。
- 浏览器实际登录并打开七个保留页面。首页刷新会更新时间，添加渠道打开真实表单后取消，复制地址显示成功。切换到 Token 时最新请求显示 55 Token，选择第一个柱子显示 127 Token，均与数据库记录一致。
- 点击搜索或按 Ctrl+K 均可打开功能搜索。输入“日志”后按回车进入请求日志，无匹配时显示空状态，按一次 Esc 关闭。
- 深色主题刷新后仍生效。检查 320、390、1024、1231 和 1280 像素宽度，所测宽度下概览内容无横向溢出。手机菜单选择请求日志后自动收起。最终浏览器复查未记录 JavaScript 错误。
- `RateLimitServiceTest` 的 7 项真实实现测试全部通过，14 个前端脚本的语法检查通过。此轮侧重管理台和统计读取，未向上游提交新推理请求。

页面实拍见 [桌面](overview-desktop.jpg)、[手机](overview-mobile.jpg)、[深色](overview-dark.jpg) 和 [登录](overview-login.jpg)。

## 此次改动文件

| 目录 | 文件 |
| --- | --- |
| `dao-api-app/src/main/resources/static/` | `index.html`、`login.html`、`favicon.svg` |
| `static/css/` | `variables.css`、`base.css`、`components.css`、`pages.css`、`dashboard.css`、`login.css` |
| `static/js/` | `components.js`、`helpers.js`、`icons.js`、`state.js`、`theme.js`、`login.js`、`pages/dashboard.js` |
| `dao-api-app/src/main/resources/mybatis/mapper/` | `log_mapper.xml` |
| `dao-api-infrastructure` | `ILogDao.java`、`StatsRepository.java`、`LogRepository.java` |
| `dao-api-domain` | `LogStatsEntity.java`、`RecentRequest.java` |
| `dao-api-case`、`dao-api-api` | `DashboardServiceCase.java`、`DashboardStatsDTO.java` |

项目收敛为专用网关的源码清单、数据库表检查及真实模型调用记录见[网关收敛验收](README.md)。
