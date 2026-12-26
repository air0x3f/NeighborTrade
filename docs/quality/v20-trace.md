# V20 版本和需求追踪

本地逐项用 git merge-base --is-ancestor 核对交付点，GitHub Actions API 核对运行提交与结果。下表分支为来源，交付点为当时版本。早期主线按现存 main 记录。各代迁移表示当时最高脚本号。

|交付|来源|完整提交|迁移|本地标签|同提交 CI|
|---|---|---|---|---|---|
|V11-A 当前主线|main|d20cb3748707213bf13cdab8f68918305c9959f9|V10|无|[成功](https://github.com/air0x3f/NeighborTrade/actions/runs/49230584791)|
|08-V11-B|feature/v11b-product-engagement|956bbc1a087ce5d5d42797bb7088317a68af663e|V11|v11.2.0|[成功](https://github.com/air0x3f/NeighborTrade/actions/runs/50051195921)|
|09-V11-C|feature/v11c-user-community-credit|16c93ba7454fc0ba5b59a24a3744da664c252717|V12|v11.3.0|[成功](https://github.com/air0x3f/NeighborTrade/actions/runs/50234097979)|
|10-V12|feature/v12-instant-messaging|b7dcf61015cbb0d7ce1d0edadd16314db454e823|V13|v12.0.0|[成功](https://github.com/air0x3f/NeighborTrade/actions/runs/50484029954)|
|11-V13|feature/v13-negotiation-trading|28f99442db972dee6efe2431111bd97e45b278d0|V14|无|[成功](https://github.com/air0x3f/NeighborTrade/actions/runs/50589794046)|
|11A-V13-R1|fix/v13-acceptance|7e56f3c87644b78ca2268a683176317c7a807632|V15|v13.0.0|[成功](https://github.com/air0x3f/NeighborTrade/actions/runs/50725927123)|
|12-V14|feature/v14-community-handover|927d8cf0c27e3ceda9b2e88a4dc753bc92d91b7a|V16|v14.0.0|[成功](https://github.com/air0x3f/NeighborTrade/actions/runs/50813493450)|
|13-V15|feature/v15-exchange-matching|4c42952c17ad43efa3f7aa19bdebd77f12946a40|V17|v15.0.0|[成功](https://github.com/air0x3f/NeighborTrade/actions/runs/50939689674)|
|14-V16|feature/v16-ai-assistance|bb3fe42a28bdecf3f1bd860acc07a8d9ce0bb494|V17|无|[成功](https://github.com/air0x3f/NeighborTrade/actions/runs/51030912832)|
|14-V16-R1|feature/v16-ai-assistance|2f5a1ae5a34298a9afa1883ce24e9c2f77b76d0f|V17|无|[成功](https://github.com/air0x3f/NeighborTrade/actions/runs/51070915061)|
|14-V16-R2|feature/v16-ai-assistance|4526410275c71d39ed7f36353782e8bbe4834b19|V17|无|[成功](https://github.com/air0x3f/NeighborTrade/actions/runs/51090560134)|
|14-V16-R3|feature/v16-ai-assistance|73732938638b0ad6f64089d10639e5ceba79b357|V17|无|[成功](https://github.com/air0x3f/NeighborTrade/actions/runs/51093778822)|
|14-V16-R4|feature/v16-ai-assistance|6766bf2243fbc25cf20b878515e71300f001870c|V17|v16.0.0|[成功](https://github.com/air0x3f/NeighborTrade/actions/runs/51249152687)|
|15-V17|feature/v17-operations|91d2d7dc0381e5982e785ae81600862652b7779f|V18|无|[成功](https://github.com/air0x3f/NeighborTrade/actions/runs/51257134362)|
|15-V17-R1|feature/v17-operations|6f59f360db4ab40196a8de0f5cfffb91f41ec0b4|V18|v17.0.0|[成功](https://github.com/air0x3f/NeighborTrade/actions/runs/51587307001)|
|16-V18|feature/v18-account-safety|5af6b28ed8bc81bc964b6fce7dc1e138bb7c3f69|V19|v18.0.0|[成功](https://github.com/air0x3f/NeighborTrade/actions/runs/51920990362)|
|17-V19|feature/v19-quality|b438932fb1268a10207fa96067f4d64dc4880a3f|V19|无|[成功](https://github.com/air0x3f/NeighborTrade/actions/runs/51924546651)|
|17-V19-R1|feature/v19-quality|63f3cbed4de13c2308a235ff78e333b5bde8956f|V19|v19.0.0|[成功](https://github.com/air0x3f/NeighborTrade/actions/runs/51954630725)|

17 套历史交付的清单均独立核验。V13-R1 标签指向 7e56f3c，已继承。该分支后来追加的 5c87ff0 仅改 public-deployment.md，记录小内存主机制品构建事故、路径响应和历史服务期限，未随版本合并。运维说明已吸收串行停写构建建议，旧公网地址与运维身份不作为当前入口。没有重复合并历史分支。

## 从需求到实测

代码列为 backend/src/main/java/com/neighbortrade/module 下的模块。页面从 frontend/src/core/router.ts 进入，测试按类名在 backend/src/test 中检索。图片序号指交付资料 05 目录，未走过页面的不列图片。单次演示不证明所有拒绝路径。

|需求|界面与图号|接口示例|模块与数据|测试与范围|
|---|---|---|---|---|
|注册、登录、账号保护|/safety|/api/auth/login|user、users|SafetyIntegrationTest，隔离邮件|
|审核、上架与搜索|/publish、/audit、/，11、16、01|/api/products|product、products|ProductAuditWorkflowIntegrationTest，实测|
|商品信用与收藏提醒|/products/:id、/favorites，02、10|/api/my/favorites/{id}|product、product_price_events|EngagementIntegrationTest，实测改价|
|关注与匿名评价|/reviews，08|/api/reservations/{id}/reviews|review、reviews|BlindReviewIntegrationTest，双方各一次|
|预约、分组和候补|/trades，13|/api/reservations|reservation、reservation_waitlist|ReservationIntegrationTest、TradeCoordinationIntegrationTest|
|协商取消与通知|/trades/:id，05|/api/my/notifications/unread-count|notification、scheduled_tasks|CancellationIntegrationTest，计时与升级由隔离库验证|
|聊天、附件与举报|/chat|/api/chat/peers/{id}/messages|chat、chat_messages|ChatIntegrationTest，双端收信|
|求购、私价与凭证|/demands、/negotiations、/confirmation/:id，09、04、07|/api/negotiations|negotiation、negotiation_items|TradingIntegrationTest，正式报价与完成|
|社区、交接点与核销|/spaces，03、06|/api/my/meet/{id}|reservation、meet_proofs|MeetIntegrationTest，实测两次|
|多件换物|/exchanges，17、18|/api/exchanges/sets|reservation、exchange_snapshots|SwapSetTest，双方各两件|
|案件、限制、申诉|/governance，19|/api/cases|dispute、evidences|PlatformGovernanceIntegrationTest、FullScopeIntegrationTest，实测材料权限|
|AI 辅助与人工复核|/assistant，20|/api/assistant/chat|assistant、可选模型|ListingDraftTest，V20 只验降级|
|运营、导出与复核|/operations，21|/api/ops/board|operations、audit_logs|OperationsIntegrationTest，运营页实测|
|质量与恢复|/，01|/api/products|product、reservation_snapshots|ProductPublicApiIntegrationTest，短页精确总数|

评分依据参阅[逐项核对](课程评分逐条核对.md)。当前五视图采用[设计主文档](../architecture/架构设计说明书.md)，完整字段见[数据字典](../architecture/数据字典-全部102表.md)，运行接口见[OpenAPI](../api/openapi.yaml)。历史未提供的教师确认、检查点、六周连续开发凭证均未补造。
