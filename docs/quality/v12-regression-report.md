# V12 工程验证结果

2026-12-19，Windows 主机，Java 17，MySQL 8.4.13，Node 24.21.0。各套结果分别统计，不把中间重跑或跨平台重复项相加。

|验证|总数|通过|失败|错误|跳过|
|---|---:|---:|---:|---:|---:|
|V11-C 后端对照|513|509|0|0|4|
|V12 后端完整验证|537|533|0|0|4|
|其中聊天集成测试|24|24|0|0|0|
|Linux 容器存储专项|15|15|0|0|0|
|V11-C 前端对照|106|106|0|0|0|
|V12 前端 Vitest|125|125|0|0|0|
|仓库检查脚本测试|3|3|0|0|0|
|部署辅助测试|10|10|0|0|0|
|生产预检脚本测试|22|22|0|0|0|

## 执行方式

- 隔离容器 nt-v12-test 只映射 127.0.0.1:3308，数据库 neighbortrade_backend_test。运行前检查 docker port 并从本地凭据设置 TEST_DB、TEST_FLYWAY_DB 两组 URL、账号、密码与 JWT_SECRET。根目录执行 `./mvnw.cmd -q -f backend/pom.xml -Pcoverage verify`。四项跳过均来自 LocalProductImageStorageTest 的文件、目录、祖先路径或越界符号链接测试。JaCoCo 行 5789/6743 即 85.85%，分支 2891/4383 即 65.96%，高于 84% 和 63% 原门槛。与上版 86.23% 和 66.31% 相比均小幅下降。
- Linux 使用 `docker build --target build -t nt-v12-qa:verify backend`，再运行 `docker run --rm nt-v12-qa:verify mvn -B -Dtest=LocalProductImageStorageTest test`。最初离线缺 Surefire 适配器，允许 Maven 下载后成功。
- frontend 下 `npm test -- --maxWorkers=2`，21 个文件 125 项，`npm run build` 中 vue-tsc --noEmit 和 Vite 均通过。另跑过默认并行 npm test。针对本次变更文件执行 Prettier --check 全通过。额外全量扫描使用 --end-of-line auto 仍发现 26 个基线旧文件格式差异，未批量改写这些无关文件。Vite 主包约 1.08 MB，需关注后续分包。
- `python scripts/test_repository_check.py`、`python scripts/test_deployment_helpers.py`、`python scripts/test_production_preflight.py` 共 35 项。scaffold --check 确认 26 个受保护迁移文件一致。inventory 检查 9 模块、18 条依赖边、203 个静态路由候选，无循环和越层导入告警。运行时 OpenAPI 独立核对，标准化本地服务器地址后 YAML 与最终导出 JSON 深度相等，实际 181 条路径、204 个操作。静态候选数不用于替代运行时统计。
- [浏览器与双用户](v12-verification.md)和[性能与协议](v12-messaging-performance.md)分别实测，未计入 Vitest 和 JUnit。部署、迁移与 EXPLAIN 见[迁移报告](../database/v12-messaging-migration.md)与[查询计划](../database/v12-query-plans.md)。
- 使用 PlantUML 生成 51–70 的 20 组源文件与 SVG，Chrome 实际加载并查看图册，文本边界框扫描未见相互重叠。大型全库矩阵请单独放大查看。
- GitHub Actions 是远程独立门槛，以交付目录 Git 核验页记录为准。
