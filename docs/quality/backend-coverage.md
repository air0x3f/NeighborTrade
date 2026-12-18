# 后端覆盖率实测

## V11-C 当前结果

[完整回归](v11c-regression-report.md)中行覆盖 86.23%，分支覆盖 66.31%。下文及同期 JSON 保留原时间点结果。

2026-12-10 在项目自有 MySQL 8.4.13 实例执行，地址为 `127.0.0.1:3308/neighbortrade_backend_test`。启动时检查了回环地址、数据目录、数据库版本和 V1–V9 的九条迁移记录。Flyway 校验成功，测试 schema 已是 V9。运行账号和迁移账号分开。

| 指标 | 命中 / 总量 | 结果 | 覆盖门槛 |
|---|---:|---:|---:|
| 行 | 4246 / 4962 | 85.57% | 84% |
| 分支 | 1910 / 2967 | 64.37% | 63% |
| 字节码指令 | 30120 / 36845 | 81.75% | — |
| 方法 | 1030 / 1313 | 78.45% | — |
| 类 | 230 / 253 | 90.91% | — |

测试共 35 套件，458 项。454 通过，4 项 Windows 符号链接用例跳过，0 失败，0 错误。覆盖率统计来自本次后端单元和真实 MySQL 集成测试的合并执行。前端、浏览器演示、压测及远程 CI 分开验证。

在隔离库准备好且 `TEST_DB_*`、`TEST_FLYWAY_DB_*` 和 `JWT_SECRET` 已在当前进程设置后，从项目根运行：

```text
./mvnw -f backend/pom.xml -Pcoverage verify
```

Windows 使用 `mvnw.cmd`。报告位于 `backend/target/site/jacoco/index.html` 和 `jacoco.xml`。普通启动与制品构建可沿用默认配置。coverage 配置针对完整后端套件，单类调试可以省略它。远程 CI 脚本已调用此配置。

本次实际先运行 `-Pcoverage verify` 生成全量报告，再用 `-Pcoverage jacoco:check@enforce-test-coverage` 对实际执行数据单独确认门槛，两次命令均成功。实测百分比采用未四舍五入的 XML 计数，JaCoCo HTML 汇总采用整数显示。证据摘要记录原始 XML、测试日志和门槛日志的 SHA256。全量本机证据保存于 `work/course-audit-20261210`，课程包附脱敏摘要及报告截图。
