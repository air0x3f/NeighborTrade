# 公网部署记录（首次真实部署）

执行日期：2026-12-14。这是本项目第一次在真实公网服务器上部署，此前只有本机演练。

## 环境

| 项 | 值 |
|---|---|
| 服务器 | 阿里云 ECS，**中国香港 B** 地域，实例 `i-j6c5yt128wpq8jjj74t` |
| 规格 | 2 vCPU / 2 GiB / 40 GiB ESSD Entry（MemTotal 实测 1736 MB） |
| 系统 | Ubuntu 22.04.5 LTS，内核 5.15 |
| 试用 | 免费试用至 2027-03-14（300 元额度，¥0.167/小时） |
| 访问地址 | `https://neighbortrade.bond`（自有域名，2026-12-14 完成实名后由过渡地址切换） |
| 部署方式 | `deploy.sh --small --prebuilt`（镜像在服务器上构建，未使用离线包） |

**域名**：先以公共通配域名 `47-242-84-139.sslip.io` 完成首次部署并拿到真实证书；随后购买了 `neighbortrade.bond`，完成注册局实名与 A 记录后，改 `.env` 的 `SITE_ADDRESS` 并重建 edge，Caddy 自动为新域名签发 Let's Encrypt 证书。切换过程未停机，旧地址在切换后不再保留证书。

## 部署过程

1. `check-host.sh` 体检 → 发现内存判定阈值错误（见下）
2. 加 2 GB swap（2 GiB 机型必需）
3. `install-host.sh ubuntu` → 装 Docker 29.10.2、Compose v5.8.1、UFW、创建 `ubuntu` 用户并转交 `/opt/neighbortrade`
4. 顺序构建 `backend` / `frontend` / `db` 三个镜像（2 核机器，逐个构建避免 OOM）
5. `deploy.sh --small --prebuilt` → 迁移、后端、前端、Caddy 依次就绪
6. `create_demo_accounts.py` + `seed_demo_products.py` → 5 个演示身份、5 件示意商品
7. `backup.sh` → 首次备份 104 KB

## 验证结果

服务器侧 `healthcheck.sh` 全部通过：

```
[OK] HTTP 已跳转到 HTTPS（308）
[OK] HTTPS /healthz 返回 200
[OK] 分类接口与后端链路正常
[OK] 证书 7 天内不过期（到期：Mar 14 02:33:20 2027 GMT）
[OK] backend / db / edge / frontend 运行中，migrate 已按预期退出
[OK] 项目分区剩余 28.5 GB
巡检通过。
```

从**外部网络**（Windows 本机，非服务器）复验：

| 检查 | 结果 |
|---|---|
| `https://<域名>/` 首页 | 200，返回含 `id="app"` 的 SPA 页面（460 字符） |
| `/healthz` | 200 |
| `/api/categories/tree` | 200，`{"code":"OK",...}` |
| `/trades/123` SPA 回退 | 200 |
| 未登录 `/api/my/products` | 401 |
| **公网登录演示账号** | 成功，返回 303 字符的 accessToken |
| 带令牌 `/api/my/products` | 200，`{"code":"OK"}` |
| 证书 | `CN = neighbortrade.bond`，Let's Encrypt 签发，有效期至 2027-03-14，Caddy 自动续期 |

## 部署中发现并修复的缺陷

1. **2 GiB 机型被误判为内存不足**：`check-host.sh` 阈值写的是 1792 MB，而标称 2 GiB 的机器 `MemTotal` 实际是 1736 MB（内核与虚拟化预留），导致所有 2 GB 机型直接 FAIL。已改为 1700 MB 判定，提交 `4ba2c8b`。
2. **UFW 与 Docker 规则集错位**：`install-host.sh` 在 Docker 启动之后才 `ufw enable`，结果外网访问 80 端口三次只通一次、TCP 握手要 3 秒（443 不受影响）。`ufw reload` 重建规则集后 4/4 稳定在 0.1 秒。已把脚本顺序改为**先配 UFW 再启动 Docker**，提交 `924af8a`。

## 已知问题

- **80 端口从部分网络间歇不可达**：443 稳定 100%，80 约 1/3 成功率，服务器自测与 Caddy 日志均显示 308 正常。判断为链路层对该 IP 80 端口的不稳定，非配置问题。影响首次用 `http://` 访问的跳转；由于响应带 HSTS，浏览器访问过一次 HTTPS 后会自动升级。
- **`sslip.io` 只是过渡地址**，交付时应换成自有域名。
- 2 GiB + 2 GiB swap 下 `--small` 常驻上限约 1.44 GB，余量不大；若后续加功能应升配到 4 GiB。

## 未完成

- 自有域名与备案（香港地域免 ICP 备案，但域名本身需实名）
- 手机移动网络的外部验收（需本人操作并截图）
- 定时备份的 crontab
- 试用到期前的数据迁移或续费决策（2027-03-14）