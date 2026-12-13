#!/usr/bin/env bash
# 备份数据库与商品图片到 backups/<UTC时间>/，并写入 SHA256SUMS。
#
#   bash deploy/production/backup.sh
#   bash deploy/production/backup.sh --keep 14
#   bash deploy/production/backup.sh --with-secrets     # 慎用，见下方说明
#
# 备份留在本机不代表安全：请再 rsync/scp 到另一台机器或对象存储。
# --with-secrets 会把 .secrets 一并打包（没有它，数据库备份无法解密使用），
# 该文件等同于服务器全部凭据，只能放在你个人的加密介质里，不要上传网盘或 Git。
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/../.."
# shellcheck source=lib.sh
. deploy/production/lib.sh

require_docker
load_env

KEEP="${BACKUP_KEEP:-7}"
WITH_SECRETS=0
while [[ $# -gt 0 ]]; do
    case "$1" in
        --keep) KEEP="${2:-}"; shift 2 ;;
        --with-secrets) WITH_SECRETS=1; shift ;;
        -h|--help) sed -n '2,14p' "$0"; exit 0 ;;
        *) die "未知参数：$1" ;;
    esac
done
[[ "$KEEP" =~ ^[0-9]+$ ]] || die "--keep 需要非负整数"

for service in db backend; do
    compose ps --status running --services | grep -qx "$service" ||
        die "${service} 未运行，先执行 bash deploy/production/deploy.sh"
done

stamp="$(date -u +%Y%m%dT%H%M%SZ)"
target="backups/${stamp}"
mkdir -p backups "$target"
chmod 700 backups "$target" 2>/dev/null || true

info "导出数据库到 ${target}/neighbortrade_dev.sql.gz"
compose exec -T db sh -c \
    'export MYSQL_PWD="$(tr -d "\r\n" < /run/secrets/mysql_root_password)"
     exec mysqldump --user=root --single-transaction --quick --routines --triggers --events \
       --hex-blob --default-character-set=utf8mb4 --databases neighbortrade_dev' |
    gzip -9 > "$target/neighbortrade_dev.sql.gz"
[[ -s "$target/neighbortrade_dev.sql.gz" ]] || die "数据库备份为空，已中止"

info "导出商品图片"
compose exec -T backend tar czf - -C /var/lib/neighbortrade/images . > "$target/product_images.tar.gz"

files=(neighbortrade_dev.sql.gz product_images.tar.gz)
if [[ "$WITH_SECRETS" -eq 1 ]]; then
    info "打包本机密钥（敏感，勿外传）"
    tar czf "$target/secrets.tar.gz" -C .secrets .
    chmod 600 "$target/secrets.tar.gz"
    files+=(secrets.tar.gz)
fi

(
    cd "$target"
    sha256sum "${files[@]}" > SHA256SUMS
)

info "清理超过 ${KEEP} 份的旧备份"
if (( KEEP > 0 )); then
    mapfile -t history < <(find backups -mindepth 1 -maxdepth 1 -type d -name '[0-9]*T[0-9]*Z' | sort)
    excess=$(( ${#history[@]} - KEEP ))
    for ((index = 0; index < excess; index++)); do
        case "${history[$index]}" in
            backups/[0-9]*T[0-9]*Z) rm -rf -- "${history[$index]}" ;;
            *) die "拒绝删除非预期路径：${history[$index]}" ;;
        esac
    done
fi

info "本次备份大小"
du -sh "$target"
printf '\n备份完成：%s\n' "$target"
printf '校验：cd %s && sha256sum -c SHA256SUMS\n' "$target"
printf '恢复：bash deploy/production/restore.sh %s --yes\n' "$target"