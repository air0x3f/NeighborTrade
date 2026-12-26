# 本地部署与验证

## V19 独立运行

[本轮部署和恢复](../delivery/V19交接.md)。沿用 Flyway V19。测试库与演示库分别部署。

## V18 本机隔离

执行 `python scripts/v18.py up`，再执行 demo、status 或 stop。V18 使用 neighbortrade-v18、.secrets/v18 和独立卷。若默认网络池耗尽，仅在确认私有 /27 未被占用后设置 NT_V18_NETWORK。演示专属 deploy/v18-local.yaml 使用临时邮件目录，勿用于公网部署。正式环境无邮件渠道时保持关闭，勿启用 NT_DISPOSABLE_LOGIN。参见[升级演练](../database/v18.md)。

## V17 本版入口

在仓库根目录执行 `python scripts/v17.py up`、`python scripts/v17.py status` 和 `python scripts/v17.py demo`。运行端口默认 18018，冲突时以启动器输出为准。使用 `python scripts/v17.py stop` 停止，重新 up 保留同卷数据。Docker 默认地址耗尽时，先核对网络占用，再为首次 up 设置 NT_V17_NETWORK 为一个空闲私网 /27。已选网络保存在本版密钥目录。详见[交接](../delivery/V17交接.md)。

## V16 图文模型可选配置

参阅[北京地域百炼接入步骤](V16-百炼接入.md)。新增服务端开关 neighbortrade.listing.vision，默认为 false。下文 10 次以内指新进程的默认配置示例，发布助手的图文和核实提示共享限额。

## V16 辅助发布、搜索与挂牌参考

Windows 运行 Docker Desktop，项目根目录执行 python scripts/v16.py up、python scripts/v16.py demo、python scripts/v16.py status。停止用 python scripts/v16.py stop。默认 18017，冲突时查看 .secrets/v16/port。仅当前实例使用 .secrets/v16/assistant/assistant.properties。默认不需要模型。

服务端配置模板如下。保持空白为本地模式。获授权后按实际供应商填写兼容基础地址、模型与凭据，核对服务费用，再设定单进程最大尝试次数并重启后端。原问答使用同一模型参数，calls 由核实项、文字草稿和图片观察共享。关闭时设 0 并重启。不得向仓库提交本机配置。

~~~properties
neighbortrade.assistant.base-url=
neighbortrade.assistant.model=
neighbortrade.assistant.api-key=
neighbortrade.listing.calls=0
neighbortrade.listing.vision=false
~~~

无密钥时检查 /api/assistant/listing/status 的 text 和 vision 均关闭。真实验证须用授权的演示物品，在发布页选择本次同意，核实项检查 REMOTE 与合法 topic。草稿与看图请按[独立复演步骤](V16-百炼接入.md)核对字段。不要把 RULE 回退当作服务正常。

## V15 · 本机独立栈

Docker Linux 引擎启动后在项目根目录执行 python scripts/v15.py up，随后 demo 和 status。独立项目 neighbortrade-v15，默认回环端口 18016，冲突时采用 .secrets/v15/port。停止用 python scripts/v15.py stop，保留卷。[数据库恢复](../database/v15.md)。

## V14 · 隔离部署

在根目录执行 python scripts/v14.py up，随后 demo 和 status。独立项目 neighbortrade-v14，首选回环 18015。stop 保留卷。升级与回退见[数据库操作](../database/v14.md)。旧版本端口仅服务对应代码。

## V13-R1

使用 python scripts/v13r1.py up 和 status，默认 18024。独立卷及密钥位于本版 Compose 项目与 .secrets/v13r1。只读状态不需要导入数据库。升级前参阅[备份与恢复](../database/v13r1.md)。 [交接与复演](../delivery/V13-R1交接.md)

以下为原阶段材料。

**V13 更新**　产品 V13 使用 python scripts/v13.py up，独立项目 neighbortrade-v13，宿主端口 18014。 [操作和版本边界](../delivery/V13交接.md)

---

以下保留原版本记录。

## V12 · 2026-12-19

运行 python scripts/v12.py up，再运行 python scripts/v12.py status。入口 http://127.0.0.1:18013/ 。[配置、排错和恢复](websocket-deployment.md)。

---

## V11-C 本机启动

