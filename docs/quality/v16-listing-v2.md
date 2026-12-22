# V16 发布助手补充验收

下表记录 R1 的历史验收。R2 已完成独立问题复现，见文末。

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

## R2 文字草稿修复

合成键盘样例在旧提示下复现回退。模型返回结构完整的 JSON，但没有图片时也生成了 36 字的视觉观察，包含未提供的防尘罩材质。后端拒收符合预期。初次调用没有保留原始输出，无法确认两次回退的原因完全相同。

文字请求移除观察任务，保留空观察字段的兼容性。图文保留观察并允许用清楚的图像给出待确认分类。商品标题与描述只依据用户文字。分段描述允许换行，内容检查合并跨行文本。日志仅增加拒收原因或异常类型，不记录输入、图片、回复和密钥。没有自动重试。

复验时先运行以下本地测试，再在获得调用授权后，用带配件和磨损的键盘文字、无品名的图书示意图分别请求。检查文字结果没有图片观察，图文分类与观察一致。浏览器测试须确认用户主动授权、单项采纳与撤销，不提交商品。实测数据单独放在交付资料中。

~~~powershell
.\mvnw.cmd -q -f backend/pom.xml "-Dtest=ListingDraftTest,ListingAdvisorTest,AssistantServiceTest" test
~~~

本轮以上三组共 14 项通过，无失败或跳过。单元测试中的本地 HTTP 服务仅验证协议。
