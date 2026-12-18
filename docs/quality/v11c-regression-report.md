# V11-C 本地回归与质量门槛

2026-12-18。V11-B 基线见[上版报告](v11b-regression-report.md)。本轮完整 verify 以最后一轮 Surefire XML 逐套件相加，不累计中间重跑。测试数据仅在隔离 MySQL 8.4.13 的 neighbortrade_backend_test，宿主回环 3308。Docker 演示库独立。没有使用宿主机 3306。

|环境|总数|通过|失败|错误|跳过|
|---|---:|---:|---:|---:|---:|
|V11-B Windows 后端|489|485|0|0|4|
|V11-C Windows 后端|513|509|0|0|4|
|V11-C Linux 文件专项|15|15|0|0|0|
|V11-B 前端|92|92|0|0|0|
|V11-C 前端 20 个文件|106|106|0|0|0|
|仓库、部署助手、生产预检|35|35|0|0|0|

主套件后端加前端共 619 项，615 通过，4 跳过。Linux 专项与后端重叠，不叠加计算。Windows 无法创建测试所需的符号链接，跳过 LocalProductImageStorageTest 中祖先目录链接、根外链接、文件链接及目录链接四项。Linux 使用后端镜像的 build 阶段完整复跑该类。

|JaCoCo|V11-B|V11-C|门槛|
|---|---:|---:|---:|
|行|85.73%|5398 / 6260 = 86.23%|84%|
|分支|65.80%|2594 / 3912 = 66.31%|63%|

## 实际命令与输出依据

先配置隔离数据库的 TEST_DB 和 TEST_FLYWAY_DB 两套 URL、USERNAME、PASSWORD 以及测试签名密钥。只对专用测试库运行，测试会创建和清理样例。以下为根目录命令，省略本机环境变量取值和日志重定向。

```powershell
.\mvnw.cmd -q -f backend/pom.xml -Pcoverage verify
docker build -t nt-v11c-check:local --target build backend
docker run --rm --memory 900m --cpus 2 nt-v11c-check:local mvn -B -Dtest=LocalProductImageStorageTest test
python scripts/test_repository_check.py
python scripts/test_deployment_helpers.py
python scripts/test_production_preflight.py
python skills/project-scaffold/scripts/scaffold.py --root . --check
python scripts/check_repository.py
cd frontend
npm test
npm run build
```

- 独立检查三组 Python 分别为 3、10、22 项。脚手架校验 24 项。架构清单统计 194 个模块文件、8 个一级模块、14 条跨模块依赖，无环和越界依赖。清单统计与 HTTP 运行时范围不同，后者含健康入口。
- 新增两个 MySQL 集成套件 24 项，覆盖真实竞争、回滚边界、不可见数据、历史评价和标签门槛。旧 ReviewIntegrationTest 38 项保留。详见[审查](v11c-security-privacy-review.md)。
- 通过 OPENAPI_EXPORT_PATH 导出运行时契约，核对旧路径、方法、模型和内部引用。V1–V12 两处迁移副本一致，Flyway 12 条成功。参阅[数据库说明](../database/v11c-migration.md)。
- 前端最后一次 npm test 106 通过。vue-tsc --noEmit 零错误，Vite 正式构建成功。对本次 frontend/src 变更文件执行 Prettier --check 通过。脚本 node --check 通过。未将纯逻辑测试计为组件交互，交互见[Chrome 记录](v11c-verification.md)。
- Docker 重建及启动探测通过，三个常驻服务 healthy，根路径 200。CI、最终提交和归档校验在交付目录的 Git 清单与完成报告独立记录。
