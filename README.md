# NeighborTrade（邻里易物）

## V20 最终集成

[启动与恢复](docs/delivery/V20交接.md) · [用户与管理](docs/delivery/V20操作.md) · [演示](docs/delivery/V20答辩.md) · [验收](docs/quality/v20-verification.md)。独立部署使用 18021，修复未知资源误报 500。以下为历史版本。

## V19 质量候选

[第二轮专项复验](docs/quality/v19-r1.md)补充登录接口对照、消息恢复、移动端、导出与百炼联调。最终发布结果见交付目录 17-V19-R1。

[启动和演示](docs/delivery/V19交接.md) · [历史追踪](docs/quality/v19-trace.md) · [本轮验证](docs/quality/v19-verification.md)。默认回环端口 18020。

## V18 安全与隐私

在根目录执行 `python scripts/v18.py up` 和 `python scripts/v18.py demo`。入口为脚本打印的回环地址，优先 http://127.0.0.1:18019/safety 。仅本地隔离收件箱。账号清理默认关闭。[操作手册](docs/user/使用说明.md) · [架构与数据边界](docs/architecture/v18.md) · [验收矩阵](docs/quality/v18-acceptance-checklist.md) · [交接](docs/delivery/V18交接.md)

## V17 R1 · 2026-12-24

[运营复验记录](docs/quality/v17-r1.md)补充两个自然日逐格对账、七日成熟期和管理员撤权后下载检查。本次只增加测试和说明，数据库仍为 Flyway V18。

## V17 运营管理与数据看板

运行 `python scripts/v17.py up` 和 `python scripts/v17.py demo`，按输出地址登录。管理或运营身份可进入 /operations，个人举报在 /my/reports。演示前先读[交接](docs/delivery/V17交接.md)、[九项实测](docs/quality/v17-acceptance-checklist.md)、[运营口径](docs/quality/v17-metrics.md)及[五视图](docs/architecture/v17.md)。本轮为独立分支，冻结版本记录在下方。

## V16 图文草稿增补

[百炼本机配置与复演](docs/deployment/V16-百炼接入.md)。文字草稿和图片推测分别授权。看图只提供只读提示，不能填入商品字段。[百炼实测与局限](docs/quality/v16-evaluation.md)记录了键盘文字和图书示意图的冲突测试。

## V16 辅助发布、搜索与挂牌参考

[操作指南](docs/user/使用说明.md) · [架构与边界](docs/architecture/v16.md) · [验收矩阵](docs/quality/v16-acceptance-checklist.md) · [交接](docs/delivery/V16交接.md)

运行 python scripts/v16.py up 后执行 python scripts/v16.py demo，默认 http://127.0.0.1:18017/ 。未配置模型时可使用规则整理、搜索及挂牌参考。已配置时，两种模型操作独立授权，调用可能计费。

交付文件统一放在本项目根目录的 `交付资料` 文件夹；先看其中 `00-文件导航.md`。详见[文件目录说明](docs/delivery/文件目录说明.md)。后续工作全部在本项目目录下进行。

S26051405 孙鹏 · 个人项目。当前版本 **V16**，Flyway V17。[双向匹配与多件换物](docs/architecture/v15.md)。[校园社区、附近商品与面交核销](docs/architecture/v14.md)。[交付方式与历史分页](docs/architecture/v13r1.md)。新增正式出价和多轮还价、组合优惠、求购求换、成交快照、凭证和议价分析。沿用私聊、图片与商品卡片、交易进度、跨端同步、聊天举报和案件举证。[双用户演示](docs/user/双用户演示.md) · [通信协议](docs/api/websocket-protocol-v12.md) · [性能实测](docs/quality/v13r1-concurrency-report.md)。可从商品详情进入卖家主页，关注上新，在交易完成后进行双盲评价、回复和追加。头像先审后公开，私人资料与治理记录独立保留。保留 V11-B 的商品发现、互动和经营分析能力。

