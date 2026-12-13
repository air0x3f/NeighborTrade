# NeighborTrade（邻里易物）

交付文件统一放在本项目根目录的 `交付资料` 文件夹；先看其中 `00-文件导航.md`。详见[文件目录说明](docs/delivery/文件目录说明.md)。后续工作全部在本项目目录下进行。

S26051405 孙鹏 · 个人项目。当前开发版为 V10。新增省市和成色筛选、候补倒计时、交接日历、组合金额核对及本页批量已读。

本项目于 2026-12-13 首次纳入 Git。克隆后从本页的启动命令开始，交付资料另行提供。[版本管理与核验方法](docs/delivery/Git版本核验.md)

已实现：出售/赠送/交换独立选择与筛选、商品图片和审核、普通预约、完整一件换一件、不可变快照、版本化约定、协商取消、双方完成与评价、站内通知、案件举证与责任决定、申诉/新证据多轮复审、处罚独立复核、账号关联人工审查及受限账号救济。已完成物品可复制文字资料为新ID草稿，重新审核上架，原历史保留。

V10 追加商品候补、线下交接日程防冲突、签到和未到场复核、同卖家组合预约，以及案件领取与转交。见 [V10 架构补充](docs/architecture/trade-coordination-v10.md)。

```text
python scripts/run_stack.py up
python scripts/create_demo_accounts.py
python scripts/seed_demo_products.py
python scripts/run_stack.py status
```

需要Docker Desktop Linux引擎、Python3.10+和首次下载网络。入口 http://127.0.0.1:18000 。五个演示身份的随机密码只在部署者本机 `.secrets/demo-accounts.json`，不打包。停止使用 `python scripts/run_stack.py stop` 保留卷。不要执行清库或删除卷来修复启动失败。

12 月 13 日后端完整回归共 473 项，469 通过、4 跳过，行覆盖率 85.61%，分支覆盖率 65.04%。运行时 OpenAPI 导出 133 项操作、123 条路径，包含站内 AI 助手接口。前端 78 项测试与严格构建通过。[最新验证记录](docs/quality/2026-12-13-verification.md) · [V10 验证证据](docs/quality/trade-coordination-verification.md) · [课程归档逐条核对](docs/quality/课程评分逐条核对.md)

V1–V9 保持留存基准哈希。经批准的 V10 已用于隔离 3308 测试库和本项目 Docker 库。两个字段和四张新表详见迁移脚本。两类复审继续使用现有 `REEXAMINATION` 有界引用。

实际结构为 47 张业务表、111 个外键约束、197 个 CHECK 及 12 个生成列。运行账号只获业务表 DML，项目本机入口继续由 Docker Compose 提供。

部署：[本地说明](docs/deployment/README.md) · [服务器部署手册](docs/deployment/服务器部署手册.md)；用户：[使用说明](docs/user/使用说明.md)；管理员：[操作说明](docs/admin/管理员操作说明.md)；API：[完整契约](docs/api/openapi.yaml)；架构与19份ADR：docs/architecture；本次验证及缺陷闭环：docs/quality/release-verification.md、acceptance-closure.md。

录制与提交按[本人操作与提交指南](docs/delivery/本人操作与提交指南.md)执行。已有构建产物的本机启动与读负载结果见[运行实测](docs/quality/local-runtime-probe.md)。

当前只有IN_APP，无支付托管、邮件/短信发送或实物鉴真。公网服务器和TLS、本人口播连续录屏、教师审批/本人签署及真实长期Git过程记录仍需真实完成，不能由工具补造。当前源码可本机演示，尚不称为课程全部提交条件已经满足。

源码包排除`.secrets`、`work`、`.tools`、`node_modules`、`target`、`dist`及本机配置和凭据。首次安装依赖耗时受网络影响，没有全新网络10分钟冷启动计时证据。
