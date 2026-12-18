# V11-C 数据设计、迁移、授权与恢复

产品 V11-C 对应 Flyway V12。聊天属于后续产品版本。[完整字典](../architecture/数据字典-全部62表.md)与[关系图](../architecture/images/49-database.svg)覆盖业务表，统计排除 flyway_schema_history。索引包含主键与约束支撑索引，每表按索引名计一次。

|实测指标|V11-B|V11-C|增加|
|---|---:|---:|---:|
|Flyway|11|12|1|
|表|55|62|7|
|字段|591|652|61|
|主键|55|62|7|
|唯一约束|59|61|2|
|外键|120|132|12|
|CHECK|204|219|15|
|生成列|12|13|1|
|索引|243|262|19|

## 数据和授权

- [新增迁移](../../database/migration/V12__user_community_credit.sql)只增加 community_profiles、avatar_versions、user_follows、community_publications、review_windows、review_details、review_messages。没有改写历史评价或把旧私人简介复制为公开资料。active_slot 对 PENDING 和 APPROVED 分槽，终态不占槽。
- 对照[校验清单](../../database/MIGRATION-SHA256-current.txt)及 backend/src/main/resources/db/migration 验证两份文件。原 V1–V11 保留。隔离测试库从 V11 升级，本轮 Compose 空库顺序迁移。最终重复启动 12 条成功，最高序号 12，FlywayMigrationTest 验证无待执行版本。
- 迁移角色执行 DDL，应用角色仅获逐表查询、插入、更新和删除权限。使用 [授权清单](../../backend/scripts/grant-app.sql)和 [容器副本](../../backend/src/main/resources/deployment/grant-app.sql)，由迁移入口处理实际目标。升级时要同步新增七表的授权，避免只迁结构。核对 SHOW GRANTS 的用户、主机和库名，禁止把开发库模板直接套用在其他实例。禁止应用账号获得建表、授权或改写迁移历史的权限。
- 查询计划与局限见[实测](v11c-query-plans.md)。公开商品列表在 1 条及 20 条时均为 3 次 SELECT。此计数不包括浏览器获取图片和独立身份请求。

## 备份与恢复操作顺序

1. 记录 Git 版本、MySQL 版本、数据库名、卷标识、Flyway 清单及 UTC 时间。核实是目标项目，暂停该项目写入和调度，保留数据库运行。
2. 在同一静止窗口用受控备份账号导出含历史表的一致性快照，同步备份商品、证据、头像原图与小图所在存储。单独加密托管凭据。记录文件数量、摘要和各表计数，验证备份可读后恢复服务。备份不得进入 Git 或交付 ZIP。
3. 恢复到新建隔离库和新卷，先用匹配版本恢复并核对授权、迁移校验、各表计数、文件摘要、公开与待审头像权限、订单快照和未解锁评价。保持外部通知关闭。升级前再留可恢复副本。
4. 确认业务方接受后再切换。失败时保留失败现场，回到原应用、原库和匹配的文件快照。新产生的交易须先对账。不要靠删除迁移记录或降级改表回退。本次没有实施灾备恢复演练或生产切换。
