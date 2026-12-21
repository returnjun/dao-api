#!/bin/sh
# 只读检查当前部署的监听与入口边界。不会获取项目凭据，也不会发起模型调用。
set -eu
cd "$(dirname "$0")/.."
stack() { docker compose -f docker-compose-app.yml "$@"; }
fail() { printf '检查未通过 %s\n' "$*" >&2; exit 1; }
id=$(stack ps -q dao-api)
db=$(stack ps -q mysql)
console=$(stack ps -q console)
[ -n "$id" ] && [ -n "$db" ] && [ -n "$console" ] || fail "容器未启动"
for container in "$id" "$db"; do
  [ -z "$(docker port "$container")" ] || fail "网关或数据库已发布端口"
done
admin=$(docker port "$console" 8080/tcp)
case "$admin" in
  127.0.0.1:*) ;;
  *) fail "管理入口未限定回环地址" ;;
esac
[ "$(docker port "$console" | wc -l)" -eq 1 ] || fail "管理入口存在额外端口"
base=http://$admin
expect() {
  actual=$(curl --noproxy '*' --max-time 8 -sS -w '\n%{http_code}' -X "$1" "$base$2" | tail -n 1)
  [ "$actual" = "$3" ] || fail "$1 $2 返回 $actual"
  printf '%s %s  %s\n' "$1" "$2" "$actual"
}
expect GET /health 200
expect GET /api/v1/security/settings 401
expect POST /api/v1/auth/guest 403
expect GET /v1/models 403
project=$(docker inspect --format '{{index .Config.Labels "com.docker.compose.project"}}' "$id")
network=${project}_clients
[ "$(docker network inspect --format '{{.Internal}}' "$network")" = true ] || fail "业务网络不是 internal"
# 使用自动分配的业务网地址。该临时容器不在白名单中。
actual=$(MSYS_NO_PATHCONV=1 docker run --rm --read-only --cap-drop ALL --network "$network" \
  curlimages/curl:8.14.1@sha256:9a1ed35addb45476afa911696297f8e115993df459278ed036182dd2cd22b67b \
  --max-time 8 -sS -o /dev/null -w '%{http_code}' http://dao-api:8091/v1/models)
[ "$actual" = 403 ] || fail "未授权容器访问返回 $actual"
printf '检查通过，管理入口 %s，未授权容器返回 403。\n' "$base"
