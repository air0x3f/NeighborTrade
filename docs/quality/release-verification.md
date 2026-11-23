# 验收修复验证记录

2026-12-10补充：前端请求与会话保护修复后53项测试、严格生产构建通过，见[本轮记录](frontend-request-verification.md)。以下后端、数据库、容器和浏览器数据仍为2026-12-09实际结果；本轮未重跑或重新部署这些部分。

实际执行日期：2026-12-09。2026-12-09最终后端完整回归458项：454通过、4项因Windows符号链接权限跳过，0失败/错误；前端26项及严格构建通过。运行时OpenAPI导出118操作、109路径。跳过项不计入通过。

## 环境与命令

后端：Java17、真实MySQL8.4.13，TEST_DB_URL和TEST_FLYWAY_DB_URL限定127.0.0.1:3308/neighbortrade_backend_test，运行与迁移身份分离。执行 `pwsh -NoProfile -ExecutionPolicy Bypass -File work/run_tests.ps1 -Tests '*' -Log acceptance-full-backend-final.log`，内部Maven3.9离线test并实际编译；运行时契约由OpenApiExportIntegrationTest导出。完整日志留本机work，脱敏摘要及逐套件统计见本目录。

前端：`npm test`（26通过）；`npm run build`（vue-tsc --noEmit + vite build成功）；`npm run format`成功。只包含工具层Vitest测试，不能算成26条浏览器端到端测试。

容器：`docker compose up -d --build`实际重建，项目db/backend/frontend健康；migrate正常退出，日志确认9份迁移。`python scripts/smoke_stack.py --wait 10`实际通过分类查询、SPA深链与匿名私有请求401检查；7项真实HTTP检查见current-stack-verification.json。只对本项目Docker示意样例做API操作。

浏览器：使用真实界面完成交换筛选、详情条件展示、登录、切换发布意向及必填条件、复制文字资料保存为新ID草稿；截图browser-*.png。控制台检查无error。不是全量浏览器端到端覆盖，也没有虚构跨越48小时或真实责任认定。

## 数据库与源码

V1–V8保持留存基准哈希；用户已批准本次六列交易意向方案，V9__add_structured_trade_intents.sql已用于隔离3308测试库和本项目Docker库。此前被拒绝的字段长度扩展仍不实施，所有原字段长度不变。两类复审继续共用REEXAMINATION有界多态引用，按ID解析两张真实表并在锁后重验。

当前43业务表534列、101外键约束（102列映射）、190个CHECK、9个生成列。完整字典由真实information_schema重新生成，明确逐表标题。迁移SHA256和双副本结果见migration-hashes.json；原始V1–V7与用户基准一致，V8与实施前留存基准一致。代码盘点证据为静态分析，不代替运行测试。

新增21条后端测试：8条治理/分页/依据回归、4条PDF校验、6条商品交易意向及复制新ID回归、3条交易门禁和快照回归。完整范围集成现43条；商品管理18条；PDF4条均在本次全量执行。真实并发测试使用MySQL连接、行锁和线程交错，MockMvc用于HTTP入口且后续业务与数据库为真实组件，不属于Mockito替代数据库。

## 跳过和未验证

Windows的4项SKIP不能算PASS。另在无网络、无数据库凭据的隔离Linux容器执行同源LocalProductImageStorageTest：15项全部通过、0跳过，包含此前4个符号链接场景。Linux结果与Windows套件有重叠，单独统计，见linux-storage-verification.json。没有JaCoCo覆盖率、远程CI成功、持续压测、灾备恢复计时、全新网络10分钟冷启动或教师可访问公网环境证据。当前只实现IN_APP，没有真实邮件/短信Sender。

## 交付边界

已修复本次确认的核心代码缺陷并补齐结构化意向、手册、字典和当前源码包。正式课程提交仍需教师审批/本人理解与签署、真实长期Git记录、本人5–8分钟连续口播录屏，以及实际云服务器/TLS部署。旧合成视频不得冒充本人真实演示。缺少这些外部材料时不声称课程全部验收通过。
