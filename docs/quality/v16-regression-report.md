# V16 回归与复验

|口径|V15 已核验基线|V16 修正后|
|---|---|---|
|Windows Java 17，MySQL 8.4.13|585 项，581 通过、4 跳过|591 项，587 通过，0 失败，0 错误，4 跳过|
|JaCoCo 行|86.53%|86.71% (7052/8133)|
|JaCoCo 分支|66.81%|67.07% (3974/5925)|
|前端|148|27 文件 172 通过，类型检查、构建和改动文件 Prettier 通过|
|Linux 存储|15|15 通过，含 Windows 跳过场景，不重复加总|
|Python|35|仓库 3、部署 10、预检 22 通过|
|HTTP 路径、操作、WS 帧|207 / 238 / 10|210 / 241 / 10|

原始日志只留本机 work。上轮基线采用最终实跑结果，本次未重新运行旧提交。新增测试提高了行和分支覆盖率。首轮 Windows 591 项，行 86.64%、分支 67.02%。发现控制器引用仓储后移至只读服务，重跑全套，覆盖报告已包含 PriceGuideService。Linux 首次离线环境缺 Surefire provider，联网拉取执行成功。前端先通过 167 项，再补 2 个输入边界及 3 个组件渲染测试。未删减原有断言。架构盘点 240 个路由候选，0 违规。34 个冻结迁移文件未修改。后台全套保留既有交易、候补、议价、撮合、社区、消息及治理测试，未将自动化覆盖算作每条历史路径的手工复演。

## 复验命令

仅限一次性测试环境。先设置隔离 3308 的 TEST_DB_URL、TEST_DB_USERNAME、TEST_DB_PASSWORD、TEST_FLYWAY_DB_URL、TEST_FLYWAY_DB_USERNAME、TEST_FLYWAY_DB_PASSWORD 与 JWT_SECRET，专库 neighbortrade_backend_test，测试账号与迁移账号分离。不要对旧实例直接运行。本机已将端口交回旧测试实例。

~~~powershell
.\mvnw.cmd -q -f backend/pom.xml -Pcoverage verify
python scripts/test_repository_check.py
python scripts/test_deployment_helpers.py
python scripts/test_production_preflight.py
python skills/project-scaffold/scripts/scaffold.py --root . --check
python skills/arch-doc-sync/scripts/inventory.py --root .
docker build --target build -t neighbortrade-storage-test:v16 backend
docker run --rm neighbortrade-storage-test:v16 mvn -B -Dtest=LocalProductImageStorageTest test
Set-Location frontend
npm ci --no-audit --no-fund
npm test -- --maxWorkers=2 --reporter=verbose
npm run build
~~~

独立演示库新装 V17 后种入本次资料，重启同卷复核已上架商品与已保存意愿；无外网副本恢复后对照商品、分类、意愿、预约、交换提案、迁移历史为 8、18、2、0、0、17。未用私人历史业务数据验证。任务书的外部模型验收单列，见[逐项验证](v16-verification.md)与[留出评估](v16-evaluation.md)。
