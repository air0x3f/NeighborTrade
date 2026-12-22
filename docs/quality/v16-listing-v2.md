# V16 发布助手补充验收

原发布助手保留本地建议，新增用户主动授权的文字草稿及单张照片草稿。接口见 [V16 API](../api/v16.md)，配置与复演见 [北京百炼](../deployment/V16-百炼接入.md)。数据库迁移无变化。

| 检查 | 本地结果 |
|---|---|
| Java 17 隔离 MySQL 全量测试 | 共 594，588 通过，4 项 Windows 符号链接相关跳过，1 失败，1 错误 |
| 修订接口模型名称后重跑 | CancellationIntegrationTest、OpenApiExportIntegrationTest、ListingAdvisorTest、ListingDraftTest、AssistantServiceTest、GuideTest 共 58 通过，0 跳过 |
| OpenAPI | 实际导出与文档一致，211 路径、242 操作，原有路径和模型保留 |
| 前端 | 172 项通过，类型检查和生产构建通过 |
| 部署工具 | 12 项通过 |
| 浏览器模拟响应 | 拒绝上传、二次授权、压缩、逐项采纳与撤销、过期结果丢弃及五种宽度通过 |

首次异常位于 CancellationIntegrationTest 的 databaseFailureDoesNotCreateDeliveryFailureAttempt 与 approveRacingWithDeadlineCannotReleaseEscalatedReservation。期间连接池记录时钟跳变警告，因果关系未证实。复测不能替代新的全量回归，最终 CI 记录随交付包提供。

模型适配器采用本地 HTTP 测试服务，浏览器模拟检查只证明交互行为。未使用真实密钥调用云端，模型权限、计费与实际识别质量待配置后复验。草稿必须由用户检查，不能直接发布。
