#!/bin/sh
# 仅用于全新实例。先确认目标目录不存在，避免覆盖既有主密钥。
set -eu
cd "$(dirname "$0")/.."
command -v openssl >/dev/null
dir=${DAOAPI_SECRETS_DIR:-./secrets}
umask 077
if ! mkdir -m 700 "$dir"; then
  echo "无法创建新密钥目录，请检查目录或使用已有密钥。禁止覆盖旧主密钥。" >&2
  exit 1
fi
for name in db_root db_app admin_password channel_master; do
  openssl rand -base64 32 > "$dir/$name"
  # Compose 将文件直接挂入非 root 容器，宿主访问由 0700 父目录限制。
  chmod 0444 "$dir/$name"
done
echo "已生成私有配置，请在本机查看 $dir/admin_password 并安全备份整个目录。"
