# 生产部署本机演练记录

实际执行日期：2026-12-13。执行环境：Windows 11 + Docker Desktop（Engine 29.10.1，Linux 容器模式），隔离项目名 `neighbortrade_rehearsal`，前端端口 18001，`SITE_ADDRESS=localhost`（使用 Caddy 内部 CA，未申请真实证书）。

这份记录只证明**配置与脚本在本机可跑通**。真实公网部署已于 2026-12-14 在阿里云香港 ECS 上完成，见[公网部署记录](public-deployment.md)；本文件保留的是上云之前的本机验证过程与当时发现的问题。

## 方法

使用与生产完全相同的两个 Compose 文件（根 `docker-compose.yml` + `deploy/production/compose.prod.yml`），并以独立项目名启动，避免影响本机 18000 的演示栈。数据库为全新空库，由 `migrate` 容器执行 V1–V10 迁移。

```bash
COMPOSE_PROJECT_NAME=neighbortrade_rehearsal SITE_ADDRESS=localhost FRONTEND_PORT=18001 \
  bash deploy/production/deploy.sh --prebuilt --skip-preflight
```

第一次演练时本机拉取官方 `caddy:2-alpine` 失败（镜像站 blob 域名握手超时），临时用同版本 Caddy 2.11.9 官方 Linux 二进制构建了等价镜像完成验证。随后官方镜像可以正常拉取，已用官方 `caddy:2-alpine`（v2.11.9，含 Light Code Labs 镜像标签）重跑整套流程，结果一致。Caddyfile 另用 Caddy 2.11.9 的 `caddy validate` 校验为 Valid configuration。

## 结果

| 项目 | 结果 |
|---|---|
| 启动顺序 | db 健康 → migrate 退出码 0 → backend 健康 → frontend 健康 → edge 启动 |
| deploy.sh | 密钥准备、Compose 校验、启动、迁移等待、冒烟测试全部通过，退出码 0 |
| HTTP→HTTPS | `GET http://localhost/healthz` 返回 308，Location 指向 HTTPS |
| HTTPS 健康页 | 200 |
| 分类接口 | `{"code":"OK",...}` |
| SPA 回退 | `/trades/123` 返回含 `id="app"` 的页面 |
| 鉴权边界 | `/api/my/products`、`/api/my/waitlist`、`/api/assistant/status` 均 401 |
| 项目冒烟脚本 | `smoke_stack.py` PASS（分类查询、3 条 SPA 路由、3 项鉴权） |
| 真实客户端 IP | 前端访问日志记录 172.20.0.1（真实来源），而非 Caddy 容器 172.20.0.4 |
| 伪造 X-Forwarded-For | 携带 `203.0.113.99` 的请求，前端日志仍为真实来源，未被透传 |
| healthcheck.sh | 跳转、容器状态、migrate 退出、磁盘解析正确；两条 HTTPS 检查因 Windows curl 使用系统证书库、不认内部 CA 而失败，端点本身 `curl -k` 返回 200 |
| 官方入口镜像 | 使用官方 `caddy:2-alpine` 重跑，入口命令为 `caddy run --config /etc/caddy/Caddyfile --adapter caddyfile`，HTTPS 与代理行为一致 |
| 降配配置 `--small` | 容器实际内存上限：db 672 MB、backend 640 MB、frontend 64 MB、edge 96 MB |
| 证书落盘 | 卷 `caddy_data` 内生成 `pki/authorities/local/root.crt`；重建 edge 容器后仍复用同一证书 |

## 备份与恢复演练

| 步骤 | 结果 |
|---|---|
| 写入标记表 `drill_marker` | 1 行 |
| 无 `--yes` 执行 restore.sh | 拒绝执行 |
| backup.sh | 生成 `neighbortrade_dev.sql.gz`（26 KB）与 `product_images.tar.gz`，附 SHA256SUMS |
| 备份内容 | dump 中含 `drill_marker` |
| 删除标记表后 restore.sh --yes | 校验和通过，停止前端/后端/edge，导入数据库，重启并通过冒烟测试 |
| 恢复后查询 | 标记表恢复，1 行 |
| 连续两次 backup.sh --keep 1 | 只剩 1 份备份 |

## 本轮发现并修复的缺陷

1. **edge 未加入 web 网络**：Caddy 落在默认网络，解析不到 frontend，所有路径 502，Caddy 日志为 `lookup frontend: i/o timeout`。已修正，并在 `production_preflight.py` 增加网络交集检查与两条单测。
2. **证书落盘位置依赖基础镜像环境变量**：未设置 `XDG_DATA_HOME`/`XDG_CONFIG_HOME` 时，证书可能写进容器临时层，容器重建即重新签发，长期会撞上 Let's Encrypt 的频次限制。已在 Compose 中显式固定到挂载卷，并在重建容器后验证证书仍可用。
3. **脚本可移植性**：`install -d -m 0700` 在非 POSIX 环境会因 chmod 失败中断，改为 `mkdir -p` 加容错 `chmod`；`lib.sh` 支持 `COMPOSE_PROJECT_NAME`，便于同机隔离演练。

## 上传包完整性演练

服务器拿到的是 `git archive` 导出的源码包，不含 `.secrets`、`work` 与本机配置。为确认它不是“少文件”的半成品：

