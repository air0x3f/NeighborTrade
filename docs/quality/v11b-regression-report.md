# V11-B 回归报告

本轮基线为 main 的 d20cb3748707213bf13cdab8f68918305c9959f9，工作区干净。与 origin/main 同步。基线从该提交导出到独立工作目录实跑。当前分支 feature/v11b-product-engagement。日期 2026-12-17。

|环境与范围|测试总数|通过|失败|错误|跳过|
|---|---:|---:|---:|---:|---:|
|V11-A 后端，Windows，37 份测试报告|479|475|0|0|4|
|V11-B 后端，Windows，38 份测试报告|489|485|0|0|4|
|V11-B Linux 文件存储专项|15|15|0|0|0|
|V11-A 前端|82|82|0|0|0|
|V11-B 前端，19 个测试文件|92|92|0|0|0|
|仓库、部署助手、上线预检单元测试|35|35|0|0|0|

Windows 的 4 项来自 LocalProductImageStorageTest，涉及祖先目录、根外目标、文件、目录的符号链接。Linux 构建镜像首次离线运行缺少 Surefire JUnit 适配器，允许 Maven 解析测试依赖后执行全类通过。该行与 Windows 用例重叠，不加进主套件。JaCoCo 最后一次 verify 行 4958/5783（85.73%），分支 2274/3456（65.80%），超过工程 84% 和 63% 门槛。

## 命令和证据

项目根 Maven Wrapper，JDK 17。测试专用 TEST_DB_*、TEST_FLYWAY_DB_* 由进程环境注入，目标固定为 127.0.0.1:3308/neighbortrade_backend_test。不得对真实业务库运行测试。临时目录和日志留在本机 work，未上传。

```powershell
.\mvnw.cmd -q -f backend/pom.xml -Pcoverage verify
docker build -t nt-v11b-check:local --target build backend
docker run --rm --memory 900m --cpus 2 nt-v11b-check:local mvn -B -Dtest=LocalProductImageStorageTest test
python scripts/test_repository_check.py
python scripts/test_deployment_helpers.py
python scripts/test_production_preflight.py
python skills/project-scaffold/scripts/scaffold.py --root . --check
python skills/arch-doc-sync/scripts/inventory.py --root .
python scripts/check_repository.py
Set-Location frontend
npm.cmd test -- --maxWorkers=3
npm.cmd run build
```

- 测试总数从 Surefire TEST-*.xml 汇总，覆盖率取后端 target/site/jacoco/jacoco.csv。验证时另设 OPENAPI_EXPORT_PATH 导出运行时 JSON。前端执行 vue-tsc --noEmit 与 Vite 构建，变更的 Vue、TS、CSS 用 prettier --check 校验。Docker 前端构建执行 npm ci。SPA 冒烟覆盖分类、三条页面路由及三项鉴权检查。
- 隔离 MySQL 8.4.13 先运行 V10 后加 V11，Flyway 报告新应用 1 项，再次启动无需迁移。另一套独立 Compose 库从空库初始化至 V11。11 条成功历史，两份迁移逐文件一致，历史 V1–V10 未改动。确认 55 表、591 列、55 主键、59 唯一约束、120 外键、204 CHECK、12 生成列。账号每种 DML 都只在 55 张业务表获得表级授权。
- 架构扫描与测试未报违规。源码扫描 152 个路由候选，完整运行时契约 139 条路径、153 个操作。对照基线 123 条路径及 133 操作，新增 20、变更 1、删除 0。核对唯一 operationId、内部引用及新 my 路由鉴权。文档将导出服务地址改成同源根路径，反序列化后除 servers 外与最终导出逐字段相同。
- 数据库 EXPLAIN 查看本人收藏倒序查询命中 idx_favorite_feed，反向覆盖扫描。21 行演示数据的价格和上架时间组合查询选择 ALL 和 filesort。现有筛选索引不能消除所有排序，补全的子串检索和经营聚合也需要在更大数据集压测。未据小样本声称生产性能。应用一次批量取每页互动数据，数据库内部仍按候选使用关联聚合。
- 原测试夹具删除商品前需先清理该测试商品的新增价格事件。改为自然语言检索曾使旧用例预期 1 条实际 7 条，恢复布尔全文检索，保留 LIKE 转义。新增赠送用例曾被 CHECK 拒绝，改为同时设置意向及零价，未放宽约束。推荐 ID、登出请求与图片限流的修复见[联调](v11b-verification.md)。

## 独立复核与待验范围

复核了用户身份来源、批量操作边界、隐藏资料的 SQL 投影、订阅失效、任务重试和锁序。浏览以游客随机标识去重，无法防止清空存储后再次计数。窗口按服务端时间，日统计按 UTC。公开卡片的图片内容应由发布人及审核员确认。单数据库热点写入、跨时区展示、公网 HTTPS、实体手机分享及长期运行容量仍需额外验证。未改变 V10 交易状态转换或旧交付快照。
