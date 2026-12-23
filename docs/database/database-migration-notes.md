# NeighborTrade 数据库迁移设计说明

## 产品 V17 对应 Flyway V18

保留 V1 至 V17。新增运营角色及六张表，见[字典](../architecture/数据字典-全部94表.md)。只在独立实例启动迁移，迁移器允许已有的 1 至 18 版。应用账号可写分类和内容，命令仅追加，文件仅增查删。升级前做一致性备份，恢复时用新卷逐表核对，再切换到相同版本的应用。严禁直接倒退 Flyway 或覆盖旧卷。

V16 产品版本保持 Flyway V17 和原授权，见[固定分组和恢复边界](v16.md)。

## V15 · V17 升级

[升级与恢复](v15.md)。保留 V1 至 V16 两份脚本及校验值。

**V13 更新**　V13 产品升级至 V14 迁移，需同步运行账号授权。详见 [迁移和恢复](v13-negotiation-migration.md)。 [操作和版本边界](../delivery/V13交接.md)

---

以下保留原版本记录。

## V12 · 2026-12-19

V12 采用 Flyway V13。双目录迁移和历史摘要已复核。[迁移与复原](v12-messaging-migration.md) · [执行计划](v12-query-plans.md)。

---

## V11-C · 2026-12-18

[当前迁移与恢复手册](v11c-migration.md)覆盖 62 张表。V12 迁移与产品版本号独立。仅在隔离测试库和本版独立 Compose 库验证。下面保留各历史版本记录，不沿用旧版授权数量。

## V11-B 当前迁移与权限

首次部署从 V1 顺序运行到 V11，V10 升级只应用 V11__product_engagement.sql。两组文件按字节一致，见 [SHA-256](../../database/MIGRATION-SHA256-current.txt)。历史文件不改。旧版说明按各自记录时间阅读。

|本轮新表|用途和额外索引|
|---|---|
|product_favorites|收藏和订阅，个人时间流、商品订阅扫描|
|product_footprints|最近访问，个人时间流，MySQL 自动补足商品外键索引|
|browsing_preferences|本人开关，以用户为主键|
|product_view_guards|按商品和指纹去重，过期时间索引|
|product_activity_daily|商品和 UTC 日联合主键|
|search_history|用户与词联合主键，取近期记录|
|search_samples|词与搜索散列联合主键，七天窗口索引|
|product_price_events|事件主键，商品与事件 ID 索引|

新增 32 列、8 个主键、9 个外键、7 个 CHECK、7 个显式二级索引和 1 个 InnoDB 外键辅助索引。已有表无字段变更。当前 55 表、591 列、120 外键、204 CHECK、12 生成列。详见 [完整字典](../architecture/数据字典-全部55表.md)。V11 以 ROW_NUMBER 生成原已审核且上架商品的价格基准，不制造降价、浏览和收藏。升级时应暂停旧写入，先备份数据库、图片卷与匹配的配置，在其他隔离实例核对恢复。MySQL DDL 可能隐式提交，失败时停止应用并核对 Flyway 记录及实际对象，不盲目 repair，不删卷，不回写旧迁移。

独立 migrate 服务执行结构升级及授权。backend/scripts/grant-app.sql 与迁移引导同步前向授权。实际容器中 neighbortrade_app 的 SELECT、INSERT、UPDATE、DELETE 各覆盖 55 张业务表。额外查询和权限复核应使用授权的运维身份。生产未执行。

## 早期设计记录

> 适用数据库：MySQL 8.4 LTS。本文说明 V1-V7 迁移脚本的设计取舍、数据库能保证的约束，以及必须由后端事务/服务层保证的业务规则。

## 1. 目标与边界

本文档对应第一版数据库设计，覆盖用户与权限、商品、预约、交易约定、评价、纠纷、处罚、账户关联、通知、任务和审计，共 31 张表。

第一版不包含：

- 在线支付、资金托管、退款和结算。
- 第三方物流接口、运单和实时轨迹。
- 复杂信用评分算法。
- Redis、RabbitMQ、Kafka 等基础设施。

所有迁移文件只负责“结构 + 基础数据”，不包含业务接口代码，也不包含任何真实凭据。

## 2. 31 张表总览

