# V12 即时通信设计与验收边界

基线为 feature/v11c-user-community-credit 的 16c93ba7454fc0ba5b59a24a3744da664c252717，已核验 origin 与 v11.3.0。工作区无改动，MySQL 8.4.13、迁移 12、62 张业务表。沿用 V11-C 末次 513 项后端及 106 项前端报告作比较。隔离测试库已独立迁至 V12 并通过两项 Flyway 测试。

需求包括商品咨询、双向实时同步、统一消息入口、文本表情、私有图片、商品卡、交易提示、投递回执、断线恢复、常用语、引用撤回、查询定位、会话偏好、双向阻断、举报、案件举证、隐私防骚扰、跨设备未读。用户关注不代表授权，已有交易可继续正式履约。系统消息不重复计入未读。禁止向 AI 发送私聊。

HTTP 承担鉴权与持久化，WebSocket 经一次性票据绑定身份，只推送版本化变更信号。客户端重新获取权威数据。关系双方按 ID 排序加锁，会话内序号与消息同事务写入。通过会话成员授权与显式确认维护送达、已读。图片与消息同事务保存。证据与举报只冻结选定材料并单独检查查阅资格。

验收使用新 Compose 项目 neighbortrade-v12、回环端口 18013、独立测试 MySQL 3308。旧版本目录与卷保留。检查覆盖 A–T、双用户浏览器、并发竞争、性能分级和升级前后数据。

## 版本落地与五视图

|视图|设计依据|运行边界|
|---|---|---|
|逻辑|商品咨询、用户私聊、通知分类、举报处理、案件材料五个用例组|交易身份由预约与换物提供，聊天只持有关联|
|开发|Vue ChatView、ChatRoom、core/chat.ts 与 Spring chat 包，通过 ChatEvidencePort 连接案件下载|已实现 9 个业务模块，静态扫描 18 条依赖边。DTO 与 JDBC 投影经 HTTP 交付，动态字段见接口表|
|数据|有序用户对唯一，消息和引用同会话，成员独立维护游标，材料引用关联到原消息|Flyway V13 增加 10 张表。全库 72 表 724 列，详见[数据字典](数据字典-全部72表.md)|
|运行|HTTP 写入后投递提示，WebSocket 负责在线变化，客户端按序号重新读取|10、30、50 条连接分组实测。发生丢帧、重播或断线后重新取数|
|物理|浏览器访问本机 18013，Nginx 代理至单个 Tomcat。MySQL、迁移和应用角色隔离|与 18011、18012 独立。未部署外网。聊天附件进入 V12 数据库卷|

## 质量场景

1. 两方同时首发时，只生成一个用户对会话，第二个事务取得下一个序号。
2. 收到网络错误后以原请求号重试。相同内容返回已有序号，变更内容则拒绝，避免重复业务消息。
3. 已读与撤回竞争后重新计算未读。选定材料先冻结时，普通撤回不再暴露正文，平台可按任务复核。
4. 客户端上翻时不抢滚动位置。失联时保留失败项与重试入口。登出清理草稿、请求、连接、计时器及图片 URL。

[源码与路由清单](generated/code-inventory.md) · [消息一致性](chat-message-consistency.md) · [证据治理](chat-evidence-governance.md) · [协议](../api/websocket-protocol-v12.md)

## 本轮图册

|图号|渲染图|可编辑源文件|
|---|---|---|
|51|[通信功能结构](images/51-features.svg)|[PlantUML](images/51-features.puml)|
|52|[消息中心用例](images/52-use-cases.svg)|[PlantUML](images/52-use-cases.puml)|
|53|[聊天模块的编译依赖](images/53-dependencies.svg)|[PlantUML](images/53-dependencies.puml)|
|54|[本地部署与网关](images/54-deployment.svg)|[PlantUML](images/54-deployment.puml)|
|55|[一次性票据握手](images/55-handshake.svg)|[PlantUML](images/55-handshake.puml)|
|56|[文字消息提交](images/56-text.svg)|[PlantUML](images/56-text.puml)|
|57|[图片私有存储](images/57-photo.svg)|[PlantUML](images/57-photo.puml)|
|58|[商品卡片快照](images/58-product.svg)|[PlantUML](images/58-product.puml)|
|59|[消息生命周期](images/59-lifecycle.svg)|[PlantUML](images/59-lifecycle.puml)|
|60|[送达与阅读](images/60-read.svg)|[PlantUML](images/60-read.puml)|
|61|[多端同步](images/61-devices.svg)|[PlantUML](images/61-devices.puml)|
|62|[掉线补拉](images/62-reconnect.svg)|[PlantUML](images/62-reconnect.puml)|
|63|[撤回与冻结](images/63-recall.svg)|[PlantUML](images/63-recall.puml)|
|64|[通信权限判断](images/64-block.svg)|[PlantUML](images/64-block.puml)|
|65|[举报受理与处理](images/65-report.svg)|[PlantUML](images/65-report.puml)|
|66|[交易聊天举证](images/66-evidence.svg)|[PlantUML](images/66-evidence.puml)|
|67|[记录权限与保存](images/67-retention.svg)|[PlantUML](images/67-retention.puml)|
|68|[通信核心关系（主要外键）](images/68-chat-er.svg)|[PlantUML](images/68-chat-er.puml)|
|69|[整体运行架构](images/69-system.svg)|[PlantUML](images/69-system.puml)|
|70|[全库外键关系矩阵](images/70-database.svg)|[PlantUML](images/70-database.puml)|

## 架构决策

- [ADR-030 私聊与交易边界](adr/ADR-030-私聊与交易边界.md)
- [ADR-031 短票据与同源握手](adr/ADR-031-短票据与同源握手.md)
- [ADR-032 聊天事务与事件队列](adr/ADR-032-聊天事务与事件队列.md)
- [ADR-033 序号与客户端重试](adr/ADR-033-序号与客户端重试.md)
- [ADR-034 断线校准与稳定分页](adr/ADR-034-断线校准与稳定分页.md)
- [ADR-035 多端已读高水位](adr/ADR-035-多端已读高水位.md)
- [ADR-036 事务型私有媒体](adr/ADR-036-事务型私有媒体.md)
- [ADR-037 历史商品与当前可见性](adr/ADR-037-历史商品与当前可见性.md)
- [ADR-038 屏蔽与履约分离](adr/ADR-038-屏蔽与履约分离.md)
- [ADR-039 必要材料与授权核验](adr/ADR-039-必要材料与授权核验.md)
- [ADR-040 单实例与扩展路径](adr/ADR-040-单实例与扩展路径.md)
