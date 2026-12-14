#!/usr/bin/env bash
# 服务器就绪检查：只读，不改任何配置，不打印任何凭据。
# 买完服务器、把源码放上去之后先跑这一条，把输出贴回来即可判断能不能继续：
#
#   bash deploy/production/check-host.sh 你的域名
#
# 域名可省略；省略时跳过解析检查。退出码 0 表示可以继续，1 表示有硬性不满足项。
set -uo pipefail

DOMAIN="${1:-}"
FAILED=0
WARNED=0
pass() { printf '[PASS] %s\n' "$*"; }
warn() { printf '[WARN] %s\n' "$*"; WARNED=$((WARNED + 1)); }
fail() { printf '[FAIL] %s\n' "$*"; FAILED=$((FAILED + 1)); }
note() { printf '[NOTE] %s\n' "$*"; }
info() { printf '\n== %s ==\n' "$*"; }

PROJECT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." 2>/dev/null && pwd)"

info "系统与架构"
if [[ -r /etc/os-release ]]; then
    # shellcheck disable=SC1091
    . /etc/os-release
    case "${ID:-}:${VERSION_ID:-}" in
        ubuntu:22.04|ubuntu:24.04|debian:12) pass "系统 ${PRETTY_NAME:-$ID $VERSION_ID}" ;;
        ubuntu:*|debian:*) warn "系统 ${PRETTY_NAME:-$ID}；脚本按 Ubuntu 22.04/24.04 验证，其他版本需自行确认" ;;
        *) fail "系统为 ${PRETTY_NAME:-未知}；需要 Ubuntu 22.04/24.04 或 Debian 12（宝塔/CentOS 镜像不支持）" ;;
    esac
else
    fail "读不到 /etc/os-release，无法确认发行版"
fi
case "$(uname -m)" in
    x86_64) pass "架构 x86_64" ;;
    aarch64|arm64) warn "架构 ARM64：本机导出的镜像不能用，必须在 ARM 环境重新构建" ;;
    *) fail "架构 $(uname -m) 不受支持" ;;
esac
pass "CPU 核心数 $(nproc 2>/dev/null || echo '?')"

info "内存与磁盘"
mem_kb="$(awk '/^MemTotal:/ {print $2}' /proc/meminfo 2>/dev/null || echo 0)"
swap_kb="$(awk '/^SwapTotal:/ {print $2}' /proc/meminfo 2>/dev/null || echo 0)"
mem_mb=$(( ${mem_kb:-0} / 1024 ))
swap_mb=$(( ${swap_kb:-0} / 1024 ))
if (( mem_mb >= 3584 )); then
    pass "内存 ${mem_mb} MB，swap ${swap_mb} MB"
elif (( mem_mb >= 1700 )); then
    # 标称 2 GiB 的机型实际 MemTotal 通常只有 1736–1900 MB（内核与虚拟化预留），
    # 所以这里按 1700 MB 判定为 2 GB 档，而不是按 1792 MB。
    warn "内存 ${mem_mb} MB（2 GiB 机型正常值）：必须用 deploy.sh --small，并建议加 2048 MB swap（当前 swap ${swap_mb} MB）"
else
    fail "内存 ${mem_mb} MB：低于 2 GB，MySQL + JVM 起不来"
fi
if [[ -n "$(command -v df)" ]]; then
    free_gb="$(df -Pk . 2>/dev/null | awk 'NR == 2 {printf "%.1f", $4 / 1048576}')"
    if awk -v free="${free_gb:-0}" 'BEGIN {exit !(free >= 35)}'; then
        pass "当前目录所在分区剩余 ${free_gb} GB"
    elif awk -v free="${free_gb:-0}" 'BEGIN {exit !(free >= 20)}'; then
        warn "剩余 ${free_gb} GB：偏紧，建议 ≥ 35 GB"
    else
        fail "剩余 ${free_gb} GB：不足以放镜像、数据卷和备份"
    fi
fi

info "端口占用（Caddy 需要 80/443 空闲）"
for port in 80 443; do
    if timeout 1 bash -c "</dev/tcp/127.0.0.1/${port}" 2>/dev/null; then
        warn "端口 ${port} 已被占用；若是宝塔/Nginx/Apache 面板，先停掉再部署"
    else
        pass "端口 ${port} 空闲"
    fi
done
if timeout 1 bash -c '</dev/tcp/127.0.0.1/22' 2>/dev/null; then
    pass "SSH 22 端口在监听"
else
    warn "22 端口未在本机监听；确认你的 SSH 端口，别被安全组锁在外面"
fi

