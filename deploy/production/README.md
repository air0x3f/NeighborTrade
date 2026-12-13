# 生产部署脚本

逐条命令和验收步骤见 [服务器部署手册](../../docs/deployment/服务器部署手册.md)。这里只列文件用途。

| 文件 | 用途 |
|---|---|
| `compose.prod.yml` | 叠加在根 `docker-compose.yml` 之上：增加 Caddy 入口、日志轮转、真实客户端 IP |
| `Caddyfile` | 域名与自动 HTTPS；`SITE_ADDRESS`/`ACME_EMAIL` 来自根目录 `.env` |
| `nginx-realip.conf` | 挂进前端容器，让 `limit_req` 按真实来源 IP 计数 |
| `check-host.sh` | 服务器只读体检：系统、架构、内存、磁盘、端口、出网、时钟、域名解析；`install-host.sh` 会先调用它 |
| `install-host.sh` | Ubuntu 一次性初始化：Docker Engine、Compose、python3、UFW |
| `deploy.sh` | 预检 → 生成密钥 → 构建启动 → 冒烟测试 |
| `stop.sh` | 停止容器，保留卷与密钥（替代 `down -v`） |
| `backup.sh` | 数据库 + 商品图片 + SHA256SUMS，按份数轮转 |
| `restore.sh` | 校验后恢复数据库与图片，必须加 `--yes` |
| `healthcheck.sh` | 公网巡检：HTTPS、接口、证书、容器、磁盘 |
| `export-images.ps1` | 在 Windows/Docker Desktop 导出离线镜像包，供服务器导入；**必须保存为 UTF-8 BOM**，否则 PowerShell 5.1 读中文会报语法错误 |
| `compose.small.yml` | 2 GB 内存机器的降配覆盖（`deploy.sh --small` 自动叠加） |
| `lib.sh` | 以上脚本共用的路径、Compose 参数与工具函数 |

本地（无服务器）可先跑：

```bash
python3 scripts/test_production_preflight.py   # 预检逻辑单测，不需要 Docker 守护进程
SITE_ADDRESS=trade.example.com ACME_EMAIL=you@example.com \
  docker compose -f docker-compose.yml -f deploy/production/compose.prod.yml config --quiet
```