1. 从当前 HEAD 导出 `tar.gz`，用 GNU tar `--strip-components=1` 解包到空目录：564 个文件，中文文件名完好。
2. 在该目录执行 `prepare_secrets.py`：4 个密钥正常生成。
3. 在同一目录执行 `production_preflight.py`：端口、网络、域名、密钥、磁盘全部 OK，只有 2 条预期警告（无 `.git` 仓库、`.secrets/assistant` 尚未创建）。
4. `docker compose config --quiet`：解析通过。

结论：上传包自足，不依赖本机任何残留文件。

注意：Windows 自带 `bsdtar` 解带中文文件名的归档时会报 `Invalid empty pathname`，这是本机工具的编码问题；服务器上的 GNU tar 解包正常，因此上传格式用 `tar.gz` 而不是 zip。

## 异常路径验证

正常流程通过不代表异常场景安全。以下三条都在隔离副本或独立项目名中实测，未触碰真实 `.secrets` 与本机演示栈。

| 场景 | 预期 | 实测结果 |
|---|---|---|
| 已存在 MySQL 数据卷、但本机缺少原 `.secrets` 密钥 | 拒绝启动、不创建容器、不生成新密钥 | 通过：退出码 1，提示恢复密钥或换 `COMPOSE_PROJECT_NAME`，并明确禁止 `down -v`；`docker ps -a` 无新容器，副本内未生成 `.secrets` |
| `edge` 容器停止后执行 `healthcheck.sh` | 退出码 1，且能指出是 edge | 通过：HTTP/HTTPS/接口三项 FAIL，容器行报 `edge 未运行（exited）` |
| `backend` 停止后执行 `backup.sh` | 明确拒绝，不产生半份备份 | 通过：退出码 1，提示先执行 `deploy.sh` |

## 演示数据流程演练

手册第 9 节要求部署后创建五个演示身份和样例商品。这条路径在源码副本里用独立项目名 `neighbortrade_demo`、端口 18003 实跑了一遍（先 `prepare_secrets.py`，再起基础栈，不含 edge）：

| 步骤 | 结果 |
|---|---|
| `create_demo_accounts.py` | 通过：买家、卖家、审核员、两名独立管理员共 5 个身份，密码写入副本的 `.secrets/demo-accounts.json` |
| `seed_demo_products.py` | 通过：5 件明确标注的示意商品，4 件上架、1 件待审核；官方日历来源校验也成功 |

**发现的问题**：连续执行两个脚本时，`/api/auth/login` 触发前端 Nginx 限流（2 次/秒、突发 5）返回 429，样例商品创建中断。这不是配置错误，而是限流在正常工作——但答辩当天连着跑两个脚本必然遇到。已在 `demo_endpoint.open_with_retry` 统一加入 429 退避重试，两个脚本共用，复测通过。

注意：`seed_demo_products.py` 会把日历校验结果写入 `docs/quality/calendar-runtime-verification.json`，在服务器上执行会改动该文件，不要把它当作源码变更提交。

## 服务器初始化脚本的本机验证

`install-host.sh` 需要 root、systemd 与真实 apt，本机无法完整执行。用 Ubuntu 22.04 容器加桩命令（`apt-get`、`systemctl`、`usermod`、`ufw`、`docker` 均为空实现）验证了脚本自身的控制流：

| 检查项 | 结果 |
|---|---|
| root 登录、`ubuntu` 用户不存在 | 自动创建用户，并把 `/root/.ssh/authorized_keys` 复制为 `ubuntu:ubuntu 600` |
| 以 root 解包到 `/opt/neighbortrade` 的文件 | `chown -R` 转交部署用户，原有 root 文件归属变为 ubuntu |
| 重复执行 | 退出码 0，不重复建用户、不重复装 Docker |
| 真实 apt 安装 Docker、systemd 启用、UFW 生效 | **未验证**，必须在真实服务器上确认 |

## 更新路径验证

以后的版本更新是 `git pull` 后重跑 `deploy.sh`，也就是在已有部署上再执行一次。这条路径单独测过：

| 检查项 | 结果 |
|---|---|
| 同一套栈连续执行两次 `deploy.sh --prebuilt` | 两次退出码均为 0 |
| 第二次冒烟测试 | 通过（分类查询、SPA 回退、三项鉴权） |
| 容器是否被重建 | 未重建，容器 ID 与第一次一致 |
| 数据卷 | `mysql_data`、`product_images`、`caddy_data`、`caddy_config` 四个全部保留 |

演练用的是 `--prebuilt`（不构建）；带 `--build` 时语义相同，只是多一步镜像构建，服务器首次构建耗时另计。

## 未验证

- 真实域名解析与 Let's Encrypt 签发、续期（需要公网 80/443 与域名）。
- 公网入口、跨网络与手机移动网络验收。
- 服务器上的镜像构建耗时与内存占用；2 核 4 GB 是否足够仅按经验建议，未实测。2 GB 机器的降配上限已在本机验证，但真实 2 GB 环境下的稳定性未测。
- 官方 `caddy:2-alpine` 已重跑验证，但本机 TLS 仍是 Caddy 内部 CA，**Let's Encrypt 公网签发与续期未验证**。
- 备份与图片归档非原子，恢复后最近上传的图片需人工核对。