| # | 表 | 作用 | 关键约束/说明 |
|---|---|---|---|
| 1 | `users` | 用户账号、联系方式、状态 | 用户名/邮箱/手机号唯一；邮箱或手机号至少一个；不物理删除 |
| 2 | `roles` | 角色定义 | `role_code` 唯一；基础角色 ID 固定 1/2/3 |
| 3 | `user_roles` | 用户-角色多对多 | 联合主键；`granted_by`/`granted_at` 留痕 |
| 4 | `categories` | 商品分类树 | `category_code` 唯一；父分类自引用 `RESTRICT` |
| 5 | `products` | 商品主表 | 审核状态与上架状态分离；不保存预约占用字段；ngram 全文索引 |
| 6 | `product_images` | 商品图片元数据 | 只存 `object_key`；每商品最多一张封面（生成列唯一） |
| 7 | `product_audits` | 商品审核历史 | `(product_id, audit_round)` 唯一；追加写入 |
| 8 | `reservations` | 交易预约 | `active_product_id` 生成列 + 唯一索引保证有效占用唯一 |
| 9 | `reservation_snapshots` | 预约创建时商品快照 | 一预约一份；保存标题、价格、分类名、成色、地区等 |
| 10 | `reservation_snapshot_images` | 快照图片 | 与商品后续修改隔离；`object_key` 保存位置 |
| 11 | `trade_arrangements` | 交易约定版本 | `(reservation_id, version_no)` 唯一；同一预约仅一个 `CONFIRMED` 版本 |
| 12 | `cancellation_requests` | 双方协商取消申请 | 同一预约最多一条 `PENDING`；`notice_notification_id` 只引用成功通知 |
| 13 | `reviews` | 双向评价 | 同一预约同一评价人最多一条 |
| 14 | `dispute_cases` | 普通交易纠纷案件 | 案件编号唯一；关联真实预约 |
| 15 | `evidences` | 纠纷/账户关联证据 | 两类案件二选一（XOR）；保存来源、提交人、对象 key |
| 16 | `case_decisions` | 纠纷处理决定 | 按 `subject_role + decision_round` 唯一；买卖双方分别认定 |
| 17 | `evidence_links` | 证据与案件/决定/申诉/处罚的多态关联 | 唯一关联；`target_type` 有 CHECK；目标由应用校验 |
| 18 | `appeals` | 交易纠纷申诉 | 一个最终处理决定原则上仅一条正式申诉 |
| 19 | `reexaminations` | 交易纠纷重新审查 | 同一申诉多轮；`(appeal_id, round)` 唯一；同一时刻最多一条处理中 |
| 20 | `punishments` | 处罚记录 | 永久限制无到期时间；临时处罚必须有到期时间 |
| 21 | `punishment_approvals` | 永久处罚初次双人复核 | 一处罚一条；提议人与复核人不能相同 |
| 22 | `punishment_suspension_requests` | 处罚暂停独立审批与执行 | 申请人/审批人分离；原决定人不能审批；范围 JSON 非空；历史保留 |
| 23 | `punishment_action_logs` | 处罚操作历史 | 暂停/恢复/延长/解除/到期/暂停审批均追加日志 |
| 24 | `account_association_cases` | 账户关联调查案件 | 原账户、疑似账户、线索、结论分开保存 |
| 25 | `account_association_appeals` | 账户关联申诉 | 与交易纠纷申诉分表；同一案件同一用户一条 |
| 26 | `account_association_reexaminations` | 账户关联重新审查 | 同一申诉多轮；`(appeal_id, round)` 唯一；同一时刻最多一条处理中 |
| 27 | `notifications` | 站内通知 | 接收人、业务类型/ID、发送状态、`dedupe_key`；成功通知生成列 |
| 28 | `notification_delivery_attempts` | 通知投递尝试 | `(notification_id, attempt_no)` 唯一；保存失败原因和重试时间 |
| 29 | `case_deadlines` | 案件期限 | 取消确认 48 小时只引用成功通知并精确 48 小时 |
| 30 | `scheduled_tasks` | 定时/重试任务 | `idempotency_key` 唯一；租约、重试次数、幂等键 |
| 31 | `audit_logs` | 重要操作审计 | 只追加；操作人、动作、业务对象、摘要、请求 ID |

## 3. 通用约定

### 3.1 主键和 ID

- 所有业务实体主键为 `BIGINT UNSIGNED`，由应用层生成，不使用 `AUTO_INCREMENT`。
- 角色 ID 固定为 1/2/3，分类 ID 使用 1001-1999。应用层生成器必须避开这些保留段，建议从 `10^12` 开始。
- `user_roles` 使用 `(user_id, role_id)` 联合主键；其余表都有单列主键。
- 迁移脚本没有 `AUTO_INCREMENT` 列；实际验证查询结果为 0。

### 3.2 时间

- 业务时间统一使用 `DATETIME(3)`，建议按 UTC 存储。
- 定时任务、取消期限、卖家响应期限必须使用服务器时间，不能使用客户端浏览器时间。
- `created_at`/`updated_at` 使用数据库默认值和 `ON UPDATE`；追加型历史表只有 `created_at`/业务时间，没有 `updated_at`，避免被误改。

### 3.3 状态字段

- 状态使用 `VARCHAR + CHECK`，没有使用 MySQL `ENUM`。这样状态值在 SQL 中可读，新增状态时用新迁移修改 CHECK 更明确。
- CHECK 只能保证值合法，**不能保证状态迁移合法**。例如数据库允许把 `COMPLETED` 改成 `ACCEPTED`，应用层必须用状态机拒绝。
- 所有状态迁移都应在事务中锁定对应行，并写 `audit_logs`。

### 3.4 删除策略

- 所有外键都是 `ON DELETE RESTRICT`，没有 `CASCADE` 或 `SET NULL`。
- 用户、商品、预约、评价、纠纷、证据、处罚、审计历史都不做物理删除。
- 业务状态变化用状态字段表达；对象存储文件按保留策略单独清理，不能因为清理文件而删除数据库历史记录。

### 3.5 金额与灵活结构

- 商品价格使用 `DECIMAL(10,2)`，避免浮点误差。
- JSON 只用于 `scheduled_tasks.payload`，用于任务参数等确实需要灵活结构的场景；核心业务字段不放进 JSON。

## 4. 关键模块设计

### 4.1 用户与权限

- `users.status`：`ACTIVE`、`SUSPENDED`、`BANNED`、`DEACTIVATED`。
- `password_hash` 只保存哈希，禁止明文；具体哈希算法由后端决定。
- `roles` 初始化 `USER`、`AUDITOR`、`ADMIN` 三个角色。
- `user_roles` 记录谁在什么时间授予角色；没有单独的权限表，权限由后端按角色编码和资源归属判断。
- 数据库不保证“只有 ADMIN 能授予 ADMIN”这类规则，必须由服务层鉴权。

### 4.2 商品

- `products.audit_status`：`PENDING`、`APPROVED`、`REJECTED`。
- `products.listing_status`：`DRAFT`、`LISTED`、`DELISTED`、`SOLD`。
- 两个状态分开，避免“审核通过”被误当成“已上架”。
- `products` **没有** `reserved`/`locked`/`occupied` 字段。商品是否被占用，必须以 `reservations.active_product_id` 的有效记录为准。
- `product_images` 只保存 `object_key`、bucket、MIME、大小等元数据，不保存永久公开 URL。
- `product_images.cover_product_id` 是生成列：`is_cover=1` 时等于 `product_id`，否则为 `NULL`；唯一索引保证每个商品最多一张封面。
- `product_audits` 以 `(product_id, audit_round)` 唯一，保存每轮审核结论和审核时商品 `updated_at` 快照，追加写入。
- `products.ft_products_search` 是 `title + description` 的 ngram 全文索引，用于中文商品搜索；分类、地区、价格、发布时间另有普通索引。
- 应用层必须保证：
  - 只有商品发布者本人能编辑/下架。
  - 只有 `audit_status='APPROVED'` 且 `listing_status='LISTED'` 的商品可被预约。
  - 商品修改后如需重新审核，先转审核状态，不能直接继续被预约。
  - 分类必须存在且启用；分类树不能形成环。

