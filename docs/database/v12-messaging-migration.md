# V12 数据库升级和恢复

产品版本 V12 对应 Flyway V13。两套演示库的 information_schema 逐列核对，原表 652 列类型、默认值、生成式、注释与 V11-C 一致。前 12 个 Flyway 版本号、校验值和成功标志逐行相同。两套源码迁移共 26 个文件通过基准校验。

|指标|V11-C|V12|
|---|---:|---:|
|tables|62|72|
|columns|652|724|
|indexes|262|299|
|generated|13|13|
|PRIMARY KEY|62|72|
|UNIQUE|61|67|
|FOREIGN KEY|132|155|
|CHECK|219|234|

|脚本|Flyway 校验|本机文件 SHA-256|
|---|---:|---|
|V1__create_user_and_role_tables.sql|2075148896|`aa126b8d99fdc006a2fea40db8d8996c230fa79e09baf59bb0bcc96f9756109c`|
|V2__create_product_tables.sql|1350330012|`6afd02782c4d7b50e1fb52567860adf5eb63b8fd13467e8b643b5034aae8b3a0`|
|V3__create_reservation_tables.sql|1101692903|`4d7aca1096e085029d66e239b17933e16251bd7400a2df6add09a2a678cd400f`|
|V4__create_review_and_dispute_tables.sql|-683755192|`205039bdf67ece1ed87e2988c65adccbc258399a21f69756b53d3f200755f9a8`|
|V5__create_punishment_and_association_tables.sql|-1322609731|`476022bd7a2a80fb9867803781db4874c428c82bb42c5607a649cfce47578846`|
|V6__create_notification_task_audit_tables.sql|-525248378|`a312b6d80a0bc4c41cc88012ff0df10ef2e10c9ac29883938f2527c0a9dfd574`|
|V7__initialize_base_data.sql|913306415|`dae8beaf76c839745a3159a442bff427e99c640908af7bef99d65441877a7e94`|
|V8__extend_exchange_and_governance.sql|-468522449|`50bc0c86331459e421e17873fca5e807219b3acee8cb2560266fba042fe115a3`|
|V9__add_structured_trade_intents.sql|610948548|`fcfe991082e8f4a40e91f30229d86d65921cca7577b97ff6120dc4afaa978232`|
|V10__add_trade_coordination.sql|-1302342023|`36c1b707528a12836045b13d2ea2350a3c8aa06005c89b6bcd2fad11c28e3561`|
|V11__product_engagement.sql|2071601722|`85547388c716b0d04d2dd51112e122ad4ac4aa4ed8726da124b94b89b81ee212`|
|V12__user_community_credit.sql|-430320890|`8e8f5efca6ec3b19c163518951d7cd30946fbedfb8ac2fab5fbe073d336f8467`|
|V13__instant_messaging.sql|301961576|`29d7a61969ae284e08e7fec815578a0785cb46e0f98868753d34ea6995854179`|

## 升级与复原

独立空库已执行 V1–V13，隔离测试库从 V12 迁至 V13，再次启动能通过已有 V13 历史校验。MigrationCli 对更高版本仍拒绝自动配置。实际应用权限只授予业务表 DML。

升级其他环境前停止写入，备份原库、原图片与证据卷、对应配置和版本号，在隔离实例恢复并核对 Flyway 历史。执行迁移入口，检查 13 条成功记录、运行账号权限和私聊读写。失败时停止新版本流量，保留失败实例供排查，将原备份恢复到独立实例并切回原应用和对应存储。禁止删除历史、手改校验值或把新库直接给旧版。迁移后新增消息需独立对账。未在生产执行恢复演练。

[字段、索引与约束](../architecture/数据字典-全部72表.md)
