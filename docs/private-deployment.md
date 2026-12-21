# DaoApi 单机私有部署

**只允许同一台服务器上明确授权的业务容器调用。** 业务端同时校验连接来源和项目密钥。管理台仅供服务器管理员使用。不要把网关、数据库、管理台或 Docker API 放到公网、局域网入口、反向代理、共享隧道或负载均衡器后面。

| 服务 | 接入方式 | 访问边界 |
| --- | --- | --- |
| 业务 API | `http://dao-api:8091/v1` | 仅指定容器地址和有效项目密钥。模型目录也按密钥过滤 |
| 管理台 | 服务器 `127.0.0.1:8899` | 仅回环发布，管理员登录。游客、业务调用和跨源请求关闭 |
| MySQL | 独立内部网络 | 无宿主机端口。应用用独立账号，通过加密连接读写 |
| 外部模型供应商 | 网关从独立的管理网络向外连接 | 业务容器不加入管理网络或存储网络 |

此配置用于可信单主机。容器间业务流量使用 HTTP，授权地址由 Docker 分配。地址白名单不提供密码学身份验证。将 Docker 管理权限、宿主机 root 和有权读取机密的账户纳入信任范围，不与不可信租户共用主机或业务网络。[Docker 安全说明](https://docs.docker.com/engine/security/)及[Compose 网络说明](https://docs.docker.com/compose/how-tos/networking/)。

## 全新安装

1. 在 Linux 服务器准备 JDK 17、Maven、OpenSSL、curl、Docker Engine 28 或更新版本和较新的 Compose v2 或 v5。Docker 旧版本存在同一二层网络访问回环发布端口的风险，见 [Docker 端口发布说明](https://docs.docker.com/engine/network/port-publishing/)。安全组和防火墙不要开放 8899、8091、3306。只允许受信管理员通过 SSH 登录。
2. 核对 `10.246.89.0/24` 和 `10.246.90.0/29` 与已有网段不冲突。确认旧部署已备份，旧端口转发、DNS、代理入口和同名卷均已核实。以下初始化只用于新实例。
3. 在**仓库根目录**运行以下命令。启动脚本使用当前 JAR 构建镜像，更新代码后也要先重新打包。

```sh
mvn -DskipTests package
sh docs/dev-ops/app/init-secrets.sh
sh docs/dev-ops/app/start.sh
sh docs/dev-ops/app/check-isolation.sh
```

初始化创建权限为 0700 的 `docs/dev-ops/secrets/`，包含数据库的 root 和应用密码、`admin_password` 和 `channel_master`。脚本拒绝覆盖现有目录。单独文件需供容器内非 root 用户读取，宿主机依赖父目录权限限制访问，切勿将文件复制到共享路径。建议用 `export DAOAPI_SECRETS_DIR=/受保护的绝对路径/daoapi-secrets` 选择仓库外的新目录，并在随后所有部署命令中保持相同设置。按服务挂载只读文件，见 [Compose 机密管理](https://docs.docker.com/compose/how-tos/use-secrets/)。离线加密备份数据库和相应主密钥，分开保管。

隔离脚本检查实际端口映射、登录保护、游客禁用及未授权容器拒绝行为。它会启动一个临时 curl 容器并自动移除，首次可能需要拉取镜像。脚本不读取密钥、不请求模型。检查通过后还要验证真实业务，见[验收记录](private-verification.md)。

## 管理台

在管理员电脑上建立本地 SSH 隧道，替换用户名和服务器名。

```sh
ssh -N -L 127.0.0.1:18899:127.0.0.1:8899 user@server
```

打开 [本地隧道入口](http://127.0.0.1:18899/login.html)，用户名为 `admin`，密码从服务器受保护的 `admin_password` 文件安全取得。全新服务器拥有独立密码，本机开发配置保持原值。请勿把该密码放入业务容器。管理台显示的 `http://dao-api:8091/v1` 在业务容器内使用。

1. 创建上游渠道，核对接口、模型与上游地址，只使用你信任的上游。对外传输使用 HTTPS，发送的内容会到达相应模型服务。
2. 每个项目单独签发网关密钥，限制渠道、模型、速率和美元预算。预算启用前先核对计价，空授权列表通常表示不限。模型同步可能扩充渠道目录，建议明确填写模型白名单。
3. 「安全审计」初始为仅审计。验证业务后按需切换阻断，保留正文和语义缓存默认关闭。网络和密钥限制在所有内容审计模式下生效。每个密钥默认最多 16 个在途请求，请求体默认上限 8 MiB。
4. 业务后端只获取自己的项目密钥。不要嵌入网页、前端构建产物、代码、镜像或共享日志。项目停用时同时撤销密钥和白名单地址。

## 让业务容器接入

在**业务项目**的 Compose 里合并下列配置，保留服务原来的网络。此例使用默认项目名 `daoapi`。请替换示例镜像，通过业务自己的机密管理工具提供项目密钥。若程序支持读取文件，可以直接读取 `/run/secrets/daoapi_key` 并去除末尾换行。

```yaml
services:
  backend:
    image: your-backend
    environment:
      DAOAPI_BASE_URL: http://dao-api:8091/v1
    secrets: [daoapi_key]
    cap_drop: [ALL]
    security_opt: [no-new-privileges:true]
    networks:
      default: {}
      daoapi:
        ipv4_address: 10.246.89.10
networks:
  daoapi:
    external: true
    name: daoapi_clients
secrets:
  daoapi_key:
    file: /etc/your-backend/daoapi_key
```

只有业务后端需要加入这个网络。不要挂载 Docker 套接字、授予特权、开启 host 网络或把整套业务栈都接入。应用若只接受 `DAOAPI_API_KEY`，在其启动时从机密文件读取并注入应用进程，避免写进 Compose 明文。程序必须实际使用这两个配置项。

在具备 curl 的授权容器内，可通过标准输入提供请求头，避免密钥进入命令行参数。

```sh
printf 'Authorization: Bearer %s\n' "$(cat /run/secrets/daoapi_key)" |
  curl -fsS -H @- http://dao-api:8091/v1/models/accessible
```

应返回 200 和该项目允许的模型。使用其中一个模型做真实业务请求，在日志中按返回头 `X-Trace-Id` 核对渠道与计费。授权来源缺少密钥返回 401，来源不受信任时返回 403。业务容器不能访问管理台或健康检查。更多示例见[接入说明](gateway-integration.md)。

## 新增项目与维护

- 默认仅允许 `10.246.89.10`。添加第二个项目时，在 `docs/dev-ops/.env` 中设置 `DAOAPI_ALLOWED_CLIENTS=10.246.89.10,10.246.89.11`，重新运行启动和隔离脚本，给新项目固定分配 `.11`。优先选用 `.10` 到 `.127`，每个容器地址唯一。自动分配地址使用上半段网段。不要使用自动分配地址作为授权地址。
- 网段冲突时，在首次启动前设置 `DAOAPI_CLIENT_PREFIX` 和 `DAOAPI_MGMT_PREFIX` 为互不重叠的私网前三段，同步调整业务固定地址与显式白名单。使用 `DAOAPI_CONSOLE_PORT` 可更换回环端口，SSH 隧道的远端端口也要相应更改。
- 现有实例升级前先备份并在独立环境试恢复。旧数据库按 [README 迁移说明](../README.md#1-初始化新库)检查表结构。Compose 初始化脚本仅对空卷运行，已有库需单独检查账号和[最小权限授权](dev-ops/mysql/sql/private_grants.sql)。旧渠道的明文凭据需在启用主密钥后重新保存。切勿直接把旧数据目录挂到新版本 MySQL，或通过重建主密钥来解决读取失败。
- 正常停机执行 `sh docs/dev-ops/app/stop.sh`，保留数据卷。备份、升级和恢复后均应重新验收。定期检查审计写入失败、数据库和磁盘容量、镜像安全更新及部署主机的实际端口。项目密钥支持管理员复制，数据库和备份仍需按含明文密钥保护。
- 已授权应用可能将外部请求转给网关。业务入口要另做身份验证、配额和功能限制，避免将任意模型调用直接开放给访客。不得把已获信任的业务容器做成开放代理。