### 4.3 预约与有效占用

#### 状态

有效占用状态：

- `PENDING`
- `ACCEPTED`
- `CANCEL_PENDING`
- `PLATFORM_REVIEW`

终态：

- `REJECTED`
- `EXPIRED`
- `CANCELLED`
- `COMPLETED`
- `FORCE_TERMINATED`

#### 生成列与唯一索引

```sql
active_product_id BIGINT UNSIGNED
  GENERATED ALWAYS AS (
    CASE
      WHEN status IN ('PENDING', 'ACCEPTED', 'CANCEL_PENDING', 'PLATFORM_REVIEW')
        THEN product_id
      ELSE NULL
    END
  ) STORED
```

- 对 `active_product_id` 建 `UNIQUE` 索引。
- MySQL 唯一索引允许多个 `NULL`，所以历史终态预约可以无限保留。
- 同一商品同一时刻只能有一条有效占用预约；数据库唯一索引是最后一道并发保护。
- 商品被终态释放后，旧预约的 `active_product_id` 自动变 `NULL`，新预约可插入。

#### 创建预约的事务

应用层必须在一个事务中完成：

1. `SELECT ... FROM products WHERE id = ? FOR UPDATE` 锁定商品行。
2. 校验商品存在、卖家是当前 `seller_id`、买家不是卖家。
3. 校验 `audit_status='APPROVED'`、`listing_status='LISTED'`。
4. 校验没有其他有效预约（唯一索引兜底）。
5. 插入 `reservations`，`respond_by_at = 服务器当前时间 + 24 小时`。
6. 插入 `reservation_snapshots` 和快照图片，快照内容从当前商品复制。
7. 写审计日志，提交事务。

如果唯一索引冲突，应用应回滚并返回“商品已被预约”，不能吞掉错误后继续插入。

#### 卖家响应超时

- `reservations.respond_by_at` 是卖家响应期限的**唯一业务字段**。
- 定时任务扫描 `status='PENDING' AND respond_by_at <= NOW(3)` 的预约，锁定行后再次校验状态和期限，更新为 `EXPIRED`、写入 `closed_at`/`close_reason`，写审计日志并通知买家。
- 超时处理与卖家接受并发时，双方都必须锁定同一预约行；先拿到锁的一方决定结果，后到者重新检查状态。
- `case_deadlines` 不重复保存 `SELLER_RESPONSE`，避免与 `respond_by_at` 形成两个事实来源。

#### 状态迁移（应用层）

数据库只校验状态值，应用层状态机至少应拒绝：

- `PENDING -> COMPLETED`（未接受不能完成）。
- 终态 -> 任何有效状态。
- `REJECTED/EXPIRED/CANCELLED/COMPLETED/FORCE_TERMINATED` 再次被占用。
- 非管理员执行 `FORCE_TERMINATED`。
- 未经双方协商直接写 `CANCELLED`。

### 4.4 取消申请与 48 小时期限

#### 申请

1. 任意一方发起取消，写入 `cancellation_requests.status='PENDING'`。
2. 记录 `requested_by`、`requested_at`（`created_at`）、`request_reason`。
3. 记录 `reservation_status_before`，用于另一方拒绝后恢复原状态。
4. 预约状态改为 `CANCEL_PENDING`；此时 `active_product_id` 仍为 `product_id`，商品继续被占用。
5. 同一预约同一时刻只能有一条 `PENDING` 取消申请，由 `pending_reservation_id` 生成列唯一索引保证。

#### 通知成功才起算

- `notifications.sent_at` 是唯一的交付时间事实；只有 `delivery_status='SENT'` 且 `sent_at` 非空时，`notifications.successful_notification_id` 生成列才有值。
- `cancellation_requests.notice_notification_id` 指向那条成功通知，**不保存** `notice_sent_at` 或 `deadline_at`。这样取消申请不再产生第二套时间值。
- `case_deadlines` 中创建一条 `CANCELLATION_CONFIRMATION`：
  - `start_notification_id` 指向同一成功通知，外键引用 `notifications.successful_notification_id`。
  - `started_at = notifications.sent_at`（必须相等，应用层保证）。
  - `deadline_at = started_at + 48 小时`。
  - 数据库 CHECK 强制：该类型必须有 `start_notification_id`，且截止时间精确等于起算时间 + 48 小时。
- 如果通知是 `PENDING`/`FAILED`，`successful_notification_id` 为 `NULL`，取消申请和案件期限的外键都会拒绝引用它，因此**失败通知无法开始倒计时**。应用层仍必须先确认 `notifications.sent_at`，再写 `started_at`。

#### 时间线

| 时间 | 动作 |
|---|---|
| T0 | 发起取消申请，预约进入 `CANCEL_PENDING` |
| 通知成功后（Tnotice） | 写 `notice_notification_id`，创建 `case_deadlines`，开始 48 小时 |
| Tnotice + 24h | 发送第一次提醒，记录 `reminded_24h_at`；`scheduled_tasks` 幂等键防重复 |
| Tnotice + 40h | 发送第二次提醒，记录 `reminded_40h_at`；同一幂等键防重复 |
| Tnotice + 48h | 预约进入 `PLATFORM_REVIEW`，记录 `escalated_at`；**不自动取消、不自动视为同意** |
| 平台审查后 | 同意：预约 `CANCELLED`；拒绝：恢复 `reservation_status_before`；管理员强制终止：`FORCE_TERMINATED` |

- 48 小时到期后，取消申请仍保持 `PENDING`，直到管理员/双方处理；`pending_reservation_id` 仍然占用，防止重复申请。
- 平台审查期间预约继续有效，商品继续占用。
- 同意取消：申请 `APPROVED`，预约 `CANCELLED`，写 `closed_at`，释放占用。
- 拒绝取消：申请 `REJECTED`，预约恢复到 `reservation_status_before`，商品继续占用。
- 发起人撤回：申请 `WITHDRAWN`，预约恢复原状态。
- 数据库 CHECK 保证 `responded_by` 与 `requested_by` 不同；应用层还要校验响应人确实是另一方。

#### `CANCELLED` 与 `FORCE_TERMINATED`

