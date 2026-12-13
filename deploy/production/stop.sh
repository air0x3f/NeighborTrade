#!/usr/bin/env bash
# 停止容器但保留数据卷与密钥。恢复用 deploy.sh。永远不要用 down -v 代替本脚本。
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/../.."
# shellcheck source=lib.sh
. deploy/production/lib.sh

require_docker
info "停止容器（数据卷、镜像与 .secrets 保持不变）"
compose stop
compose ps
info "再次启动：bash deploy/production/deploy.sh --prebuilt"