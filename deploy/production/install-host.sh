#!/usr/bin/env bash
# NeighborTrade 服务器初始化（Ubuntu 22.04/24.04 LTS，x86_64 或 arm64）。
# 只安装运行所需组件并设置防火墙；不下载源码、不创建密钥、不启动应用。
#
#   sudo bash deploy/production/install-host.sh [部署用户名]
#
# 部署用户默认取 sudo 发起者；未指定时使用当前 sudo 用户。
set -euo pipefail

die() { printf '错误：%s\n' "$*" >&2; exit 1; }
info() { printf '==> %s\n' "$*"; }

[[ "$(id -u)" -eq 0 ]] || die "请用 sudo 运行：sudo bash deploy/production/install-host.sh"
[[ -f /etc/os-release ]] || die "无法识别系统；本脚本只支持 Ubuntu/Debian。"
# shellcheck disable=SC1091
. /etc/os-release
case "${ID:-}" in
    ubuntu|debian) ;;
    *) die "当前系统为 ${ID:-未知}；本脚本只覆盖 Ubuntu/Debian，其他系统请按 Docker 官方文档手工安装。" ;;
esac

DEPLOY_USER="${1:-${SUDO_USER:-}}"
[[ -n "$DEPLOY_USER" && "$DEPLOY_USER" != "root" ]] ||
    die "请传入一个非 root 的部署用户名（不存在会自动创建），例如：
    sudo bash install-host.sh ubuntu
  阿里云轻量 Ubuntu 镜像默认只有 root，用这条命令会创建 ubuntu 用户并沿用 root 的 SSH 公钥。"
[[ -n "${VERSION_CODENAME:-}" ]] || die "无法从 /etc/os-release 读取 VERSION_CODENAME"
APP_DIR="/opt/neighbortrade"

info "服务器就绪检查"
bash "$(dirname "${BASH_SOURCE[0]}")/check-host.sh" || die "服务器不满足部署条件，已停止安装（安装前不会改动系统）"

# 阿里云轻量 Ubuntu 镜像只有 root；这里按需创建普通部署用户，避免以 root 运行容器。
if ! id "$DEPLOY_USER" >/dev/null 2>&1; then
    [[ "$DEPLOY_USER" =~ ^[a-z_][a-z0-9_-]*$ ]] || die "用户名 $DEPLOY_USER 不合法（只允许小写字母、数字、下划线、连字符）"
    info "创建部署用户 $DEPLOY_USER"
    useradd --create-home --shell /bin/bash "$DEPLOY_USER"
    if [[ -f /root/.ssh/authorized_keys ]]; then
        install -d -m 0700 -o "$DEPLOY_USER" -g "$DEPLOY_USER" "/home/$DEPLOY_USER/.ssh"
        install -m 0600 -o "$DEPLOY_USER" -g "$DEPLOY_USER" \
            /root/.ssh/authorized_keys "/home/$DEPLOY_USER/.ssh/authorized_keys"
        info "已把 root 的 SSH 公钥复制给 $DEPLOY_USER，可直接 ssh ${DEPLOY_USER}@本机IP 登录"
    else
        info "root 没有 authorized_keys；请用密码登录后自行配置 ${DEPLOY_USER} 的 SSH 密钥"
    fi
fi

info "安装基础组件"
export DEBIAN_FRONTEND=noninteractive
export NEEDRESTART_MODE=a
apt-get update -y
apt-get install -y --no-install-recommends ca-certificates curl gnupg python3 rsync ufw

info "配置 UFW：默认拒绝入站，放行 SSH/80/443"
# 必须在 Docker 启动之前建立防火墙规则集。反过来（先起 Docker 再 ufw enable）会让
# UFW 链与 Docker 的 iptables 规则错位，表现为 80/443 时通时不通；实测 reload 才恢复。
ufw default deny incoming >/dev/null
ufw default allow outgoing >/dev/null
ufw allow OpenSSH >/dev/null 2>&1 || ufw allow 22/tcp >/dev/null
ufw allow 80/tcp >/dev/null
ufw allow 443/tcp >/dev/null
ufw --force enable >/dev/null
ufw status | sed -n '1,12p'

if command -v docker >/dev/null 2>&1; then
    info "已存在 Docker，跳过 Engine 安装"
else
    info "按 Docker 官方 apt 源安装 Engine 与 Compose 插件"
    install -m 0755 -d /etc/apt/keyrings
    curl -fsSL "https://download.docker.com/linux/${ID}/gpg" -o /etc/apt/keyrings/docker.asc
    chmod a+r /etc/apt/keyrings/docker.asc
    printf 'deb [arch=%s signed-by=/etc/apt/keyrings/docker.asc] https://download.docker.com/linux/%s %s stable\n' \
        "$(dpkg --print-architecture)" "$ID" "$VERSION_CODENAME" \
        > /etc/apt/sources.list.d/docker.list
    apt-get update -y
    apt-get install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
fi

info "启用 Docker 开机启动"
systemctl enable --now docker
docker compose version >/dev/null || die "Docker Compose 插件不可用；请检查安装日志"

info "把 $DEPLOY_USER 加入 docker 组（重新登录后生效）"
usermod -aG docker "$DEPLOY_USER"

info "准备 $APP_DIR"
install -d -m 0755 -o "$DEPLOY_USER" -g "$DEPLOY_USER" "$APP_DIR"
# 上传解包通常以 root 进行，这里把已有文件一并交给部署用户，避免后来 deploy.sh 读写失败。
chown -R "$DEPLOY_USER":"$DEPLOY_USER" "$APP_DIR"

cat <<EOF

完成。接下来由你执行：
  1. 退出 SSH 重新登录，使 docker 组生效（或执行 newgrp docker）。
  2. 把源码放到 $APP_DIR（不要带 .secrets、work、.tools、node_modules、target、dist）。
  3. cd $APP_DIR && cp .env.example .env && 填写 SITE_ADDRESS 与 ACME_EMAIL。
  4. bash deploy/production/deploy.sh

提醒：云厂商安全组也要放行 22/80/443；不要把 3306、8080、18000 暴露到公网。
EOF