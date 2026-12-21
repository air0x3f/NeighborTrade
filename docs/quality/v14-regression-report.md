# V14 回归数字

|项目|基线|最终|
|---|---|---|
|Windows Java 17 / MySQL 8.4.13 / 3308|564 项，560 通过，4 跳过|575 项，571 通过，0 失败，0 错误，4 跳过|
|行覆盖率 / 分支覆盖率|上轮归档 85.93% / 65.63%|86.25% / 66.53%，6719/7790 行，3671/5518 分支|
|Vitest|140|144 通过，24 个文件|
|Python|上轮 35|3 + 10 + 22 通过|
|Linux 存储专项|上轮 15|15 通过，不重复加总|
|HTTP / WebSocket|222 / 10|231 / 10|

在根目录通过 work 中的隔离环境包装脚本检查 nt-v14-test 端口后执行 .\mvnw.cmd -q -f backend/pom.xml -Pcoverage verify，测试凭据只传入子进程。执行前需有专用 3308 测试库及 TEST_DB、TEST_FLYWAY_DB 环境配置，禁止指向业务环境。首轮 572 项中 568 通过，4 跳过，85.87% / 65.31%。补充截止、非法参数、核验、公共点变更和权限断言后完成最终回归。Windows 跳过的符号链接由 Linux 构建阶段在测试容器执行 mvn -B -Dtest=LocalProductImageStorageTest test 覆盖；初次离线缺少 Surefire 适配器，正常解析依赖后通过。

前端目录 npm ci --no-audit --no-fund、npm test -- --maxWorkers=2、npm run build。Prettier 对本轮改动源文件检查通过。根目录运行 python scripts/test_repository_check.py、python scripts/test_deployment_helpers.py、python scripts/test_production_preflight.py。scaffold 核对 32 份冻结迁移。静态盘点 230 条候选，未发现循环或层级问题，最终以运行时 OpenAPI 的 201 条路径、231 个操作为准。

历史基线、专项和完整运行有重叠，未合计为独立通过数。测试覆盖交易回归、冲突、过期、刷新及取消竞争，实际运行和外部限制见[实测过程](v14-verification.md)。
