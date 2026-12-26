# V18 回归与修复记录

## 环境与口径

在项目根目录用 PowerShell 执行。测试库是独立 MySQL 8.4.13 容器 nt-v18-regression，映射 127.0.0.1:3308，库名 neighbortrade_backend_test。TEST_DB 与 TEST_FLYWAY_DB 账号分离，先用迁移身份初始化，再按 grant-app.sql 授权。业务演示使用 Compose 项目 neighbortrade-v18、端口 18019。未连接宿主机 3306。Linux 符号链接检查与 Windows 套件有交集，不累加。

|检查|V17-R1|V18 联调回归|
|---|---|---|
|Windows 后端|609 项，605 通过，4 跳过|615 项，611 通过，0 失败，0 错误，4 跳过。后续扩展专项测试单列于封版记录|
|Linux LocalProductImageStorageTest|15 通过|15 通过，零跳过|
|JaCoCo 行、分支|87.19%、67.63%|联调轮 7639/8827、4368/6528，即 86.54%、66.91%。邮件捕获和隔离清理最初仅作真实联调，之后增加库内自动化复验，最终值见交付目录 07|
|Vitest|28 个文件，180 通过|29 个文件，182 通过|
|前端|构建通过，历史格式告警 39 个文件|锁文件安装、类型检查和生产构建通过，格式检查仍有 38 个存量文件提示|
|脚本|沿用原检查|仓库测试 3、部署 14、生产预检 22 全部通过。静态架构扫描 11 模块，未检测到越层或循环|

### 可复验命令

```powershell
.\mvnw.cmd -q -f backend/pom.xml -Pcoverage verify
python scripts/check_repository.py
python scripts/test_repository_check.py
python scripts/test_deployment_helpers.py
python scripts/test_production_preflight.py
python skills/project-scaffold/scripts/scaffold.py --root . --check
python skills/arch-doc-sync/scripts/inventory.py --root .
Set-Location frontend
npm.cmd ci --no-fund --no-audit
npm.cmd test -- --maxWorkers=2
npm.cmd run build
.\node_modules\.bin\prettier.cmd --check src vite.config.ts
```

Linux 在 backend/Dockerfile 的 build 阶段镜像执行 `mvn -B -Dtest=LocalProductImageStorageTest test`。数据库测试预先配置上述隔离账号，不能直接指向日常库。完整套件保留商品审核、收藏、关注、双盲评价、聊天、预约竞争、候补、组合、换物、议价、取消、治理、交易凭证和运营测试。OpenApiExportIntegrationTest 以运行时映射比对 HTTP，WS 按协议独立核对。

## 发现与修复

- 初始 V19 的保留字导致建表失败。列名改用 signal_code，在另一个全新测试容器从 V1 重演，旧迁移未修改。
- 新测试原先尝试删除只允许追加或修改的记录。现用 Spring 测试事务回滚，断言事务活动且标记回滚，不提升运行时权限。
- 第一次完整回归 612 项中 GuideTest.noOutbound 收到 401。过滤器手动构造，原字段未注入。改构造器传入后完整回归通过。
- 前端隐私开关的动态对象类型不完整，改为显式布尔字段。多路编译并行时运营路由导入超过原时限，限制本机并行数重跑，未延长超时。
- 实测发现注销限制也影响原预约。分离 FULFILLMENT 权限，仍核对原有限制与当事人，补充实测和数据库断言。
- 演练中首次分案脚本读取了错误的字段名。按实际接口 assignmentVersion 修正并重跑。错误演练产生的合成数据原样保留。

[专项实测](v18-verification.md) · [八项验收](v18-acceptance-checklist.md) · [上线边界](../architecture/v18.md)