- `CANCELLED`：双方协商一致后取消，是交易双方的结果。
- `FORCE_TERMINATED`：管理员经过平台介入、审查后强制终止，是平台处置结果。
- 两者是完全不同的终态，不能合并。
- 强制终止不自动认定任何一方违规；是否处罚必须另行经过纠纷调查、处理决定和处罚流程。
- 数据库没有触发器把 `FORCE_TERMINATED` 自动转成处罚或违规记录。

### 4.5 交易约定版本

- `trade_arrangements` 每个版本一行，`(reservation_id, version_no)` 唯一。
- `status`：`DRAFT`、`PENDING_CONFIRMATION`、`CONFIRMED`、`SUPERSEDED`、`REJECTED`。
- `is_key_change=1`：修改交易方式、交接时间、地点/邮寄地址、其他直接影响履约的事项，必须双方重新确认。
- `is_key_change=0`：普通备注，不要求双方重新确认，但仍保留版本和通知记录。
- `confirmed_reservation_id` 是生成列：仅 `CONFIRMED` 时等于 `reservation_id`；唯一索引保证同一预约同一时刻只有一个已确认版本。
- 重要变更流程：
  1. 创建新版本 `PENDING_CONFIRMATION`，旧 `CONFIRMED` 版本继续有效。
  2. 双方分别确认，写入 `buyer_confirmed_at`、`seller_confirmed_at`。
  3. 事务内先把旧版本改为 `SUPERSEDED` 并写 `superseded_at`，再把新版本改为 `CONFIRMED` 并写 `confirmed_at`。
  4. 如果顺序反过来，唯一索引会阻止两个 `CONFIRMED`；因此必须在同一事务内先释放旧槽位。
- 普通备注流程：创建 `is_key_change=0` 的版本，直接确认/生效，旧版本 `SUPERSEDED`，通知另一方。
- 数据库 CHECK 保证：`CONFIRMED` 且 `is_key_change=1` 时，双方确认时间都必须非空。
- 数据库不记录“确认人 ID”，只记录确认时间；应用层必须确认操作者确实是买家/卖家，不能只凭请求参数。

### 4.6 评价

- `reviews` 通过 `reservation_id` 关联真实预约。
- `UNIQUE (reservation_id, reviewer_id)` 保证同一预约同一评价人最多一条。
- 买卖双方各自最多一条；`reviewer_id <> reviewee_id`。
- 应用层必须校验：
  - 预约状态是 `COMPLETED`。
  - 评价人是该预约的买家或卖家。
  - 被评价人是另一方。
  - 评价窗口（如完成后 30 天）由业务配置控制；数据库不保存窗口规则。

### 4.7 纠纷、证据、决定、申诉、重新审查

- `dispute_cases` 一个纠纷案件可以有多条处理决定。
- `case_decisions` 以 `(dispute_case_id, subject_role, decision_round)` 唯一：
  - `subject_role` 只能是 `BUYER`/`SELLER`，保证双方分别调查。
  - `responsibility_result` 至少支持 `NO_VIOLATION`、`VIOLATION`、`INSUFFICIENT_EVIDENCE`。
  - 同一轮同一方不能重复下结论；需要改判时增加 `decision_round`。
- `evidences` 的 `dispute_case_id` 与 `account_association_case_id` 必须二选一：
  - 同时为空或同时非空都会被 CHECK 拒绝。
  - 普通纠纷外键在 V4 创建；账户关联外键在 V5 末尾用 `ALTER TABLE` 补齐。
  - 证据保存来源、提交人、提交时间、对象 key、bucket、MIME、大小、SHA-256 等。
- `evidence_links` 是多态关联，`target_type` 允许：
  `DISPUTE_CASE`、`CASE_DECISION`、`APPEAL`、`ACCOUNT_ASSOCIATION_CASE`、`ACCOUNT_ASSOCIATION_APPEAL`、`REEXAMINATION`、`ACCOUNT_ASSOCIATION_REEXAMINATION`、`PUNISHMENT`。
  数据库没有目标表外键；应用层必须校验目标存在、属于同一案件、当前用户有权限。
- `appeals` 通过 `UNIQUE (case_decision_id)` 保证一个最终处理决定原则上只有一次正式申诉；该唯一约束**保留不变**。
- `reexaminations`：
  - `reexamination_round` 从 1 开始，`UNIQUE (appeal_id, reexamination_round)` 保证同一申诉的轮次不重复。
  - `open_appeal_id` 是生成列：`PENDING`/`IN_PROGRESS` 时等于 `appeal_id`，唯一索引保证同一申诉同一时刻最多一条处理中记录。
  - 已完成、已拒绝、已取消的记录生成列为 `NULL`，不占用“处理中”槽位；历史记录永久保留。
  - 记录申请人、申请时间、申请理由、新证据摘要、审核人员、审核理由、处理结果、受理/完成时间和新决定 ID。
  - `status` 支持 `PENDING`、`IN_PROGRESS`、`COMPLETED`、`REJECTED`、`CANCELLED`。
  - `new_evidence_summary` 非空；`reviewer_id <> applicant_id` 由 CHECK 保证。
  - `result_decision_id` 唯一；`OVERTURN`/`PARTIAL_OVERTURN` 必须有新决定，`UPHOLD` 不得挂新决定。
- `account_association_reexaminations` 采用同样的多轮设计：
  - `UNIQUE (appeal_id, reexamination_round)`。
  - `open_appeal_id` 唯一索引限制同一申诉同时只有一条 `PENDING`/`IN_PROGRESS`。
  - 同样记录申请人、申请理由、新证据摘要、审核人员、审核理由、结果和时间。
  - 不设置新决定 ID，因为账户关联案件没有 `case_decisions` 表。
- 应用层必须校验：
  - 只有案件参与人可以提交证据/申诉。
  - 只有 `is_final=1` 的决定可申诉。
  - 申诉在期限内。
  - 相同证据/理由不得重复提交；应用应保存规范化指纹并做审核。
  - 重新审查人员与原审查人员、原调查人员独立（数据库只能校验其不同于申请人）。
  - 只有上一轮结束后才创建下一轮；数据库唯一索引只是并发兜底。
  - 不能因为预约 `FORCE_TERMINATED` 就自动认定违规。

