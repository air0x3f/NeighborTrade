# NeighborTrade（邻里易物）

交付文件统一放在本项目根目录的 `交付资料` 文件夹；先看其中 `00-文件导航.md`。详见[文件目录说明](docs/delivery/文件目录说明.md)。后续工作全部在本项目目录下进行。

S26051405 孙鹏 · 个人项目。当前开发版为 **V11-B**，Flyway V11。新增收藏、足迹与隐私设置、搜索历史、热搜与补全、价格和发布时间筛选、浏览与收藏计数、分享卡、相似推荐、降价通知和卖家经营分析。

本项目于 2026-12-13 首次纳入 Git。克隆后从本页的启动命令开始，交付资料另行提供。[版本管理与核验方法](docs/delivery/Git版本核验.md)

已实现：出售/赠送/交换独立选择与筛选、商品图片和审核、普通预约、完整一件换一件、不可变快照、版本化约定、协商取消、双方完成与评价、站内通知、案件举证与责任决定、申诉/新证据多轮复审、处罚独立复核、账号关联人工审查及受限账号救济。已完成物品可复制文字资料为新ID草稿，重新审核上架，原历史保留。

V10 追加商品候补、线下交接日程防冲突、签到和未到场复核、同卖家组合预约，以及案件领取与转交。见 [V10 架构补充](docs/architecture/trade-coordination-v10.md)。

## 启动 V11-B

安装 Docker Desktop（Linux 容器）和 Python 3.10+。首次构建需要网络。在项目根打开 PowerShell。每次新开终端先设定这两个进程变量。不要复用其他项目的卷或密钥。

```powershell
$env:COMPOSE_PROJECT_NAME = 'neighbortrade-v11b'
$env:FRONTEND_PORT = '18011'
python scripts/run_stack.py up
python scripts/run_stack.py status
```

打开 http://127.0.0.1:18011/ 。导航进入我的收藏、浏览足迹或我的发布，商品详情可分享、订阅降价和查看相似物品。首次全新部署需要样例时依次运行 python scripts/create_demo_accounts.py 和 python scripts/seed_demo_products.py。本轮演示环境已经初始化，无需重复执行。凭据仅保存在本机 .secrets/demo-accounts.json，不进仓库。停止用 python scripts/run_stack.py stop，保留卷。

## 当前验证

- Windows 后端 489 项，485 通过，0 失败，0 错误，4 项符号链接测试跳过。该类在独立 Linux 容器 15/15 通过，单列统计。JaCoCo 行 85.73%，分支 65.80%。前端 92/92，严格类型检查与正式构建通过。
- MySQL 8.4.13 完成 V10 升级及 V1 至 V11 新库迁移。55 张业务表、591 列、120 个外键、204 个 CHECK、12 个生成列。运行时 OpenAPI 139 条路径、153 个操作。
- [本机八条流程与截图](docs/quality/v11b-verification.md) · [回归](docs/quality/v11b-regression-report.md) · [验收矩阵](docs/quality/v11b-acceptance-checklist.md)
- [变更记录](CHANGELOG.md) · [架构专题](docs/architecture/product-engagement-v11b.md) · [数据字典](docs/architecture/数据字典-全部55表.md) · [增量接口](docs/api/v11b.md) · [交接](docs/delivery/V11-B交接.md) · [迭代规划](docs/roadmap/PROJECT_ROADMAP.md)
- 历史记录按版本留存，见 [V11-A](docs/quality/v11a-ui-polish.md)、[12 月 13 日验证](docs/quality/2026-12-13-verification.md)、[V10](docs/quality/trade-coordination-verification.md)。

部署：[本地说明](docs/deployment/README.md) · [服务器部署手册](docs/deployment/服务器部署手册.md)；用户：[使用说明](docs/user/使用说明.md)；管理员：[操作说明](docs/admin/管理员操作说明.md)；API：[完整契约](docs/api/openapi.yaml)；[架构与 23 份 ADR](docs/architecture/架构设计说明书.md)。

录制与提交按[本人操作与提交指南](docs/delivery/本人操作与提交指南.md)执行。已有构建产物的本机启动与读负载结果见[运行实测](docs/quality/local-runtime-probe.md)。

当前只有IN_APP，无支付托管、邮件/短信发送或实物鉴真。公网服务器和TLS、本人口播连续录屏、教师审批/本人签署及真实长期Git过程记录仍需真实完成，不能由工具补造。当前源码可本机演示，尚不称为课程全部提交条件已经满足。

源码包排除`.secrets`、`work`、`.tools`、`node_modules`、`target`、`dist`及本机配置和凭据。首次安装依赖耗时受网络影响，没有全新网络10分钟冷启动计时证据。
