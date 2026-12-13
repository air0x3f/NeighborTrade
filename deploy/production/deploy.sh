#!/usr/bin/env bash
# 生产栈启动/更新。可重复执行；只做 upsert，不删除数据卷。
#
#   bash deploy/production/deploy.sh               # 构建镜像后启动
#   bash deploy/production/deploy.sh --prebuilt    # 使用已导入的离线镜像，不构建
#   bash deploy/production/deploy.sh --small       # 2 GB 内存机器：叠加 compose.small.yml 降配
#   bash deploy/production/deploy.sh --skip-preflight
#
# 第一次启动前：cp .env.example .env，填写 SITE_ADDRESS 与 ACME_EMAIL。
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/../.."
# shellcheck source=lib.sh
. deploy/production/lib.sh

PREBUILT=0
SKIP_PREFLIGHT=0
SMALL=0
for argument in "$@"; do
    case "$argument" in
        --prebuilt) PREBUILT=1 ;;
        --small) SMALL=1 ;;
        --skip-preflight) SKIP_PREFLIGHT=1 ;;
        -h|--help) sed -n '2,10p' "$0"; exit 0 ;;
        *) die "未知参数：$argument" ;;
    esac
done
if [[ "$SMALL" -eq 1 ]]; then
    COMPOSE+=(-f deploy/production/compose.small.yml)
    info "已启用 2 GB 降配配置（服务内存上限合计约 1.45 GB）"
fi

require_docker
load_env
[[ -n "${SITE_ADDRESS:-}" ]] || die ".env 中的 SITE_ADDRESS 为空"
command -v python3 >/dev/null 2>&1 || die "缺少 python3。Ubuntu: sudo apt-get install -y python3"

# 旧数据卷必须配原密钥：用新密钥接管旧卷会导致后端连不上，且容易被误删卷。
volume_name="$(compose config --format json |
    python3 -c 'import json,sys; print(json.load(sys.stdin)["volumes"]["mysql_data"]["name"])')"
if docker volume inspect "$volume_name" >/dev/null 2>&1 && [[ ! -f .secrets/app_password ]]; then
    die "已存在数据卷 ${volume_name}，但本机缺少原 .secrets 密钥。
    请从备份恢复这 4 个密钥文件后再启动；或在新的空目录用新的 COMPOSE_PROJECT_NAME 独立部署。
    不要用 docker compose down -v 删除数据卷。"
fi

info "准备密钥（已存在则原样保留，不打印内容）"
python3 scripts/prepare_secrets.py
# 父目录 .secrets 已由 prepare_secrets 设为 0700；这里只补 assistant 子目录。
mkdir -p .secrets/assistant
chmod 700 .secrets/assistant 2>/dev/null || true

if [[ "$SKIP_PREFLIGHT" -eq 0 ]]; then
    info "部署预检"
    preflight_args=()
    if [[ "$SMALL" -eq 1 ]]; then
        preflight_args+=(--extra-compose-file deploy/production/compose.small.yml)
    fi
    python3 scripts/production_preflight.py "${preflight_args[@]}" || die "预检未通过，未做任何变更。修正后重跑。"
fi

info "校验 Compose 配置"
compose config --quiet

if [[ "$PREBUILT" -eq 1 ]]; then
    for image in neighbortrade-backend:local neighbortrade-frontend:local \
                 neighbortrade-mysql:8.4.13 caddy:2-alpine; do
        docker image inspect "$image" >/dev/null 2>&1 ||
            die "缺少镜像 ${image}。先执行 docker load -i work/neighbortrade-images.tar"
    done
    info "使用已导入的镜像启动（不构建）"
    compose up -d --no-build
else
    info "构建并启动（首次受网络与 CPU 影响，通常 5–20 分钟）"
    compose up -d --build
fi

wait_for_migration
info "等待 API 与 SPA 就绪"
python3 scripts/smoke_stack.py --url "$(frontend_loopback_url)" --wait 300

info "容器状态"
compose ps

cat <<EOF

启动完成。
  对外地址：https://${SITE_ADDRESS}
  本机调试：curl http://127.0.0.1:${FRONTEND_PORT}/healthz
  证书失败：docker compose logs edge

后续建议：
  - 用手机移动网络访问一次，确认 HTTPS 与登录正常。
  - bash deploy/production/healthcheck.sh 做一次巡检。
  - 首次备份：bash deploy/production/backup.sh
  - 停止服务但保留数据：bash deploy/production/stop.sh
EOF