### 4.8 处罚、永久限制复核与暂停独立审批

#### 处罚主表

- `punishments`：
  - `punishment_type`：警告、功能限制、临时封禁、永久封禁、内容移除。
  - `scope_code`：账户、登录、发布、交易、沟通、全部。
  - 临时处罚必须有 `end_at > start_at`；永久限制 `is_permanent=1` 且 `end_at IS NULL`。
  - `PERMANENT_BAN` 必须是永久；`TEMPORARY_SUSPENSION` 必须不是永久。
  - 到期自动恢复由定时任务完成：扫描 `status='ACTIVE' AND end_at <= NOW(3)`，更新 `EXPIRED`，写操作日志，刷新权限缓存。永久限制不会进入这个到期流程。

#### 永久处罚初次审批

- `punishment_approvals`：
  - 每个处罚一行，`punishment_id` 唯一；只用于初次处罚/永久限制复核，**不用于暂停审批**。
  - `proposed_by` 提议人，`reviewed_by` 独立复核人；CHECK 保证两人不同。
  - `review_decision` 为 `PENDING` 时复核字段必须为空；为 `APPROVED/REJECTED` 时复核人、时间、依据必须齐全。
- **数据库不能保证**：
  - 永久处罚一定存在一条 `APPROVED` 的复核记录。
  - 复核人一定没有参与调查/提议。
  - `status='ACTIVE'` 之前一定完成了复核。
  这些必须由后端事务和服务层强制：
  1. 创建处罚时同时创建 `punishment_approvals`，状态 `PENDING`。
  2. 永久限制必须等第二名管理员独立复核为 `APPROVED`。
  3. 复核通过后，才允许把处罚改成 `ACTIVE` 并生效。
  4. 任何状态变化都追加 `punishment_action_logs`。

#### 处罚暂停独立审批

- `punishment_suspension_requests` 是独立表，不与 `punishment_approvals` 混用。
- 关键字段：
  - `punishment_id`：被暂停的处罚。
  - `punishment_decider_id`：原处罚决定人快照；应用必须等于 `punishments.created_by`。
  - `requested_by`、`requested_at`、`request_reason`：暂停申请人和申请理由。
  - `reviewed_by`、`reviewed_at`、`review_reason`：独立审批人和审批理由。
  - `approved_start_at`、`approved_end_at`：批准的暂停起止时间。
  - `actual_started_at`、`actual_ended_at`、`end_reason`：实际执行和结束时间。
  - `scope_codes`：JSON 数组，至少一个具体功能范围；数据库拒绝空数组和 `ALL`。
  - `status`：`PENDING`、`APPROVED`、`ACTIVE`、`REJECTED`、`COMPLETED`、`EXPIRED`、`CANCELLED`。
- 数据库保证：
  - 申请人、审批人、原处罚决定人都有记录。
  - `reviewed_by <> requested_by` 且 `reviewed_by <> punishment_decider_id`；原处罚决定人不能独自批准，甚至不能作为审批人。
  - 暂停必须有非空的功能范围数组，且不能是 `ALL`。
  - 批准的 `approved_end_at > approved_start_at`。
  - `APPROVED` 必须有审批人、审批时间、审批理由和起止时间；`ACTIVE` 还必须有实际开始时间；`COMPLETED/EXPIRED` 必须有实际结束时间和结束原因。
  - `REJECTED` 保留审批人、审批时间、审批理由，不设置批准起止时间。
  - `open_punishment_id` 生成列 + 唯一索引保证同一处罚同一时刻最多一条 `PENDING/APPROVED/ACTIVE` 暂停；历史结束记录释放槽位。
- **数据库不能保证**：
  - `punishment_decider_id` 一定等于 `punishments.created_by`（应用写入快照时要校验）。
  - 审批人是否真正独立于调查过程（应用校验）。
  - `scope_codes` 中的每个代码是否都在原处罚范围内、是否包含安全限制（应用校验）；数据库只保证非空且不含 `ALL`。
  - 暂停期间是否错误解除其他独立限制（应用按“只解除本次 scope”实现）。
  - 暂停到期是否自动结束、申诉结束后如何恢复/调整/撤销处罚（调度任务和服务层实现）。
- 所有申请、批准、拒绝、开始、结束、到期、取消操作都必须写 `punishment_action_logs`，并设置 `suspension_request_id`。历史暂停记录不更新旧值、不删除。
- `punishment_suspension_requests` 增加 `UNIQUE(id, punishment_id)`，作为组合外键的引用目标。
- `punishment_action_logs` 使用组合外键 `(suspension_request_id, punishment_id)` 引用 `punishment_suspension_requests(id, punishment_id)`，保证暂停日志只能关联**同一笔处罚**的暂停申请，防止跨处罚关联。
- `suspension_request_id` 允许为 `NULL`，用于普通处罚操作日志。MySQL 的 MATCH SIMPLE 语义下，组合外键任一列为 `NULL` 时不检查该外键，因此普通日志可正常插入；这一点已由实际测试验证，而不是静态推断。
- `punishment_action_logs` 支持初次处罚动作和 `SUSPENSION_REQUESTED`、`SUSPENSION_APPROVED`、`SUSPENSION_REJECTED`、`SUSPENSION_STARTED`、`SUSPENSION_ENDED`、`SUSPENSION_EXPIRED`、`SUSPENSION_CANCELLED`；带 `SUSPENSION_` 前缀的动作必须提供 `suspension_request_id`。
- 处罚暂停、恢复、延长、解除都不能覆盖旧记录，只能追加日志。

### 4.9 账户关联

- `account_association_cases` 保存原账户、疑似账户、线索、证据摘要、调查结论、处理人。
- `evidences.account_association_case_id` 保存账户关联证据；与普通纠纷证据互斥。
- `account_association_appeals` 与 `appeals` 分表，不能混用。
- `account_association_reexaminations` 关联原申诉和原案件，独立于交易纠纷重新审查；与普通纠纷一样支持多轮，并用 `(appeal_id, reexamination_round)` 和 `open_appeal_id` 唯一索引保存历史、限制同时处理中记录。
- 应用层必须遵守：相同 IP、相同设备、相同手机号等只是线索，不能单独作为“同一人”的结论；必须结合多类证据、调查过程和人工判断。
- 数据库不会自动合并账户，也不会自动处罚；所有结论由管理员确认并留痕。

