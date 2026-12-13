#!/usr/bin/env bash
# 从备份恢复数据库与商品图片。会覆盖当前数据，必须显式加 --yes。
#
#   bash deploy/production/restore.sh backups/20261214T031500Z --yes
#
# 先在一个隔离目录用同一份源码演练过再上生产；恢复前请再备份一次当前状态。
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/../.."
# shellcheck source=lib.sh
. deploy/production/lib.sh

require_docker
load_env

SOURCE="${1:-}"
[[ -n "$SOURCE" && -d "$SOURCE" ]] || die "用法：bash deploy/production/restore.sh backups/<时间戳> --yes"
shift || true
CONFIRMED=0
for argument in "$@"; do
    case "$argument" in
        --yes) CONFIRMED=1 ;;
        *) die "未知参数：$argument" ;;
    esac
done
[[ "$CONFIRMED" -eq 1 ]] || die "恢复会覆盖当前数据库；确认后追加 --yes 再运行"

[[ -f "$SOURCE/neighbortrade_dev.sql.gz" ]] || die "缺少 $SOURCE/neighbortrade_dev.sql.gz"
[[ -f "$SOURCE/SHA256SUMS" ]] || die "缺少校验文件 SHA256SUMS，拒绝恢复未知来源的备份"
info "校验备份完整性"
( cd "$SOURCE" && sha256sum --quiet -c SHA256SUMS ) || die "校验和不匹配，恢复已中止"

info "停止对外服务（数据库继续运行）"
compose stop frontend edge backend

info "导入数据库"
gzip -dc "$SOURCE/neighbortrade_dev.sql.gz" |
    compose exec -T db sh -c \
        'export MYSQL_PWD="$(tr -d "\r\n" < /run/secrets/mysql_root_password)"
         exec mysql --user=root --default-character-set=utf8mb4'

if [[ -f "$SOURCE/product_images.tar.gz" ]]; then
    info "启动后端以写回图片"
    compose up -d backend
    for _ in $(seq 1 60); do
        status="$(docker inspect --format '{{.State.Health.Status}}' "$(compose ps -q backend)" 2>/dev/null || true)"
        [[ "$status" == "healthy" ]] && break
        sleep 2
    done
    [[ "${status:-}" == "healthy" ]] || die "后端未在 2 分钟内变为健康，图片未写回"
    compose exec -T backend tar xzf - -C /var/lib/neighbortrade/images < "$SOURCE/product_images.tar.gz"
fi

info "启动全部服务"
compose up -d
wait_for_migration
info "恢复后冒烟检查"
python3 scripts/smoke_stack.py --url "$(frontend_loopback_url)" --wait 300
compose ps
info "恢复完成。请用外部网络登录一次，确认数据与图片符合预期。"