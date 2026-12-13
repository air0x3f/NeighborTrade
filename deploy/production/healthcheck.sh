#!/usr/bin/env bash
# 公网巡检：HTTP→HTTPS 跳转、HTTPS 健康页、分类接口、证书有效期、容器状态、磁盘余量。
# 适合手工执行，也适合 cron（只读，不修改任何数据）：
#   0 8 * * * cd /opt/neighbortrade && bash deploy/production/healthcheck.sh >> work/health.log 2>&1
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/../.."
# shellcheck source=lib.sh
. deploy/production/lib.sh

require_docker
load_env
[[ -n "${SITE_ADDRESS:-}" ]] || die ".env 缺少 SITE_ADDRESS"
FAILED=0
pass() { printf '[OK]   %s\n' "$*"; }
warn() { printf '[WARN] %s\n' "$*"; }
fail() { printf '[FAIL] %s\n' "$*"; FAILED=1; }

info "对外地址 https://${SITE_ADDRESS}"

code="$(curl -sS -o /dev/null -w '%{http_code}' --max-time 10 "http://${SITE_ADDRESS}/healthz" || true)"
case "$code" in
    301|302|307|308) pass "HTTP 已跳转到 HTTPS（$code）" ;;
    *) fail "HTTP 未跳转（${code:-无响应}）；检查 edge 容器与安全组 80 端口" ;;
esac

code="$(curl -sS -o /dev/null -w '%{http_code}' --max-time 10 "https://${SITE_ADDRESS}/healthz" || true)"
if [[ "$code" == "200" ]]; then
    pass "HTTPS /healthz 返回 200"
else
    fail "HTTPS /healthz 返回 ${code:-无响应}；查看 docker compose logs edge 与 frontend"
fi

if curl -fsS --max-time 10 "https://${SITE_ADDRESS}/api/categories/tree" 2>/dev/null |
        head -c 400 | grep -q '"code":"OK"'; then
    pass "分类接口与后端链路正常"
else
    fail "分类接口异常；查看 docker compose logs backend"
fi

if command -v openssl >/dev/null 2>&1; then
    expiry="$(echo | openssl s_client -servername "$SITE_ADDRESS" -connect "${SITE_ADDRESS}:443" 2>/dev/null |
        openssl x509 -noout -enddate 2>/dev/null | cut -d= -f2 || true)"
    if [[ -n "$expiry" ]]; then
        if echo | openssl s_client -servername "$SITE_ADDRESS" -connect "${SITE_ADDRESS}:443" 2>/dev/null |
                openssl x509 -noout -checkend 604800 >/dev/null 2>&1; then
            pass "证书 7 天内不过期（到期：${expiry}）"
        else
            warn "证书将在 7 天内到期且可能续期失败（到期：${expiry}）；查看 docker compose logs edge"
        fi
    else
        warn "无法读取 TLS 证书；第一次签发可能仍在进行"
    fi
else
    warn "未安装 openssl，跳过证书检查"
fi

while read -r service state health; do
    [[ -n "$service" ]] || continue
    if [[ "$service" == "migrate" ]]; then
        if [[ "$state" == "exited" ]]; then pass "migrate 已按预期退出"; else fail "migrate 状态异常：$state"; fi
    elif [[ "$state" != "running" ]]; then
        fail "$service 未运行（$state）"
    elif [[ "$health" == "unhealthy" ]]; then
        fail "$service 健康检查失败"
    elif [[ "$health" == "starting" ]]; then
        warn "$service 仍在启动"
    else
        pass "$service 运行中"
    fi
done < <(compose ps -a --format '{{.Service}} {{.State}} {{.Health}}')

free_gb="$(df -Pk . | awk 'NR == 2 { printf "%.1f", $4 / 1048576 }')"
if awk -v free="$free_gb" 'BEGIN { exit !(free < 8) }'; then
    warn "项目分区仅剩 ${free_gb} GB；日志或镜像可能撑满磁盘"
else
    pass "项目分区剩余 ${free_gb} GB"
fi

if (( FAILED )); then
    printf '\n巡检失败：见上面的 [FAIL] 项。\n'
    exit 1
fi
printf '\n巡检通过。\n'