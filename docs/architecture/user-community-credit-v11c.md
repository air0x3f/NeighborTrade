# V11-C 用户社区与交易信用

2026-12-17 从 V11-B 的 956bbc1a087ce5d5d42797bb7088317a68af663e 创建 feature/v11c-user-community-credit。原工作区干净，与远程相同。复核主套件 489 项含 4 项跳过，前端 92 项，运行库 MySQL 8.4.13、V11、55 表 591 列。保留原环境 18011，V11-C 使用 18012 和独立卷。

买家从商品进入主页，卖家提交头像供审核、维护公开边界，关注者可独立订阅新品。交易完成触发固定期限的双盲窗口，评分解锁与正文授权分别判定。历史交易保持原授权。交易完成和首次上架只写入必要的事务事实，异步工作复用通知调度。保持普通、换物、组合各一个评价入口。验收涵盖 A–P、五种视口、迁移、并发及旧版回归。

## 五视图与接口边界

|视图|实现与约束|
|---|---|
|逻辑|八个一级模块。product.engagement 持有公开主页、头像、关注与动态。review.community 组织评价期、讨论和信用，原 user 仍负责账户与救济。|
|数据|[62 表字典](数据字典-全部62表.md)按真实元数据列出主外键、索引、检查和生成式。社区七表只新增关系和授权。私密评价与公开正文在查询端分离。|
|开发|[模块清单](generated/code-inventory.md)从 import 识别直接边。reservation 通过 common.contract.ReviewPeriodPort 在本事务回调 review，避免 reservation 直接引用 review。notification 通过两个处理端口分派租约工作。|
|运行|用户按 ID 升序锁。完成时商品和预约组先于评价窗口。评价任务取窗口再核验租约。回复、追加、隐藏同锁原评价。头像清理每五分钟至多 40 个版本。|
|物理|18012 仅绑定回环。Nginx 提供 Vue 构建结果并代理 Spring。MySQL 8.4.13、图片卷、凭据与 18011 相互隔离。单 JVM 和单实例任务调度，不宣称横向扩展实测。|

## 质量场景

在卖家只收到单方评价的 15 天内，买家多次打开公开主页，信用、评分分布、标签、大厅卖家好评及收到列表均不泄露未解锁数据。提交重试只在内容、维度、标签和授权一致时返回原记录。期限从完成时计算，配置键为 neighbortrade.review.days，默认 15，允许 1 至 365。截止判断用 UTC 库时钟。已解锁后的追加窗口为 30 天，普通回复限一次。

商品上新时，上架提交与关注者总量解耦。每批 50，游标与 Outbox 同事务，失效租约回滚。重上架仍可触发原收藏降价，首次上新只通知一次。界面获取关注关系和头像版本每组最多 50 个用户，卖家商品页保留全部公开可选状态，详情推荐仍限 6 件。公开图片请求与业务限流分离。

## 架构决策

- [ADR-024 资料公开边界](adr/ADR-024-资料公开边界.md)
- [ADR-025 头像审核与文件生命周期](adr/ADR-025-头像审核与文件生命周期.md)
- [ADR-026 方向关系与有界投递](adr/ADR-026-方向关系与有界投递.md)
- [ADR-027 评价期与历史兼容](adr/ADR-027-评价期与历史兼容.md)
- [ADR-028 评分维度和交易表现](adr/ADR-028-评分维度和交易表现.md)
- [ADR-029 复合交易的评价身份](adr/ADR-029-复合交易的评价身份.md)

## 设计图

|序号|预览|编辑|
|---|---|---|
| 36 | [用户社区功能结构](images/36-community.svg) | [源文件](images/36-community.puml) |
| 37 | [业务模块直接依赖 · 实线为源码引用](images/37-dependencies.svg) | [源文件](images/37-dependencies.puml) |
| 38 | [公开主页权限与用例](images/38-profile-usecase.svg) | [源文件](images/38-profile-usecase.puml) |
| 39 | [头像提交、复核与资源回收](images/39-avatar-sequence.svg) | [源文件](images/39-avatar-sequence.puml) |
| 40 | [头像版本状态与可见性](images/40-avatar-state.svg) | [源文件](images/40-avatar-state.puml) |
| 41 | [关注、重试与取关](images/41-follow.svg) | [源文件](images/41-follow.puml) |
| 42 | [上新事务和有界通知投递](images/42-fanout.svg) | [源文件](images/42-fanout.puml) |
| 43 | [交易评价的可见性](images/43-blind-state.svg) | [源文件](images/43-blind-state.puml) |
| 44 | [并发提交 · 同一主预约](images/44-blind-race.svg) | [源文件](images/44-blind-race.puml) |
| 45 | [评价到期的租约处理](images/45-blind-expiry.svg) | [源文件](images/45-blind-expiry.puml) |
| 46 | [回复、追加与治理互斥](images/46-reply.svg) | [源文件](images/46-reply.puml) |
| 47 | [公开信用统计口径](images/47-credit.svg) | [源文件](images/47-credit.puml) |
| 48 | [社区和评价 · 外键从子表指向父表](images/48-community-er.svg) | [源文件](images/48-community-er.puml) |
| 49 | [V12 全库关系 · 左列为子表，右列为引用的父表](images/49-database.svg) | [源文件](images/49-database.puml) |
| 50 | [V11-C 运行结构](images/50-system.svg) | [源文件](images/50-system.puml) |

全库关系图按子表列出所引用的所有父表，重复指向同一表的不同外键用倍数标识。复合外键计一次。详细列对应见字典。模块图中虚线为接口，图中其他引用反映源码而非进程间网络。
