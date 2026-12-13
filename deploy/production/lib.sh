# shellcheck shell=bash
# 被 deploy.sh / backup.sh / restore.sh / healthcheck.sh 共同加载。
# 约定：任何脚本都不得删除数据卷，也不得打印密钥内容。
set -euo pipefail
PROJECT_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$PROJECT_ROOT"
COMPOSE=(docker compose -f docker-compose.yml -f deploy/production/compose.prod.yml)
# 同机隔离演练或多实例时设置 COMPOSE_PROJECT_NAME；生产留空即使用 docker-compose.yml 里的 name。
if [[ -n "${COMPOSE_PROJECT_NAME:-}" ]]; then
    COMPOSE=(docker compose -p "$COMPOSE_PROJECT_NAME" -f docker-compose.yml -f deploy/production/compose.prod.yml)
fi
FRONTEND_PORT="${FRONTEND_PORT:-18000}"

compose() { "${COMPOSE[@]}" "$@"; }

die() { printf '错误：%s\n' "$*" >&2; exit 1; }
info() { printf '==> %s\n' "$*"; }

load_env() {
    [[ -f .env ]] || die "项目根目录缺少 .env。先执行：cp .env.example .env，再填写 SITE_ADDRESS 与 ACME_EMAIL。"
    set -a
    # shellcheck disable=SC1091
    . ./.env
    set +a
    FRONTEND_PORT="${FRONTEND_PORT:-18000}"
}

require_docker() {
    command -v docker >/dev/null 2>&1 || die "未找到 docker。先运行 deploy/production/install-host.sh。"
    docker compose version >/dev/null 2>&1 || die "缺少 Docker Compose 插件。先运行 deploy/production/install-host.sh。"
    docker info >/dev/null 2>&1 || die "Docker 守护进程未运行。执行：sudo systemctl start docker"
}

# 本机回环地址用于冒烟，不对外暴露；端口取自运行中的容器，回退到 .env。
frontend_loopback_url() {
    local mapping port
    mapping="$(compose port frontend 8080 2>/dev/null | head -n 1 || true)"
    port="${mapping##*:}"
    [[ "$port" =~ ^[0-9]+$ ]] || port="$FRONTEND_PORT"
    printf 'http://127.0.0.1:%s' "$port"
}

wait_for_migration() {
    local line
    line="$(compose ps -a migrate --format '{{.Service}} {{.ExitCode}}' 2>/dev/null || true)"
    [[ "$line" == "migrate 0" ]] || die "迁移容器未成功退出（当前：${line:-无记录}）。查看：docker compose logs migrate"
}