# 2026-12-09真实测试结果

最终Windows后端命令：`pwsh -NoProfile -ExecutionPolicy Bypass -File work/run_tests.ps1 -Tests "*" -Log acceptance-full-backend-final.log`。脚本注入TEST_DB_*、TEST_FLYWAY_DB_*与JWT_SECRET，并拒绝隔离3308测试schema以外目标。Maven实际执行test，代码编译及用例完成，无Mockito替代数据库。原始日志留本机，不打包凭据。

| 套件 | 实际执行 | 失败 | 错误 | 跳过 |
|---|---:|---:|---:|---:|
| com.neighbortrade.NeighborTradeApplicationTests | 1 | 0 | 0 | 0 |
| com.neighbortrade.common.api.ApiResponseTest | 2 | 0 | 0 | 0 |
| com.neighbortrade.common.bootstrap.MigrationCliTest | 3 | 0 | 0 | 0 |
| com.neighbortrade.common.config.SecurityBaselineTest | 2 | 0 | 0 | 0 |
| com.neighbortrade.common.exception.GlobalExceptionHandlerTest | 2 | 0 | 0 | 0 |
| com.neighbortrade.common.health.HealthEndpointTest | 2 | 0 | 0 | 0 |
| com.neighbortrade.common.id.SnowflakeHighWaterMarkInitializerTest | 5 | 0 | 0 | 0 |
| com.neighbortrade.common.id.SnowflakeIdGeneratorTest | 5 | 0 | 0 | 0 |
| com.neighbortrade.infrastructure.ConfigTreeSecretTest | 2 | 0 | 0 | 0 |
| com.neighbortrade.infrastructure.DatabaseIntegrationTest | 6 | 0 | 0 | 0 |
| com.neighbortrade.infrastructure.FlywayMigrationTest | 2 | 0 | 0 | 0 |
| com.neighbortrade.infrastructure.OpenApiExportIntegrationTest | 5 | 0 | 0 | 0 |
| com.neighbortrade.integration.FrontendSupportIntegrationTest | 6 | 0 | 0 | 0 |
| com.neighbortrade.integration.FullScopeIntegrationTest | 43 | 0 | 0 | 0 |
| com.neighbortrade.integration.PlatformGovernanceIntegrationTest | 4 | 0 | 0 | 0 |
| com.neighbortrade.module.dispute.service.EvidencePdfValidatorTest | 4 | 0 | 0 | 0 |
| com.neighbortrade.module.product.CategoryPublicTreeIntegrationTest | 2 | 0 | 0 | 0 |
| com.neighbortrade.module.product.LocalProductImageStorageTest | 15 | 0 | 0 | 4 |
| com.neighbortrade.module.product.ProductAuditTransactionRollbackTest | 2 | 0 | 0 | 0 |
| com.neighbortrade.module.product.ProductAuditWorkflowIntegrationTest | 27 | 0 | 0 | 0 |
| com.neighbortrade.module.product.ProductImageAccessIntegrationTest | 16 | 0 | 0 | 0 |
| com.neighbortrade.module.product.ProductImageFailureCompensationTest | 2 | 0 | 0 | 0 |
| com.neighbortrade.module.product.ProductImageManagementIntegrationTest | 21 | 0 | 0 | 0 |
| com.neighbortrade.module.product.ProductManagementIntegrationTest | 18 | 0 | 0 | 0 |
| com.neighbortrade.module.product.ProductPublicApiIntegrationTest | 15 | 0 | 0 | 0 |
| com.neighbortrade.module.product.ProductStatePolicyTest | 15 | 0 | 0 | 0 |
| com.neighbortrade.module.product.service.ImageValidationServiceTest | 5 | 0 | 0 | 0 |
| com.neighbortrade.module.reservation.CancellationIntegrationTest | 39 | 0 | 0 | 0 |
| com.neighbortrade.module.reservation.CompletionIntegrationTest | 27 | 0 | 0 | 0 |
| com.neighbortrade.module.reservation.ReservationIntegrationTest | 42 | 0 | 0 | 0 |
| com.neighbortrade.module.reservation.TradeArrangementIntegrationTest | 36 | 0 | 0 | 0 |
| com.neighbortrade.module.reservation.TradeArrangementTermsTest | 15 | 0 | 0 | 0 |
| com.neighbortrade.module.reservation.service.ReservationTransactionRetryTest | 4 | 0 | 0 | 0 |
| com.neighbortrade.module.review.ReviewIntegrationTest | 38 | 0 | 0 | 0 |
| com.neighbortrade.module.user.AuthIntegrationTest | 25 | 0 | 0 | 0 |

合计458项，454通过、0失败、0错误、4跳过。Linux同源LocalProductImageStorageTest另执行15项，15通过、0跳过，含Windows跳过场景；两套有重叠，不能累加独立数量。Linux容器network none，未传入数据库凭据。首次离线尝试未执行测试，补入本机已缓存的相同版本Surefire/JUnit依赖后，实际运行成功，未修改测试。

前端实际执行npm test：26项通过；npm run build：vue-tsc和Vite成功。运行栈另通过7组真实HTTP检查及SPA/401 smoke。浏览器手动实测交易意向筛选、发布切换、详情和复制新ID草稿；不是完整自动端到端覆盖。

复现环境需Java17、Maven3.9（或根目录mvnw.cmd / mvnw）、MySQL8.4.13的独立3308/neighbortrade_backend_test、运行用户neighbortrade_app和迁移用户neighbortrade_migrator。设置六个TEST_DB/TEST_FLYWAY变量及JWT_SECRET后，在根运行`mvnw.cmd -f backend/pom.xml test`。禁止使用原有MySQL80/3306或原生neighbortrade_dev。GitHub CI脚本仅允许真实隔离Linux runner，不要伪造CI变量在本机绕过安全守卫。公开环境、远程CI、压测和灾备恢复未执行，不报通过。
