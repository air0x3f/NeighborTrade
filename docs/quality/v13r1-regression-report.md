# 回归数字与缺陷

|范围|28f9944 实测|本版实测|
|---|---|---|
|Windows Java 17，MySQL 8.4.13 独立 3308|558 项，554 通过，4 跳过|564 项，560 通过，4 跳过，失败与错误均 0|
|JaCoCo 行 / 分支|85.81% / 65.07%|85.93% / 65.63%|
|Vitest|139|140 全通过|
|HTTP 操作 / WebSocket 服务端类型|220 / 10|222 / 10|
|Flyway / 表|14 / 80|15 / 80|

上版报告覆盖率 85.87% / 65.15%，同机重跑因执行分支有小幅变化。新增矩阵、长凭证、冲突、翻页、媒体协商和时间边界覆盖。实际命令为根目录 mvnw.cmd -q -f backend/pom.xml -Pcoverage verify，测试 URL 与迁移凭据只注入隔离库。Windows 跳过均来自 LocalProductImageStorageTest，Linux 构建阶段运行 mvn -B -Dtest=LocalProductImageStorageTest test，15 项全部通过，不重复加总。

前端 npm ci、npm test -- --maxWorkers=2、npm run build 成功。Prettier 本次改动文件全部通过。全 src 与 vite.config.ts 按默认行尾检查有 43 份提示，使用自动行尾仍有 25 份旧文件提示，未批量格式化历史源码。Python 依次执行 scripts/test_repository_check.py、scripts/test_deployment_helpers.py、scripts/test_production_preflight.py，合计 35 项通过。架构 221 个静态候选，无越层，运行时契约为准。冻结迁移 30 个文件通过。Docker 同卷重启后冒烟成功。

初次组合确认固定等待过短，查询早于提交，复核数据库后按已成交状态重读并保持金额与状态断言。密集窗口刷新曾触发 429，合并 nt-chat、nt-notice-read 后按顺序复跑，保留限流。第一次 PDF 协商错误、V15 未登记、复审窗口未结束均有记录。后两者分别通过冻结清单核验与真实第二方回应处理。公网部署、实体机和生产压测不在本轮结论内。