### 4.10 通知、期限、任务、审计

- `notifications` 保存接收人、业务类型/ID、事件类型、标题、正文、发送状态、发送/阅读时间。
- `dedupe_key` 唯一，防止同一业务事件重复通知。
- `successful_notification_id` 是生成列：仅 `delivery_status='SENT'` 且 `sent_at` 非空时有值；唯一索引允许它被 `cancellation_requests` 和 `case_deadlines` 外键引用。
- `notification_delivery_attempts` 保存每次发送尝试、失败原因、外部消息 ID、下次重试时间。
- `case_deadlines`：
  - 保存 `case_type + case_id`、期限类型、起算时间、截止时间、起算通知、状态。
  - `CANCELLATION_CONFIRMATION` 必须有 `start_notification_id`，且截止时间精确为起算时间 + 48 小时。
  - `start_notification_id` 外键指向 `notifications.successful_notification_id`，所以 PENDING/FAILED 通知不能作为起算依据。
  - 应用层必须让 `started_at` 等于 `notifications.sent_at`；数据库无法跨表比较。
- `scheduled_tasks`：
  - `idempotency_key` 全局唯一。
  - 保存任务类型、业务对象、计划时间、执行状态、尝试次数、最大次数、错误、租约持有者、租约到期时间。
  - `RUNNING` 必须有租约；`SUCCEEDED/DEAD/CANCELLED` 必须有结束时间。
  - 应用层通过 `SELECT ... FOR UPDATE SKIP LOCKED`（MySQL 8.0+）领取任务，更新租约，按幂等键防重复。
- `audit_logs`：
  - 操作者类型（USER/ADMIN/SYSTEM）、操作者 ID、动作、业务类型/ID、摘要、请求 ID、IP、UA。
  - 只追加，不更新、不删除。
  - 摘要不得包含密码、密钥、完整证件号等敏感信息。

## 5. 数据库保证 vs 应用层保证

### 5.1 数据库已经保证

| 规则 | 实现 |
|---|---|
| 同一商品最多一条有效占用预约 | `reservations.active_product_id` 生成列 + 唯一索引 |
| 历史预约可保留多条 | 终态生成列为 `NULL`，唯一索引允许多个 NULL |
| 同一预约最多一条待处理取消申请 | `cancellation_requests.pending_reservation_id` + 唯一索引 |
| 取消期限为通知成功后 48 小时 | `case_deadlines` CHECK：有成功通知且 `deadline_at = started_at + 48h`；外键只接受成功通知 |
| 同一预约交易约定版本号唯一 | `UNIQUE (reservation_id, version_no)` |
| 同一预约只有一个已确认约定 | `trade_arrangements.confirmed_reservation_id` + 唯一索引 |
| 重要约定确认需要双方时间 | `CONFIRMED` + `is_key_change=1` 的 CHECK |
| 同一预约同一评价人只能评价一次 | `UNIQUE (reservation_id, reviewer_id)` |
| 纠纷双方分别认定 | `UNIQUE (dispute_case_id, subject_role, decision_round)` |
| 证据只能归属普通纠纷或账户关联 | `chk_evidences_owner_xor` |
| 一个最终决定原则上只申诉一次 | `UNIQUE (case_decision_id)` |
| 同一申诉的重新审查轮次唯一 | `UNIQUE (appeal_id, reexamination_round)`（普通和账户关联各一张表） |
| 同一申诉同一时刻最多一条处理中的重新审查 | `open_appeal_id` 生成列 + 唯一索引（两张表一致） |
| 永久处罚不能有到期时间 | `chk_punishments_duration` |
| 提议人与复核人不能相同 | `chk_punishment_approvals_distinct_admins` |
| 暂停申请人/审批人/原决定人分离 | `chk_punishment_suspension_distinct_reviewer` |
| 同一处罚同一时刻最多一条未结束暂停 | `open_punishment_id` 生成列 + 唯一索引 |
| 暂停范围明确且不是 ALL | JSON 非空 CHECK + `JSON_CONTAINS` 排除 ALL |
| 暂停状态与起止时间一致 | `chk_punishment_suspension_state` |
| 暂停日志与暂停申请属于同一处罚 | 组合外键 `(suspension_request_id, punishment_id)` 引用 `(id, punishment_id)` |
| 通知幂等 | `UNIQUE (dedupe_key)` |
| 任务幂等 | `UNIQUE (idempotency_key)` |
| 期限类型案件唯一 | `UNIQUE (case_type, case_id, deadline_type)` |
| 外键引用完整性 | 73 个 `RESTRICT` 外键 |
| 软删除/不误删历史 | 全部外键禁止级联删除 |

### 5.2 必须由应用层保证