启动 Docker Desktop 的 Linux 引擎，在项目根目录执行以下命令。

```powershell
python scripts/v11c.py up
python scripts/v11c.py status
curl.exe -I http://127.0.0.1:18012/
```

项目名 neighbortrade-v11c，独立卷、镜像标签与 .secrets/v11c/。db、backend、frontend 均应 healthy，migrate 为一次性任务，正常结束即可。全新环境首次需要样例时运行 python scripts/v11c.py demo，本机已有样例，重启不必重复。停止仅运行 python scripts/v11c.py stop。端口占用先查进程归属，不切换到其他实例。升级前先读[备份与恢复](../database/v11c-migration.md)。

## 历史环境与通用说明

下文的 V11-B 环境仅适用于 v11.2.0 源码。

本机 V11-B 已使用隔离项目 neighbortrade-v11b 与 http://127.0.0.1:18011 ，请按[交接步骤](../delivery/V11-B交接.md)设置进程环境变量后再执行命令。已有演示账号与商品的环境只需 up 和 status。下列默认端口和初始化命令仅适用于全新部署。不要把其他项目的卷关联到此检出目录。

公开商品图片单独限流，每 IP 每秒 30 次，突发 60。其他 API 保留每秒 15 次、突发 30。登录注册保留每秒 2 次、突发 5。前端和二维码均经同源网关。上线前用 HTTPS 复测复制及系统分享。

公网服务器部署（Caddy 自动 HTTPS、备份、巡检）见[服务器部署手册](服务器部署手册.md)和 `deploy/production/`；已在服务器上操作时，直接照[部署当天操作卡](部署当天操作卡.md)敲命令。本文只覆盖本机 Compose 演示。

在本项目根目录使用Docker Desktop Linux容器模式和Python3.10+：

```text
python scripts/run_stack.py up
python scripts/create_demo_accounts.py
python scripts/seed_demo_products.py
python scripts/run_stack.py status
```

脚本会校验已存在容器的工作目录。如果已有 MySQL 数据卷而原凭据缺失，请先恢复对应的 .secrets 文件。不要用新生成的密码尝试接管旧卷。

若同一台机器要从新克隆运行独立演示，可在新目录的同一 PowerShell 窗口先设置以下两个进程变量，再运行以上命令。请确认项目名及端口未被占用。原项目仍使用默认设置。

    $env:COMPOSE_PROJECT_NAME = "neighbortrade_review"
    $env:FRONTEND_PORT = "18001"

此时访问 http://127.0.0.1:18001 。演示初始化会核对指定端口与运行中容器是否一致。停止时使用同一组变量。各克隆仍共享本机镜像标签，避免并行构建不同版本。

默认打开 http://127.0.0.1:18000。只有前端映射回环18000，不映射主机数据库端口。五个演示身份（买家、卖家、审核员和两名独立管理员）的随机密码在本机.secrets/demo-accounts.json；不得提交或公开。样例商品明确标记为示意用途，不是真实交易。seed脚本亦核验固定官方日历来源，网络失败不修改业务期限。

停止使用python scripts/run_stack.py stop，保留卷与原密钥。禁止用down -v修复启动失败。首次下载依赖需要网络，没有全新机器10分钟内启动的计时承诺。

本轮目标为 V11，V1–V10 保持字节不变。V11 新增八张商品互动表。V10 增加候补、交接事件、组合预约和案件分派的结构。运行账号获 55 张业务表的 DML 权限，迁移身份由独立的迁移容器使用。Shell 脚本使用 LF，换行规则由 `.gitattributes` 固定。

2026-12-10 使用本项目 Docker Compose 验证 V10 迁移、健康检查、站内路由和普通用户、管理员的 API 权限。历史浏览器全流程录制证据对应 V9，历史 V10 验证记录见 `docs/quality`。

原生3308测试只使用neighbortrade_backend_test及TEST_DB_*、TEST_FLYWAY_DB_*、JWT_SECRET；原生neighbortrade_dev仍是旧V7，未获准升级，不能用新后端直接启动它。主机MySQL80/3306不操作。

正式契约见docs/api/openapi.yaml。远程CI、TLS公网部署、灾备恢复与持续性能测试尚无验证。完整记录见docs/quality/release-verification.md。