本项目于 2026-12-13 首次纳入 Git。克隆后从本页的启动命令开始，交付资料另行提供。[版本管理与核验方法](docs/delivery/Git版本核验.md)

已实现：出售/赠送/交换独立选择与筛选、商品图片和审核、普通预约、一换一和多件换物、不可变快照、版本化约定、协商取消、双方完成与评价、站内通知、案件举证与责任决定、申诉/新证据多轮复审、处罚独立复核、账号关联人工审查及受限账号救济。已完成物品可复制文字资料为新ID草稿，重新审核上架，原历史保留。

V10 追加商品候补、线下交接日程防冲突、签到和未到场复核、同卖家组合预约，以及案件领取与转交。见 [V10 架构补充](docs/architecture/trade-coordination-v10.md)。

## 启动 V16

启动 Docker Desktop 的 Linux 容器引擎，在本仓库根目录的 PowerShell 运行以下两行。要求 Python 3.10+，首次构建需要网络。

```powershell
python scripts/v16.py up
python scripts/v16.py status
```

打开 [邻里易物](http://127.0.0.1:18017/)。如有端口冲突，以脚本输出和 .secrets/v16/port 为准。原 18016 保留给 V15，18015 保留给 V14。原 18024 保留给 V13-R1。原 18014 继续使用原 V13 源码。全新部署可执行一次 `python scripts/v16.py demo`，本机凭据仅见 `.secrets/v16/demo-accounts.json`。停止使用 `python scripts/v16.py stop`，数据继续保留。旧版 18013 配套 v12.0.0，18012 仅配套 v11.3.0，18011 仅配套 v11.2.0 源码运行，不要把本版接入旧卷。

## 当前验证

- 真实 MySQL 8.4.13 升级与全新迁移均到 V17。88 表，893 列，197 外键，265 个 CHECK，15 个生成列。运行时 OpenAPI 211 条路径、242 个操作。
- [验收矩阵](docs/quality/v16-acceptance-checklist.md) · [浏览器记录与截图](docs/quality/v16-verification.md) · [测试统计](docs/quality/v16-regression-report.md) · [可见性矩阵](docs/architecture/v14.md)
- [版本交接](docs/delivery/V16交接.md) · [架构专题](docs/architecture/v16.md) · [数据字典](docs/architecture/数据字典-全部88表.md) · [接口](docs/api/v16.md) · [迭代规划](docs/roadmap/PROJECT_ROADMAP.md) · [变更](CHANGELOG.md)
- [历史版 V11-C](docs/delivery/V11-C交接.md) · [V11-B](docs/delivery/V11-B交接.md)
- 历史记录按版本留存，见 [V11-A](docs/quality/v11a-ui-polish.md)、[12 月 13 日验证](docs/quality/2026-12-13-verification.md)、[V10](docs/quality/trade-coordination-verification.md)。

部署：[本地说明](docs/deployment/README.md) · [服务器部署手册](docs/deployment/服务器部署手册.md)；用户：[使用说明](docs/user/使用说明.md)；管理员：[操作说明](docs/admin/管理员操作说明.md)；API：[完整契约](docs/api/openapi.yaml)；[架构与 ADR](docs/architecture/架构设计说明书.md)。

录制与提交按[本人操作与提交指南](docs/delivery/本人操作与提交指南.md)执行。已有构建产物的本机启动与读负载结果见[运行实测](docs/quality/local-runtime-probe.md)。

当前只有IN_APP，无支付托管、邮件/短信发送或实物鉴真。公网服务器和TLS、本人口播连续录屏、教师审批/本人签署及真实长期Git过程记录仍需真实完成，不能由工具补造。当前源码可本机演示，尚不称为课程全部提交条件已经满足。

源码包排除`.secrets`、`work`、`.tools`、`node_modules`、`target`、`dist`及本机配置和凭据。首次安装依赖耗时受网络影响，没有全新网络10分钟冷启动计时证据。