| 规则 | 原因 | 建议实现 |
|---|---|---|
| 商品卖家 = 预约卖家 | 跨表字段一致性 | 创建预约事务中校验 `products.seller_id` |
| 买家不能预约自己的商品 | 需跨 `products.seller_id` | 事务中校验 |
| 只有审核通过且已上架商品可预约 | 跨状态组合 | 事务中校验两个状态 |
| 预约状态迁移合法 | CHECK 只校验值 | 状态机 + 行锁 |
| 卖家 24 小时响应 | 时间是动态业务规则 | `respond_by_at` + 定时任务 |
| 48 小时到期进入平台审查 | 需通知成功、任务和状态迁移 | 定时任务 + 行锁 |
| 48 小时不自动同意取消 | 业务规则 | 任务只改 `PLATFORM_REVIEW`，不改 `CANCELLED` |
| 取消需另一方同意 | 需识别操作者 | 服务层校验 `responded_by` 是另一方 |
| 交易约定由买家/卖家确认 | 表只存确认时间 | 服务层校验操作者身份 |
| 评价人/被评价人是预约双方 | 跨表参与关系 | 服务层校验 |
| 评价只能针对已完成预约 | 跨状态 | 服务层校验 |
| 纠纷双方都得到调查 | 数据库无“必须两行”约束 | 服务层在同一流程创建两条决定 |
| 申诉人/证据提交人有权限 | 多态/归属 | 服务层鉴权 |
| 申诉针对最终决定且在期限 | 跨表/时间 | 服务层校验 |
| 重新审查人员独立于原决定人/原调查人 | 跨表人员关系 | 服务层校验；数据库只保证不同于申请人 |
| 相同证据/理由不得反复提交 | 内容判断 | 服务层规范化指纹 + 人工审核 |
| 永久处罚必须完成双人复核 | 跨表存在性/状态 | 事务 + 审批状态机 |
| 复核人未参与调查 | 人员关系 | 服务层校验 |
| 暂停原决定人快照正确 | 跨表一致性 | 服务层写入 `punishment_decider_id = punishments.created_by` |
| 暂停范围是原处罚范围子集且不解除安全限制 | 业务规则 | 服务层按 scope 白名单校验 |
| 暂停到期自动结束 | 调度规则 | 定时任务更新 `EXPIRED`/`actual_ended_at`/`end_reason` |
| 申诉结果恢复/调整/撤销处罚 | 跨流程 | 服务层根据最终结果更新处罚并写日志 |
| 处罚生效/暂停/恢复/延长/解除留痕 | 业务操作 | 每次写 `punishment_action_logs`，暂停动作关联 `suspension_request_id` |
| 账户关联不能只凭 IP/设备 | 证据判断 | 人工调查流程 + 多证据 |
| `business_type + business_id` 目标存在/归属 | 多态无外键 | 服务层校验 + 定期完整性任务 |
| `evidence_links.target_type/target_id` 目标存在/归属 | 多态无外键 | 服务层校验 |
| 分类树无环 | 递归校验 | 服务层/管理端校验 |
| 密码哈希、登录风控 | 非数据库职责 | 应用安全模块 |
| 审计摘要脱敏 | 内容判断 | 统一日志脱敏 |

## 6. 并发与事务边界

### 6.1 创建预约

- 锁定商品行，校验状态和卖家。
- 查询有效预约；唯一索引兜底。
- 插入预约、快照、快照图片、审计日志，同一事务提交。
- 捕获 `1062` 唯一冲突，返回业务冲突，不重试插入同一商品。

### 6.2 预约终止

- 锁定预约行，校验当前状态。
- 更新为终态，写 `closed_at`/`close_reason`。
- 生成列自动变 `NULL`，释放商品。
- 写审计日志；必要时写通知/任务。

### 6.3 取消申请

- 锁定预约行，确认没有其他 `PENDING` 取消申请。
- 插入取消申请，预约改为 `CANCEL_PENDING`。
- 通知成功后，先确认 `notifications.delivery_status='SENT'` 且 `sent_at` 非空，再把 `notice_notification_id` 指向该通知。
- 用同一通知创建 `case_deadlines`，`started_at = notifications.sent_at`；不要先起算再补通知，也不要使用失败通知。

### 6.4 交易约定确认

- 锁定预约/约定版本。
- 旧 `CONFIRMED` 先改 `SUPERSEDED`，新版本再改 `CONFIRMED`。
- 唯一索引会阻止两个已确认版本；失败则整体回滚。

### 6.5 永久处罚

- 锁定处罚行和审批行。
- 只有 `review_decision='APPROVED'` 且 `reviewed_by <> proposed_by` 才能激活。
- 写操作日志后再提交；通知和权限缓存刷新可异步，但必须可重试。

### 6.6 重新审查

- 锁定申诉行和该申诉当前的处理中记录。
- 校验上一轮已结束、没有 `PENDING/IN_PROGRESS` 记录，再计算下一轮 `reexamination_round`。
- 插入新轮次；`(appeal_id, round)` 和 `open_appeal_id` 唯一索引是并发兜底。
- 并发测试使用同一申诉、不同轮次 51/52，强制冲突只能来自 `open_appeal_id`，而不是轮次唯一索引；普通和账户关联各测一次。
- 完成时写审核人、审核理由、结果、时间；旧轮次永久保留，不覆盖。
- 相同证据/理由的去重由服务层先做，数据库不能替代内容判断。

### 6.7 处罚暂停

- 锁定处罚行和该处罚当前未结束的暂停申请。
- 插入暂停申请，记录申请人、原处罚决定人快照、理由和非空 scope。
- 审批时锁定申请行，校验 `reviewed_by` 不同于 `requested_by` 和 `punishment_decider_id`。
- 写暂停动作日志时，`punishment_id` 必须与暂停申请的 `punishment_id` 一致；组合外键会拒绝跨处罚关联。
- 批准后写起止时间；执行时写实际开始；结束/到期时写实际结束和原因。
- 同一处罚同一时刻只允许一条未结束申请；历史记录不覆盖、不删除。
- 暂停恢复只按 `scope_codes` 恢复对应功能，其他独立限制和安全限制仍由服务层保持。

### 6.8 定时任务

- 使用 `scheduled_tasks.idempotency_key` 防重复。
- 领取时用 `SELECT ... FOR UPDATE SKIP LOCKED` 或等价机制，设置租约。
- 执行前检查租约和任务状态；执行后写结果、重试次数、错误。
- 过期租约可被回收，但同一幂等键不能重复产生业务副作用。

## 7. 多态关联和完整性

以下字段是 `type + id` 多态关联，数据库无法建立普通外键：

| 表 | 字段 | 允许值 |
|---|---|---|
| `notifications` | `business_type` + `business_id` | USER、ROLE、CATEGORY、PRODUCT、RESERVATION、CANCELLATION_REQUEST、TRADE_ARRANGEMENT、REVIEW、DISPUTE_CASE、EVIDENCE、CASE_DECISION、APPEAL、PUNISHMENT、ACCOUNT_ASSOCIATION_CASE、ACCOUNT_ASSOCIATION_APPEAL、NOTIFICATION、SYSTEM |
| `scheduled_tasks` | `business_type` + `business_id` | 同上 |
| `audit_logs` | `business_type` + `business_id` | 同上 |
| `case_deadlines` | `case_type` + `case_id` | CANCELLATION_REQUEST、DISPUTE_CASE、APPEAL、ACCOUNT_ASSOCIATION_CASE、ACCOUNT_ASSOCIATION_APPEAL |
| `evidence_links` | `target_type` + `target_id` | DISPUTE_CASE、CASE_DECISION、APPEAL、ACCOUNT_ASSOCIATION_CASE、ACCOUNT_ASSOCIATION_APPEAL、REEXAMINATION、ACCOUNT_ASSOCIATION_REEXAMINATION、PUNISHMENT |