info "出网能力（决定能否拉镜像与签名证书）"
for target in "registry-1.docker.io 443" "download.docker.com 443" "repo.maven.apache.org 443" "acme-v02.api.letsencrypt.org 443"; do
    set -- $target
    if timeout 5 bash -c "</dev/tcp/$1/$2" 2>/dev/null; then
        pass "$1:$2 可达"
    else
        warn "$1:$2 不可达；镜像需用离线包导入，证书签发可能失败"
    fi
done

info "Docker 与工具"
command -v docker >/dev/null 2>&1 && pass "docker 已安装" || warn "docker 未安装（install-host.sh 会安装）"
command -v python3 >/dev/null 2>&1 && pass "python3 已安装" || warn "python3 未安装（install-host.sh 会安装）"
if command -v date >/dev/null 2>&1 && command -v curl >/dev/null 2>&1; then
    remote="$(curl -sI --max-time 8 https://www.cloudflare.com 2>/dev/null |
        awk 'tolower($1) == "date:" {print $2, $3, $4, $5, $6; exit}')"
    if [[ -n "$remote" ]]; then
        remote_ts="$(date -u -d "$remote" +%s 2>/dev/null || echo '')"
        local_ts="$(date -u +%s)"
        if [[ -n "$remote_ts" ]]; then
            skew=$(( local_ts - remote_ts ))
            (( skew < 0 )) && skew=$(( -skew ))
            if (( skew > 120 )); then
                warn "系统时间与网络时间相差 ${skew} 秒；时钟漂移会让登录令牌与证书校验出错，先装 ntp/chrony"
            else
                pass "系统时间与网络时间相差 ${skew} 秒"
            fi
        fi
    fi
fi

info "部署源码完整性"
required=(docker-compose.yml backend/pom.xml frontend/package.json frontend/nginx.conf
          deploy/production/compose.prod.yml deploy/production/Caddyfile
          scripts/prepare_secrets.py scripts/smoke_stack.py)
missing=0
for file in "${required[@]}"; do
    if [[ -f "${PROJECT_DIR}/${file}" ]]; then
        continue
    fi
    fail "缺少 ${file}（上传不完整，重新解包源码包）"
    missing=$((missing + 1))
done
if (( missing == 0 )); then
    pass "关键文件齐全（${PROJECT_DIR}）"
fi

if [[ -f "${PROJECT_DIR}/.env" ]]; then
    if [[ "$(head -c 3 "${PROJECT_DIR}/.env" | od -An -tx1 | tr -d ' \n')" == "efbbbf" ]]; then
        fail ".env 带 UTF-8 BOM；执行 sed -i '1s/^\\xEF\\xBB\\xBF//' .env"
    elif grep -q $'\r' "${PROJECT_DIR}/.env"; then
        fail ".env 使用 CRLF 换行；执行 sed -i 's/\\r$//' .env"
    else
        pass ".env 存在且编码正常"
    fi
else
    note ".env 尚未创建；下一步 cp .env.example .env 并填写 SITE_ADDRESS 与 ACME_EMAIL"
fi

if [[ -d "${PROJECT_DIR}/.secrets" ]]; then
    note "检测到 .secrets：如果是本机上传的，请确认它与服务器上的旧数据卷匹配；首次部署应删除，由服务器重新生成"
fi

info "域名解析"
if [[ -z "$DOMAIN" ]]; then
    warn "未提供域名，跳过解析检查（用法：bash deploy/production/check-host.sh 你的域名）"
else
    resolved="$(getent ahosts "$DOMAIN" 2>/dev/null | awk 'NR == 1 {print $1}')"
    if [[ -z "$resolved" ]]; then
        fail "域名 ${DOMAIN} 解析不到任何地址；先到域名控制台加 A 记录并等待生效"
    else
        pass "域名 ${DOMAIN} 解析到 ${resolved}"
        if command -v curl >/dev/null 2>&1; then
            egress="$(curl -s --max-time 8 https://api.ipify.org 2>/dev/null || true)"
            if [[ -n "$egress" && "$egress" != "$resolved" ]]; then
                warn "本机出口 IP 为 ${egress}，与解析结果 ${resolved} 不同；确认解析确实指向这台机器"
            fi
        fi
    fi
fi

printf '\n'
if (( FAILED )); then
    printf '结论：有 %d 项硬性不满足、%d 项警告。先按 [FAIL] 处理，再继续部署。\n' "$FAILED" "$WARNED"
    exit 1
fi
printf '结论：可以继续（%d 项警告不阻塞）。下一步：bash deploy/production/install-host.sh 你的用户名\n' "$WARNED"