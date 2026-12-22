# V15 回归与覆盖

|检查|V14|V15|
|---|---|---|
|Windows 实跑，Java 17 与 MySQL 8.4.13|575 项，571 通过，0 失败，0 错误，4 跳过|585 项，581 通过，0 失败，0 错误，4 跳过|
|行覆盖|86.25%|86.53% (6975/8061)|
|分支覆盖|66.53%|66.81% (3932/5885)|
|前端|144|148 项，25 个文件，全部通过|
|Linux 存储专项|15|15 通过，0 跳过，有重叠|
|Python|35|3 + 10 + 22 通过|
|运行时 HTTP 路径 / 操作 / WebSocket 帧|201 / 231 / 10|207 / 238 / 10|

原测试库先在 V16 执行历史基线。首轮 V15 Windows 全量 583 项，579 通过、4 跳过，行 86.35%，分支 66.54%。补充千人样本、订阅重跑与过期门禁后专项 10 项通过，随后一次全量执行中断，未计为通过。重启后使用全新独立实例重跑，见上表。Windows 符号链接相关跳过另用 Linux 容器覆盖。只比较独立全量运行，不将重叠专项相加。新增测试覆盖新增业务路径，没有删减旧断言。

## 命令和环境

先确认 3308 映射到本轮专用实例，只注入 neighbortrade_backend_test 的 TEST_DB_URL、TEST_DB_USERNAME、TEST_DB_PASSWORD 和 TEST_FLYWAY_DB 对应三项以及测试 JWT_SECRET。首次创建空库需先以迁移账号应用结构，授予应用账号专用测试库业务表权限。CI 使用 scripts/ci_backend.py。严禁指向业务库。

~~~powershell
.\mvnw.cmd -q -f backend/pom.xml -Pcoverage verify
python scripts/test_repository_check.py
python scripts/test_deployment_helpers.py
python scripts/test_production_preflight.py
python skills/project-scaffold/scripts/scaffold.py --root . --check
python skills/arch-doc-sync/scripts/inventory.py --root .
Set-Location frontend
npm ci --no-audit --no-fund
npm test -- --maxWorkers=2
npm run build
~~~

Linux 构建阶段执行 mvn -B -Dtest=LocalProductImageStorageTest test。前端类型检查、构建及改动源码的 Prettier 检查通过。迁移 34 个冻结文件校验一致。静态盘点 237 个路由候选，未检出模块循环和越层导入。运行时导出与文档解析结果一致。实际联调、时间窗口及负载样例见[验证记录](v15-verification.md)。最终同提交 GitHub CI 单独记入交付目录。
