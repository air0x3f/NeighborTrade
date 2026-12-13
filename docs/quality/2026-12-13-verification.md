# NeighborTrade V10 增量验证

2026 年 12 月 13 日在 Windows、Java 17、Node 24.21.0 及 MySQL 8.4.13 上验证至提交 `a09a5e9`。测试库为本机隔离端口 3308 的 neighbortrade_backend_test，Flyway 确认 V10 已是最新。未变更迁移文件。测试后正常关闭本轮启动的隔离实例。

| 检查 | 命令或方法 | 结果 |
|---|---|---|
| 后端 | 在 backend 目录以隔离测试环境变量运行 Maven 离线 test 全集并执行 coverage verify | 473 项，469 通过，4 跳过，0 失败，0 错误 |
| 跳过项 | LocalProductImageStorageTest | Windows 环境跳过 4 项，未计入通过 |
| 覆盖率 | JaCoCo verify 报告 | 行 4640/5420，85.61%。分支 2119/3258，65.04%。门槛通过 |
| 交易协调 | TradeCoordinationIntegrationTest | 含在后端统计中，真实 MySQL 11 项通过 |
| 前端 | 在 frontend 目录运行 npm test -- --maxWorkers=2 和 npm run build | Vitest 78 项通过，类型检查及生产构建成功 |
| 工程检查 | python scripts/test_repository_check.py 和 python scripts/test_deployment_helpers.py | 3 项及 10 项通过，含临时目录、模拟网络和模拟容器输出 |
| 迁移 | python skills/project-scaffold/scripts/scaffold.py --root . --check | 两处共 20 个文件与基准一致 |
| 部署 | docker compose config --quiet | 本机配置解析通过，Docker 引擎未启动，未重建本机服务 |

## 新增回归场景

- 候补超时后重复退出，保留过期状态。下一位只获得一次机会。另一项测试构造 21 条退出历史，验证有效机会仍在首页并隔离不同买家。
- 前端测试覆盖乱序响应、商品编辑初始化失败与重复提交、组合选择、UTC 回填、签到和候补截止边界、日历隐私、通知部分失败和图片重试。组件测试模拟了网络与路由，未完成真实浏览器全链路验收。
- AI 指引增加五项交易协调规则，使用本地 HTTP 测试服务校验发送给模型的内容，未调用付费云端模型。

本次在已有工程执行，未将本机验证计为 GitHub Actions 或公网验证。历史验证记录继续保留原测试口径。