要求：

- CHECK 只保证类型值在允许集合内，不能保证目标存在。
- 应用服务在写入前校验目标存在、属于当前案件/用户、当前操作者有权限。
- 定期任务扫描孤儿关联（例如 `evidence_links` 指向不存在的决定），发现后告警而不是静默删除。
- 不要为了让多态关联“有外键”而拆出大量空表；当前设计用应用校验换取灵活性，代价已在此明确。

## 8. 重复字段与派生字段说明

以下字段看起来重复，但职责不同：

- `reservations.seller_id` 与 `reservation_snapshots.seller_id`：后者是预约创建时的历史快照；商品/用户后续变化不得改变历史。`reservations.seller_id` 是预约参与者，应用必须与商品卖家校验一致。
- `notifications.sent_at` 是取消期限的唯一时间来源；`cancellation_requests.notice_notification_id` 只是指向该通知，`case_deadlines.started_at` 是同一通知时间的调度投影，`deadline_at` 是 `started_at + 48h`。不再在取消申请中保存第二套 `notice_sent_at`/`deadline_at`。
- `notifications.successful_notification_id`：生成列，仅成功通知有值；它的唯一索引同时被取消申请和案件期限外键引用，避免把失败通知作为起算依据。
- `reservations.active_product_id`、`cancellation_requests.pending_reservation_id`、`trade_arrangements.confirmed_reservation_id`、`product_images.cover_product_id`、两张重新审查表的 `open_appeal_id`、`punishment_suspension_requests.open_punishment_id`：都是生成列，不是独立事实来源，用于数据库唯一性/并发保护。
- `product_audits.product_updated_at`：审核时的商品版本快照，用于判断审核后商品是否又被修改。
- `reservations.respond_by_at`：卖家响应期限的唯一来源；`case_deadlines` 不再重复保存 `SELLER_RESPONSE`，避免双写冲突。
- `punishment_suspension_requests.punishment_decider_id`：原处罚决定人的不可变快照；应用写入时必须等于 `punishments.created_by`，用于保证暂停审批人与原决定人分离。

## 9. 已知限制

1. **MySQL 8.4 已实测，但 Flyway 版本未官方支持 8.4**：MySQL 8.4.13 上 V1-V7 和 124 项测试实际通过；Flyway 10.22.0 的 `migrate`/`info`/`validate` 也实际通过，但 Flyway 自身提示 MySQL 8.4 支持未测试。生产前应升级到支持 8.4 的 Flyway（公开信息指向 11.13.3 及以上）并复跑。
2. **Flyway 历史已验证，但版本组合有警告**：`flyway_schema_history` 7 条记录全部 Success，checksum 一致；限制在于 Flyway 10.22.0 不是官方声明支持 8.4 的版本。
3. **状态迁移不在数据库层**：CHECK 只保证值合法，应用必须实现状态机。
4. **卖家 24 小时期限**：`reservations.respond_by_at` 由应用写入；数据库只保证 `respond_by_at >= created_at`，不保证恰好 24 小时。
5. **交易约定确认人**：表只保存双方确认时间，不保存确认人 ID；应用必须校验操作者身份。
6. **永久处罚审批**：数据库只保证提议人/复核人字段不同，不保证审批记录存在、已通过或已阻止生效；必须由服务层事务保证。
7. **暂停审批**：数据库保证审批人不同于申请人和 `punishment_decider_id` 快照，但“快照等于 punishments.created_by”、审批人独立于调查、scope 是否为原处罚子集、是否触及安全限制，仍由服务层保证。暂停到期自动结束、申诉后恢复/调整/撤销也由调度和服务层完成。
8. **申诉唯一性**：`appeals` 对 `case_decision_id` 建唯一索引，严格执行“一个最终决定一次正式申诉”。如果未来确实需要例外二次申诉，应新增申诉轮次字段/表，而不是删除唯一索引。
9. **重新审查多轮**：普通和账户关联重新审查都允许无限轮次，但没有绝对次数上限限制；相同证据/理由的去重由服务层完成。`result_decision_id` 仍唯一，一个审查结果决定只对应一条重新审查。
10. **处罚审批轮次**：`punishment_approvals` 当前一个处罚一条记录。如果未来需要多轮复核/换人复核，应新增 V8 迁移，不要覆盖原记录。
11. **全文检索**：`ft_products_search` 使用 MySQL ngram 解析器，默认 token 大小可能不适合所有中文短词；上线前应按数据调参，必要时引入专用搜索引擎。
12. **无支付/物流**：当前没有资金、运单、物流轨迹表，符合第一版范围。
13. **`user_roles` 没有 `updated_at`**：它使用 `granted_at` 记录授予时间；角色关联不做原地更新，撤销应删除关联并写审计，或新增有效期字段。
14. **证据文件生命周期**：数据库只保存元数据。对象存储文件的保留、法务冻结、删除必须由独立流程保证，不能仅凭数据库记录判断文件仍存在。

## 10. 验证记录

- 结构验证：31 张应用表、31 个主键、73 个 `RESTRICT` 外键、156 个 CHECK、8 个生成列、0 个 `AUTO_INCREMENT`。
- MySQL 8.4.13 + Flyway 10.22.0：V1-V7 迁移成功，`flyway_schema_history` 7 条全部 Success，`validate` 通过。
- 数据库/约束测试：MySQL 8.4.13 上 124 项全部通过，其中包含 2 项数据库层真实并发插入测试；MySQL 8.0.46 历史结果同为 124 项通过。
- 未执行：9 项后端业务规则测试、2 项后端事务并发测试。
- V7 重复执行后仍为 3 个角色、18 个分类。
- 详细结果见 [mysql84-flyway-validation.md](mysql84-flyway-validation.md) 和 [validation-results.md](validation-results.md)。
