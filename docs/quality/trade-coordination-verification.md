# V10 验证记录

日期为 2026-12-10。后端测试使用真实 MySQL 8.4.13，隔离测试库为 `127.0.0.1:3308/neighbortrade_backend_test`。测试与迁移账号分离。运行站点的迁移使用本项目 Docker 内的 `neighbortrade_dev`。

| 检查 | 实测结果 |
|---|---|
| 迁移与历史基准 | 隔离测试库和项目 Docker 库均从 V9 升至 V10。Flyway 校验 10 条迁移成功，V1–V9 字节哈希保持一致。运行账号获 47 张业务表的范围授权。 |
| 后端全量 | `mvn -B -o -f backend/pom.xml -Pcoverage verify` 共 471 项，467 通过，4 项平台相关用例跳过，0 失败，0 错误。 |
| V10 专项 | `TradeCoordinationIntegrationTest` 9 项全部通过。包含候补优先、过期领取并发、组合与单件竞态、组交易完成、交接冲突和边界、签到重复、复核边界及案件并发领取和转交。 |
| 覆盖门禁 | JaCoCo 行 4639 / 5419，85.61%。分支 2121 / 3258，65.10%。分别通过 84% 与 63% 门槛。 |
| 前端 | `npm test` 53 项通过。`npm run build` 通过类型检查与生产打包。 |
| 本机运行 | 构建后端与前端镜像，更新 Compose。数据库、后端、前端全部健康。经站点进行 HTTP 检查，覆盖前端路由、两类演示身份、权限、入参校验及新增接口。 |
| 接口与结构 | Spring 运行时导出 133 个 API 操作、123 条路径。源码分层和依赖检查未发现违规。 |

专项行为由真实数据库的自动化测试验证。本机部署验证是 HTTP 冒烟检查，浏览器逐页录屏对应另行演示。原始完整回归日志位于项目 `work/trade-coordination-coverage-final.log`，最新部署及冒烟结果记录在 `work/trade-coordination-docker-final.log` 和运行输出。
