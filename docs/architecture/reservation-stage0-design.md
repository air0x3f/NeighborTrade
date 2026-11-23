# NeighborTrade 预约交易模块阶段0设计与现状审查

> 本文件是设计文档，不包含业务实现。  
> 审查基准：当前工作区源码、V1–V7 迁移文件。  
> 本阶段未修改任何 Java 业务代码、V1–V7 SQL，也未新增 V8。

## 1. 当前项目代码与数据库现状

### 1.1 已实现的模块

| 模块 | 当前状态 |
|---|---|
| 认证/JWT | 已完成注册、登录、角色鉴权、账户限制读取 |
| 商品公开查询 | 已完成列表、详情、图片访问 |
| 商品创建/编辑 | 已完成所有权、版本冲突、审核锁定 |
| 商品图片 | 已完成上传、排序、封面、删除、访问控制 |
| 商品审核 | 已完成提交、审核通过/驳回、上下架、管理员强制下架 |
| 审核生命周期 | 已完成基于 `audit_logs` 生命周期事件和 Snowflake ID 的判断 |
| Snowflake | 已完成全局持久化高水位恢复 |
| 预约 | **只有状态枚举和只读占用查询，没有预约写入业务** |
| 通知/定时任务 | **只有数据库表和空 package，没有实现** |
| 纠纷/证据 | **只有数据库表和空 package，没有实现** |

### 1.2 预约模块现有代码

| 文件 | 内容 |
|---|---|
| `backend/src/main/java/com/neighbortrade/module/reservation/domain/ReservationStatus.java` | 预约状态枚举，与 V3 的 `reservations.status` 对应 |
| `backend/src/main/java/com/neighbortrade/module/reservation/package-info.java` | 空模块说明，明确“暂无业务实现” |
| `backend/src/main/java/com/neighbortrade/module/product/repository/ReservationOccupancyRepository.java` | 只读查询有效占用预约 |
| `backend/src/main/java/com/neighbortrade/module/product/domain/ProductStatePolicy.java` | 根据预约状态派生商品 FREE/RESERVED |
| `backend/src/main/java/com/neighbortrade/module/product/domain/ProductVisibilityPolicy.java` | 公开可见性排除已完成预约 |
| `backend/src/main/java/com/neighbortrade/module/product/service/*` | 商品写操作在持有商品行锁时检查有效预约 |

`ReservationStatus` 当前值：

```text
PENDING
ACCEPTED
CANCEL_PENDING
PLATFORM_REVIEW
REJECTED
EXPIRED
CANCELLED
COMPLETED
FORCE_TERMINATED
```

其中 `PENDING / ACCEPTED / CANCEL_PENDING / PLATFORM_REVIEW` 是占用状态；其余为终态。

### 1.3 当前没有的代码

- 预约创建、接受、拒绝、撤回、超时、完成；
- 预约快照写入；
- 交易约定版本；
- 取消申请；
- 通知发送、通知重试、通知去重；
- 定时任务执行器；
- 管理员平台审查；
- 证据上传和审查决定；
- 预约相关 API、DTO、权限、错误码。

### 1.4 数据库现状

V3、V6 已经预留预约相关表，但表存在不等于功能已实现。当前 Java 代码不会写入：

- `reservations`
- `reservation_snapshots`
- `reservation_snapshot_images`
- `trade_arrangements`
- `cancellation_requests`
- `notifications`
- `notification_delivery_attempts`
- `case_deadlines`
- `scheduled_tasks`

测试夹具会插入 `reservations` 来验证商品模块的占用行为，但这不是预约业务实现。

---

## 2. 预约相关数据库表结构审查

### 2.1 `reservations`

关键字段：

| 字段 | 含义/约束 |
|---|---|
| `id` | 应用生成 Snowflake 主键 |
| `product_id` | FK `products.id` |
| `buyer_id` | FK `users.id` |
| `seller_id` | 创建时商品卖家快照，FK `users.id` |
| `status` | 9 种状态，CHECK 限制 |
| `request_message` | 买家留言，可空 |
| `response_message` | 卖家响应留言，可空 |
| `respond_by_at` | 卖家响应截止时间；`respond_by_at >= created_at` |
| `responded_at` | 卖家首次响应时间 |
| `accepted_at` | 接受时间 |
| `closed_at` | 终态时间 |
| `close_reason` | 终态说明 |
| `active_product_id` | STORED 生成列：仅占用状态等于 `product_id`，终态为 NULL |

关键约束：

```text
UNIQUE uk_reservations_active_product (active_product_id)
CHECK chk_reservations_buyer_not_seller (buyer_id <> seller_id)
CHECK chk_reservations_status (9 种状态)
CHECK chk_reservations_closed_consistency
CHECK chk_reservations_respond_deadline
```

`active_product_id` 上的唯一索引是“同一商品最多一条有效占用预约”的数据库最后防线；多个 NULL 允许保留历史预约。

相关索引：

```text
(product_id, status)
(buyer_id, created_at)
(seller_id, created_at)
(status, respond_by_at)
(status, closed_at)
```

### 2.2 `reservation_snapshots`

一条预约只允许一份创建时快照：

```text
UNIQUE uk_reservation_snapshots_reservation (reservation_id)
```

保存：

```text
商品 ID、卖家 ID、分类名称、标题、描述、价格、成色、
瑕疵、使用说明、维修记录、省市区、地区文本、captured_at
```

快照与商品后续编辑隔离；`seller_id` 是预约时卖家快照。

### 2.3 `reservation_snapshot_images`

保存快照图片的存储元数据：

```text
snapshot_id
storage_provider
bucket_name
object_key
mime_type
file_size_bytes
width_px / height_px
sort_order
```

唯一约束：

```text
(snapshot_id, sort_order)
(snapshot_id, object_key)
```

该表没有 `product_image_id` 外键，意味着快照不能依赖商品图片行继续存在；图片文件必须在快照创建时复制或独立保留。

### 2.4 `trade_arrangements`

版本管理核心：

| 字段 | 含义 |
|---|---|
| `reservation_id` | 预约 |
| `version_no` | 版本号，`>=1`，同一预约内唯一 |
| `status` | `DRAFT / PENDING_CONFIRMATION / CONFIRMED / SUPERSEDED / REJECTED` |
| `trade_method` | `IN_PERSON / MAIL / OTHER` |
| `handover_at` | 交接时间 |
| `handover_location` | 线下地点 |
| `shipping_address` | 邮寄地址，敏感信息 |
| `contact_note` | 联系方式说明 |
| `important_terms` | 重要事项 |
| `notes` | 普通备注 |
| `is_key_change` | 是否重要变更，需要双方重新确认 |
| `created_by` | 版本创建人 |
| `buyer_confirmed_at` | 买家确认重要事项 |
| `seller_confirmed_at` | 卖家确认重要事项 |
| `confirmed_at` | 版本生效时间 |
| `superseded_at` | 旧版本被替代时间 |
| `rejection_reason` | 被拒绝原因 |
| `confirmed_reservation_id` | STORED 生成列，仅 `CONFIRMED` 等于预约 ID |

关键约束：

```text
UNIQUE (reservation_id, version_no)
UNIQUE uk_trade_arrangements_confirmed (confirmed_reservation_id)
CHECK status IN (...)
CHECK trade_method IN (...)
CHECK CONFIRMED 时 confirmed_at 非空，且关键变更需要双方确认时间
CHECK SUPERSEDED 时 superseded_at 非空
CHECK REJECTED 时 rejection_reason 非空
CHECK 非 DRAFT/REJECTED/SUPERSEDED 时，IN_PERSON 必须有地点，MAIL 必须有地址
```

`confirmed_reservation_id` 唯一索引保证同一预约最多一个 `CONFIRMED` 版本。

### 2.5 `cancellation_requests`

字段：

| 字段 | 含义 |
|---|---|
| `reservation_id` | 预约 |
| `requested_by` | 发起人 |
| `reservation_status_before` | 发起前状态，只允许 `PENDING/ACCEPTED` |
| `status` | `PENDING / APPROVED / REJECTED / WITHDRAWN` |
| `request_reason` | 必填 |
| `notice_notification_id` | 另一方成功收到取消通知的通知 ID，FK 到 `notifications.successful_notification_id` |
| `reminded_24h_at` | 24 小时提醒成功时间 |
| `reminded_40h_at` | 40 小时提醒成功时间 |
| `escalated_at` | 进入平台审查时间 |
| `responded_by` / `responded_at` | 另一方处理人/时间 |
| `withdrawn_at` | 发起人撤回时间 |
| `resolution_note` | 处理说明 |
| `pending_reservation_id` | STORED 生成列，仅 `PENDING` 等于预约 ID |

关键约束：

```text
UNIQUE uk_cancellation_requests_pending (pending_reservation_id)
UNIQUE uk_cancellation_requests_notice (notice_notification_id)
CHECK status 四种
CHECK reservation_status_before IN ('PENDING','ACCEPTED')
CHECK 响应一致性
CHECK responded_by <> requested_by
```

`pending_reservation_id` 保证同一预约同一时刻最多一条 PENDING 取消申请。

### 2.6 `notifications`

关键字段：

```text
recipient_id
business_type / business_id
notification_type
title / content
delivery_status: PENDING/SENT/FAILED
sent_at
read_at
dedupe_key UNIQUE
successful_notification_id STORED
```

`successful_notification_id` 仅在 `SENT` 且 `sent_at` 非空时等于 `id`，并被：

- `cancellation_requests.notice_notification_id`
- `case_deadlines.start_notification_id`

引用。因此 PENDING/FAILED 通知不能作为 48 小时期限起算依据。

`business_type` CHECK 包含 `RESERVATION`、`CANCELLATION_REQUEST`、`TRADE_ARRANGEMENT` 等。

### 2.7 `notification_delivery_attempts`

记录每次投递：

```text
notification_id
attempt_no（同一通知内唯一）
channel: IN_APP/EMAIL/SMS
status: SUCCESS/FAILED
attempted_at
error_code / error_message
provider_message_id
next_retry_at
```

### 2.8 `case_deadlines`

字段：

```text
case_type / case_id
deadline_type
status: PENDING/NOTIFIED/OVERDUE/COMPLETED/CANCELLED
started_at
deadline_at
start_notification_id
completed_at
```

关键约束：

- `(case_type, case_id, deadline_type)` 唯一；
- `CANCELLATION_CONFIRMATION` 必须 `start_notification_id` 非空，且 `deadline_at = started_at + 48 小时`；
- 不允许一个案件同一 `deadline_type` 存在两条记录。

这对“双方各自 48 小时证据期限”不足：两方不能在同一 `case_type/case_id/deadline_type` 下各存一条。证据期限需要 `scheduled_tasks` 或后续扩展表。

### 2.9 `scheduled_tasks`

字段：

```text
task_type
business_type / business_id
status: PENDING/RUNNING/SUCCEEDED/FAILED/DEAD/CANCELLED
scheduled_at / started_at / finished_at
attempt_count / max_attempts
last_error
lease_owner / lease_expires_at
idempotency_key UNIQUE
payload JSON
```

可用于预约 24 小时超时、取消 24/40/48 小时任务、证据期限、通知重试。

### 2.10 `audit_logs`

当前已有商品审计，预约阶段需要扩展 action：

```text
RESERVATION_CREATED
RESERVATION_ACCEPTED
RESERVATION_REJECTED
RESERVATION_EXPIRED
RESERVATION_CANCEL_REQUESTED
RESERVATION_CANCEL_APPROVED
RESERVATION_CANCEL_REJECTED
RESERVATION_CANCEL_WITHDRAWN
RESERVATION_PLATFORM_REVIEW_OPENED
RESERVATION_PLATFORM_REVIEW_MAINTAINED
RESERVATION_FORCE_TERMINATED
RESERVATION_COMPLETED
TRADE_ARRANGEMENT_VERSION_CREATED
TRADE_ARRANGEMENT_CONFIRMED
TRADE_ARRANGEMENT_REJECTED
```

`business_type` CHECK 已包含 `RESERVATION`、`CANCELLATION_REQUEST`、`TRADE_ARRANGEMENT`。

### 2.11 平台审查相关表

V4 提供：

- `dispute_cases`：`reservation_id`、`opened_by`、`assigned_auditor_id`、`status`、`opened_at/closed_at`；
- `evidences`：只能归属 `dispute_case_id` 或 `account_association_case_id`，二者 XOR；
- `case_decisions`：按 `subject_role + decision_round` 记录责任认定。

**关键缺口：**

- `dispute_cases` 没有 `cancellation_request_id`；
- `opened_by` 非空且语义是“发起纠纷的用户”，没有 SYSTEM 案件创建方式；
- `evidences` 不能直接归属 `cancellation_requests`；
- `case_decisions` 没有“维持预约/强制终止”的结构化处置字段，只有责任结果和自由文本；
- 无法在不改表的情况下严格表达“双方各自 48 小时证据期限”。

因此平台审查不能仅凭 V3/V4/V6 表就宣称完整实现；设计见第 5.6 节和疑点章节。

---

## 3. 已实现功能与未实现功能清单

### 3.1 已实现

| 能力 | 位置/依据 |
|---|---|
| 预约状态枚举 | `ReservationStatus` |
| 有效占用派生 | `ReservationOccupancyRepository` |
| 商品占用阻断编辑/提交/上下架/图片 | 商品服务在商品锁内查有效预约 |
| 商品公开可见性排除已完成预约 | `ProductVisibilityPolicy` |
| 商品预约期间返回 `PRODUCT_RESERVED` | `ErrorCode` 与商品服务 |
| 数据库层最多一条有效占用 | `reservations.active_product_id` 唯一索引 |
| 商品 SOLD 状态允许 | `products.listing_status` CHECK |
| 审计日志基础表 | V6 `audit_logs` |
| 通知/期限/任务表 | V6 预留，无实现 |
| 纠纷/证据/决定表 | V4 预留，无实现 |

### 3.2 未实现

| 能力 | 状态 |
|---|---|
| 创建预约、买家留言 | 未实现 |
| 创建快照和快照图片 | 未实现 |
| 卖家 24 小时接受/拒绝 | 未实现 |
| 24 小时超时 EXPIRED | 未实现 |
| 取消协商 | 未实现 |
| 48 小时期限/24/40 小时提醒 | 未实现 |
| PLATFORM_REVIEW | 只有状态值，无流程 |
| 管理员维持/强制终止 | 未实现 |
| 交易约定版本/双方确认 | 未实现 |
| 双方完成确认 | 未实现（且有表结构缺口） |
| 商品 SOLD 与预约完成同事务 | 未实现 |
| 通知发送/重试/去重 | 未实现 |
| 定时任务执行 | 未实现 |
| 预约 API/权限/错误码 | 未实现 |

---

## 4. 完整预约状态机

### 4.1 主状态表

| 状态 | 含义 | 是否占用商品 | 可触发者 | 允许动作 | 目标状态 |
|---|---|---|---|---|---|
| `PENDING` | 买家已提交，等待卖家 24 小时内响应 | 是 | 买家/卖家/系统 | 卖家接受、卖家拒绝、买家撤回、超时 | `ACCEPTED` / `REJECTED` / `CANCELLED` / `EXPIRED` |
| `ACCEPTED` | 卖家接受，交易进行中 | 是 | 买卖双方/系统 | 发起取消、双方完成确认、平台审查（仅取消升级） | `CANCEL_PENDING` / `COMPLETED` / `PLATFORM_REVIEW` |
| `CANCEL_PENDING` | 取消申请待另一方处理 | 是 | 另一方/发起人/系统 | 同意、拒绝、发起人撤回、48 小时升级 | `CANCELLED` / `ACCEPTED` / `PLATFORM_REVIEW` |
| `PLATFORM_REVIEW` | 取消超时，管理员调查 | 是 | 管理员 | 维持、强制终止 | `ACCEPTED` / `FORCE_TERMINATED` |
| `REJECTED` | 卖家拒绝预约 | 否 | 终态 | 无 | — |
| `EXPIRED` | 卖家 24 小时未响应 | 否 | 终态 | 无 | — |
| `CANCELLED` | 协商取消或买家撤回 | 否 | 终态 | 无 | — |
| `COMPLETED` | 双方确认交易完成 | 否 | 终态 | 无 | — |
| `FORCE_TERMINATED` | 管理员强制终止 | 否 | 终态 | 无 | — |

### 4.2 状态转换表

| # | 当前 | 动作 | 操作者 | 前置条件 | 事务/锁 | 商品占用 | 通知 | 审计 |
|---|---|---|---|---|---|---|---|---|
| T1 | 无 | 创建预约 | 买家 | 商品存在、`APPROVED+LISTED`、卖家/分类可用、非自己商品、无有效占用、买家 ACTIVE | 锁 product，插入 reservation + snapshot + snapshot images + notification；提交 | 立即占用 | 通知卖家 | `RESERVATION_CREATED` |
| T2 | PENDING | 卖家接受 | 卖家 | 卖家是商品所有者、未过 `respond_by_at`、状态仍 PENDING | 锁 product -> reservation；更新 ACCEPTED、accepted_at、responded_at | 保持 | 通知买家 | `RESERVATION_ACCEPTED` |
| T3 | PENDING | 卖家拒绝 | 卖家 | 所有者、未过响应期、状态 PENDING、原因可选/必填按约定 | 锁 product -> reservation；REJECTED、closed_at、close_reason | 释放 | 通知买家 | `RESERVATION_REJECTED` |
| T4 | PENDING | 买家撤回 | 买家 | 买家是预约买家、状态 PENDING | 锁 product -> reservation；CANCELLED、closed_at | 释放 | 通知卖家 | `RESERVATION_CANCELLED` |
| T5 | PENDING | 24 小时超时 | 系统 | 状态 PENDING 且 `respond_by_at <= now` | 锁 product -> reservation；EXPIRED、closed_at | 释放 | 通知双方 | `RESERVATION_EXPIRED` |
| T6 | ACCEPTED | 发起取消 | 买卖任一方 | 状态 ACCEPTED、无 PENDING 取消、原因非空 | 锁 product -> reservation -> cancellation；插入 PENDING；设置 CANCEL_PENDING | 保持 | 通知另一方（成功后起算 48h） | `RESERVATION_CANCEL_REQUESTED` |
| T7 | CANCEL_PENDING | 另一方同意 | 另一方 | 请求仍 PENDING、状态 CANCEL_PENDING、未过 48h 或仍可处理 | 锁 product -> reservation -> cancellation；APPROVED；CANCELLED | 释放 | 通知双方 | `RESERVATION_CANCEL_APPROVED` |
| T8 | CANCEL_PENDING | 另一方拒绝 | 另一方 | 同上 | 锁 product -> reservation -> cancellation；REJECTED；恢复 `reservation_status_before` | 保持 | 通知发起人 | `RESERVATION_CANCEL_REJECTED` |
| T9 | CANCEL_PENDING | 发起人撤回 | 发起人 | 请求 PENDING、状态 CANCEL_PENDING | 锁 product -> reservation -> cancellation；WITHDRAWN；恢复 before 状态 | 保持 | 通知另一方 | `RESERVATION_CANCEL_WITHDRAWN` |
| T10 | CANCEL_PENDING | 48 小时无人处理 | 系统 | 成功通知已满 48h、请求 PENDING、状态 CANCEL_PENDING | 锁 product -> reservation -> cancellation；reservation=PLATFORM_REVIEW、escalated_at | 保持 | 通知双方；创建审查期限 | `RESERVATION_PLATFORM_REVIEW_OPENED` |
| T11 | PLATFORM_REVIEW | 管理员维持 | 管理员 | 审查案件存在、状态可决定、双方说明/证据期限已处理或管理员有权提前结束 | 锁 product -> reservation -> cancellation -> case；恢复 before 状态；取消申请 REJECTED | 保持 | 通知双方 | `RESERVATION_PLATFORM_REVIEW_MAINTAINED` |
| T12 | PLATFORM_REVIEW | 管理员强制终止 | 管理员 | 已调查、原因非空、规则允许 | 锁 product -> reservation -> cancellation -> case；FORCE_TERMINATED、closed_at；取消申请 APPROVED（行政处置） | 释放 | 通知双方 | `RESERVATION_FORCE_TERMINATED` |
| T13 | ACCEPTED | 双方确认完成 | 买卖双方 | 当前版本已确认、无取消/审查、双方各确认一次 | 锁 product -> reservation；第一条确认事件；第二条确认时 COMPLETED + product.SOLD | 释放 | 通知双方 | `RESERVATION_COMPLETED` |
| T14 | ACCEPTED | 平台审查升级 | 系统/管理员 | 仅由取消超时触发，不单独开放 | 锁 product -> reservation -> cancellation | 保持 | 双方 | `RESERVATION_PLATFORM_REVIEW_OPENED` |

终态：

```text
REJECTED
EXPIRED
CANCELLED
COMPLETED
FORCE_TERMINATED
```

终态不允许再转换；`closed_at` 必须非空。

### 4.3 取消申请子状态机

`cancellation_requests.status` 只有四种：

```text
PENDING -> APPROVED
PENDING -> REJECTED
PENDING -> WITHDRAWN
```

`PLATFORM_REVIEW` 不是取消申请表的状态，而是 `reservations.status`。  
48 小时升级时：

- `reservations.status = PLATFORM_REVIEW`
- `cancellation_requests.status` 仍为 `PENDING`
- `cancellation_requests.escalated_at` 非空
- `pending_reservation_id` 仍唯一，阻止第二条取消申请

### 4.4 交易约定子状态机

```text
DRAFT -> PENDING_CONFIRMATION -> CONFIRMED
                            -> REJECTED
CONFIRMED -> SUPERSEDED（新版本确认时）
```

- 旧 `CONFIRMED` 在新版本确认前继续有效；
- 新版本 `PENDING_CONFIRMATION` 不替代旧版本；
- 新版本双方确认后：旧版本 -> `SUPERSEDED`，新版本 -> `CONFIRMED`；
- 任一时刻同一预约最多一个 `CONFIRMED`（`confirmed_reservation_id` 唯一）；
- 重要变更必须 `buyer_confirmed_at` 和 `seller_confirmed_at` 都非空；
- 普通备注版本可按 `is_key_change=0` 处理，但仍需记录创建人和生效时间。

---

## 5. 核心业务流程

### 5.1 创建预约

1. 买家 `POST` 创建预约。
2. 事务开始。
3. `SELECT ... FROM products WHERE id=? FOR UPDATE`。
4. 校验：
   - 商品存在；
   - `audit_status=APPROVED`；
   - `listing_status=LISTED`；
   - 卖家 ACTIVE；
   - 分类 active；
   - 买家 ACTIVE；
   - 买家不是卖家；
   - 无 `PENDING/ACCEPTED/CANCEL_PENDING/PLATFORM_REVIEW` 预约。
5. 插入 `reservations`：
   - `status=PENDING`
   - `respond_by_at=UTC_TIMESTAMP(3)+24h`
   - `seller_id=products.seller_id`
6. 复制商品快照到 `reservation_snapshots`。
7. 复制图片元数据到 `reservation_snapshot_images`；建议同时复制图片对象到独立快照 key。
8. 写 `RESERVATION_CREATED` 审计。
9. 创建给卖家的 `notifications` PENDING 行；提交事务。
10. 提交后发送通知；创建 24 小时超时任务。
11. 若数据库唯一索引冲突（另一个并发预约先提交），返回 `RESERVATION_ALREADY_ACTIVE`/409，不保留部分快照。

### 5.2 卖家接受/拒绝

事务：

```text
lock products
lock reservations
re-read status and deadline
```

- 接受：`ACCEPTED`、`accepted_at`、`responded_at`、`response_message`。
- 拒绝：`REJECTED`、`closed_at`、`close_reason`。
- 如果响应期已过：在锁内转为 `EXPIRED`，返回状态冲突（或由超时任务先处理）。
- 写审计、通知、提交。
- 释放商品只由状态生成列自动完成；不手动改 `active_product_id`。

### 5.3 24 小时超时

任务扫描：

```text
reservations.status = PENDING
AND respond_by_at <= UTC_TIMESTAMP(3)
```

对每条：

1. 锁 product；
2. 锁 reservation；
3. 再次确认 PENDING 且已到期；
4. 更新 `EXPIRED`、`closed_at`、`close_reason`；
5. 审计、通知双方；
6. 提交。

不得先查后改；必须在锁内重查。

### 5.4 取消协商

发起：

1. 双方任一方对 `ACCEPTED` 预约发起；
2. 锁 product -> reservation -> cancellation_requests；
3. 检查无 PENDING 取消；
4. 插入 `cancellation_requests`：
   - `status=PENDING`
   - `reservation_status_before=ACCEPTED`
   - `request_reason`
5. 更新 `reservations.status=CANCEL_PENDING`；
6. 通知另一方（PENDING），提交；
7. 通知实际发送成功后：
   - 更新 `notifications.delivery_status=SENT`、`sent_at`；
   - 设置 `cancellation_requests.notice_notification_id`；
   - 创建 `case_deadlines` 48 小时 `CANCELLATION_CONFIRMATION`；
   - 创建 24/40/48 小时任务。

另一方同意：取消申请 `APPROVED`；预约 `CANCELLED`；商品释放。  
另一方拒绝：取消申请 `REJECTED`；预约恢复 `ACCEPTED`；商品继续占用。  
发起人撤回：取消申请 `WITHDRAWN`；预约恢复 `ACCEPTED`。

### 5.5 48 小时未处理与平台审查

条件：

```text
cancellation_requests.status = PENDING
reservations.status = CANCEL_PENDING
notice_notification.sent_at + 48h <= now
```

处理：

1. 锁 product -> reservation -> cancellation_request；
2. 再查请求和期限；
3. `reservations.status=PLATFORM_REVIEW`；
4. `cancellation_requests.escalated_at=now`；
5. 取消申请仍是 PENDING；
6. 通知双方；
7. 写审计；
8. 提交。

不得自动把取消申请设为 APPROVED，也不得释放商品。

### 5.6 平台审查

目标流程：

1. 管理员列表：所有 `reservations.status=PLATFORM_REVIEW`。
2. 管理员查看预约、快照、取消申请、双方历史。
3. 分别通知双方，各自 48 小时提交说明/证据。
4. 管理员调查。
5. 管理员决定：
   - 维持：预约恢复到 `reservation_status_before`（通常 `ACCEPTED`），取消申请 `REJECTED`；
   - 强制终止：预约 `FORCE_TERMINATED`、`closed_at`、释放商品；取消申请 `APPROVED`（行政处置）；不能写责任认定。
6. 通知双方、写审计。

**V1–V7 表结构缺口：**

- 没有 `cancellation_request_id` 或平台审查案件表；
- `evidences` 只能挂 `dispute_cases`/`account_association_cases`；
- `case_decisions` 没有“维持/强制终止”字段；
- `case_deadlines` 的唯一约束不能支持双方各自一条证据期限。

**可行的 V1–V7 过渡方案（需明确标注为过渡）：**

- 在升级时创建一个 `dispute_cases` 作为“平台审查容器”：
  - `reservation_id`
  - `dispute_type='TRANSACTION'`
  - `status='WAITING_EVIDENCE'`
  - `title='预约取消超时平台审查'`
  - `description` 写 cancellation_request_id
  - `opened_by` 使用取消发起人（schema 无非 SYSTEM 创建人）
  - `assigned_auditor_id` 由管理员接案时设置
- `evidences` 挂到该 `dispute_case_id`。
- 双方说明/证据期限用 `scheduled_tasks` 按用户分别创建；`case_deadlines` 只保留一条总体 48 小时审查期限。
- 管理员处置写 `case_decisions`（责任可写 `NO_VIOLATION`/`INSUFFICIENT_EVIDENCE`）并在 `decision_text` 记录“维持/强制终止”。
- 该方案能覆盖业务动作，但语义和约束不理想；生产前建议 V8 增加预约审查案件与处置字段。

### 5.7 交易约定版本

- 创建新版本时锁 product -> reservation -> trade_arrangements；
- `version_no = MAX(version_no)+1`；
- 关键字段变更：`trade_method`、`handover_at`、`handover_location`、`shipping_address`、`important_terms`；
- 关键变更：新版本 `PENDING_CONFIRMATION`，旧 `CONFIRMED` 继续有效；
- 双方分别确认：各自写 `buyer_confirmed_at`/`seller_confirmed_at`；
- 两方都确认后：
  - 旧 `CONFIRMED` -> `SUPERSEDED`、`superseded_at`；
  - 新版本 -> `CONFIRMED`、`confirmed_at`；
  - 在同一事务内更新，避免 `confirmed_reservation_id` 唯一冲突。
- 被拒绝：`REJECTED`、`rejection_reason`；旧版本仍有效。
- 普通备注/非关键版本可按 `is_key_change=0` 处理，但必须在审计中记录。

### 5.8 完成与 SOLD

- 仅 `ACCEPTED`、无取消/审查、当前交易约定已确认时可确认完成；
- 买卖双方各确认一次；
- 第二次确认事务：
  1. 锁 product；
  2. 锁 reservation；
  3. 校验双方确认事件和当前版本；
  4. `reservations.status=COMPLETED`、`closed_at`；
  5. `products.listing_status=SOLD`；
  6. 审计 `RESERVATION_COMPLETED`；
  7. 提交。
- 同一事务必须同时提交，不能先 SOLD 后 COMPLETED。

**V1–V7 表结构缺口：**

`reservations` 没有双方完成确认字段，`trade_arrangements` 的确认字段只针对交易约定，不能复用为完成确认。

过渡方案：

- 把双方完成确认写入 `audit_logs`：
  - `business_type='RESERVATION'`
  - `business_id=reservation_id`
  - `action_type='RESERVATION_COMPLETION_CONFIRMED'`
  - `actor_type='USER'`
  - `actor_id=买家/卖家`
- 在持有 reservation 行锁时检查当前 actor 是否已确认，防止重复；
- 两条确认事件存在后，才在第二个事务阶段更新 COMPLETED + SOLD；
- 这不是理想的状态表，生产前应新增明确的完成确认表。

---

## 6. 事务边界与加锁顺序

### 6.1 全局顺序

```text
products
-> reservations
-> cancellation_requests
-> trade_arrangements / dispute_cases / evidences / 其他从属记录
```

多商品：

```text
products.id ASC
```

多预约：

```text
reservations.id ASC
```

### 6.2 每个操作的第一条锁语句

| 操作 | 第一条锁 |
|---|---|
| 创建预约 | `products` |
| 卖家接受/拒绝 | `products` |
| 买家撤回 PENDING | `products` |
| 发起取消 | `products` |
| 取消同意/拒绝/撤回 | `products` |
| 取消超时升级 | `products` |
| 管理员维持/强制终止 | `products` |
| 交易约定版本 | `products` |
| 完成确认 | `products` |
| 通知发送 | 不持有业务锁；使用独立事务 |

### 6.3 事务规则

- 所有预约写服务使用 `@Transactional`；
- 不跨事务持有数据库锁；
- 通知不能在业务事务中等待外部发送；
- 外部发送在提交后通过 outbox 任务执行；
- 死锁/锁等待超时：整个事务回滚，不吞异常；调用方可新事务重试；
- 重试必须重新读取状态，不沿用旧对象；
- 不能把 `active_product_id` 当普通字段更新，它是生成列。

---

## 7. 并发风险与解决方案

| 场景 | 风险 | 方案 |
|---|---|---|
| 两个买家同时预约 | 两条有效预约/重复快照 | 锁 product；unique `active_product_id` 兜底；冲突映射 409 |
| 预约与卖家下架 | 下架后仍被预约/预约后被下架 | 两者都先锁 product；预约要求 LISTED；下架检查 active 预约 |
| 预约与商品编辑 | 快照与编辑交错 | 商品锁串行化；有效预约时商品编辑拒绝 |
| 卖家接受与买家取消 | 状态互相覆盖 | 锁 product -> reservation；锁内重读；状态守卫 |
| 双方同时发起取消 | 两条 PENDING | `pending_reservation_id` 唯一；冲突返回已有申请/409 |
| 取消确认与超时任务 | 已确认却被升级/已升级仍确认 | 两者锁同一行；锁内重读 request/status/deadline |
| 管理员介入与用户操作 | 管理员决定被覆盖 | 管理员操作也锁 product -> reservation -> cancellation；用户操作检查 PLATFORM_REVIEW |
| 两个用户同时完成 | 重复 SOLD/重复完成 | product 锁；完成确认事件按 actor 去重；状态守卫 |
| 定时任务重复执行 | 重复 EXPIRED/重复提醒/重复升级 | `scheduled_tasks.idempotency_key` + lease + 锁内状态复核 |
| 通知成功但 DB 失败 | 提前起算 48h | 通知先 PENDING；SENT + link 只在成功事务中写；失败重试 |
| DB 提交但通知失败 | 用户未收到，48h 已起算 | 只在通知 SENT 后 link/deadline；失败重试；不提前起算 |
| 通知发送成功但 link 事务失败 | 期限丢失 | 通知 SENT 持久化；重试任务按 dedupe_key 找通知并补 link |
| 快照图片对象被删 | 历史快照损坏 | 创建快照时复制图片对象到独立快照 key；或保留对象生命周期 |
| 重复创建商品预约 | 重复请求 | 唯一 active 槽 + 可选幂等键；同一买家重复请求返回已有/冲突 |

---

## 8. API 接口设计

统一响应：

```text
ApiResponse<T>
PageResponse<T>
```

权限：

- 买家/卖家：`hasRole('USER')`
- 管理员审查：`hasRole('ADMIN')`
- 不开放匿名预约接口

### 8.1 买家/卖家接口

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/reservations` | 创建预约；body 含 productId、requestMessage |
| GET | `/api/reservations/{id}` | 参与双方查看详情 |
| GET | `/api/my/reservations` | 按 buyer/seller、status、分页 |
| POST | `/api/reservations/{id}/withdraw` | 买家撤回 PENDING |
| POST | `/api/seller/reservations/{id}/accept` | 卖家接受；可带 responseMessage |
| POST | `/api/seller/reservations/{id}/reject` | 卖家拒绝；可带 reason |
| POST | `/api/reservations/{id}/cancellation-requests` | 发起取消；reason 必填 |
| POST | `/api/cancellation-requests/{id}/approve` | 另一方同意 |
| POST | `/api/cancellation-requests/{id}/reject` | 另一方拒绝 |
| POST | `/api/cancellation-requests/{id}/withdraw` | 发起人撤回 |
| GET | `/api/reservations/{id}/trade-arrangements` | 版本历史 |
| POST | `/api/reservations/{id}/trade-arrangements` | 创建新版本 |
| POST | `/api/trade-arrangements/{id}/confirm` | 买卖一方确认 |
| POST | `/api/trade-arrangements/{id}/reject` | 拒绝版本 |
| POST | `/api/reservations/{id}/completion-confirmations` | 双方完成确认 |
| GET | `/api/my/notifications` | 通知列表 |
| POST | `/api/my/notifications/{id}/read` | 标记已读 |

### 8.2 管理员接口

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/admin/reservation-reviews` | 平台审查列表 |
| GET | `/api/admin/reservation-reviews/{id}` | 预约 + 取消申请 + 快照 + 证据 |
| POST | `/api/admin/reservation-reviews/{id}/assign` | 分配给管理员/审核员 |
| POST | `/api/admin/reservation-reviews/{id}/request-evidence` | 分别通知双方并启动 48h |
| POST | `/api/admin/reservation-reviews/{id}/maintain` | 维持预约 |
| POST | `/api/admin/reservation-reviews/{id}/force-terminate` | 强制终止；reason 必填 |
| GET | `/api/admin/reservation-reviews/{id}/evidences` | 证据列表 |

### 8.3 错误码建议

```text
RESERVATION_NOT_FOUND
RESERVATION_FORBIDDEN
RESERVATION_STATE_CONFLICT
RESERVATION_ALREADY_ACTIVE
RESERVATION_RESPONSE_EXPIRED
RESERVATION_NOT_LISTED
RESERVATION_SELF_NOT_ALLOWED
CANCELLATION_NOT_FOUND
CANCELLATION_ALREADY_PENDING
CANCELLATION_NOTICE_PENDING
CANCELLATION_DEADLINE_PASSED
CANCELLATION_NOT_RESPONDER
TRADE_ARRANGEMENT_STATE_CONFLICT
TRADE_ARRANGEMENT_VERSION_CONFLICT
TRADE_ARRANGEMENT_NOT_CONFIRMED
PLATFORM_REVIEW_STATE_CONFLICT
IDEMPOTENCY_CONFLICT
```

---

## 9. 定时任务与通知设计

### 9.1 通知 outbox

不要在业务事务中调用外部通道。

流程：

```text
业务事务:
  INSERT notifications (PENDING, dedupe_key, ...)
  INSERT scheduled_tasks (SEND_NOTIFICATION, ...)
COMMIT

通知任务:
  claim task/lease
  读取 PENDING notification
  写入 notification_delivery_attempts
  成功后:
    UPDATE notifications SET delivery_status='SENT', sent_at=UTC_TIMESTAMP(3)
    （可选）更新业务关联和 case_deadlines
  失败:
    FAILED + next_retry_at + 任务重试
```

关键原则：

- 只有 `SENT + sent_at` 才产生 `successful_notification_id`；
- 取消 48h 期限只在通知 SENT 后建立；
- 通知发送成功但 link 事务失败：重试按 `dedupe_key` 找到 SENT 通知补 link；
- 通知记录和业务记录不能假设同一外部事务。

### 9.2 任务清单

| task_type | 触发 | 幂等键示例 | 动作 |
|---|---|---|---|
| `RESERVATION_RESPONSE_TIMEOUT` | 创建预约 | `reservation-timeout:{reservationId}` | 24h 后 EXPIRED |
| `CANCELLATION_REMINDER_24H` | 通知 SENT + 24h | `cancel-reminder-24:{requestId}` | 提醒未处理方 |
| `CANCELLATION_REMINDER_40H` | 通知 SENT + 40h | `cancel-reminder-40:{requestId}` | 再次提醒 |
| `CANCELLATION_ESCALATE_48H` | 通知 SENT + 48h | `cancel-escalate:{requestId}` | 转 PLATFORM_REVIEW |
| `PLATFORM_EVIDENCE_DEADLINE` | 审查通知 SENT + 48h | `review-evidence:{caseId}:{userId}` | 关闭该方证据窗口 |
| `SEND_NOTIFICATION` | 业务事务 | `notification:{notificationId}` | 发送/重试 |
| `NOTIFICATION_RETRY` | 发送失败 | `notification-retry:{attemptId}` | 重试 |

`case_deadlines` 用于：

- `CANCELLATION_CONFIRMATION`，严格 `started_at + 48h`；
- 总体审查期限；
- 由成功通知起算。

双方各自证据期限使用 `scheduled_tasks`，因为 `case_deadlines` 唯一约束不能表达“同一案件同一类型两条”。

### 9.3 任务租约

使用 V6 已有字段：

```text
status=RUNNING
lease_owner
lease_expires_at
attempt_count/max_attempts
```

领取任务时使用 `SELECT ... FOR UPDATE SKIP LOCKED` 或条件更新租约；执行前检查 `idempotency_key` 和业务状态。

---

## 10. 分阶段实施计划

### 阶段 1：预约创建与卖家响应

| 项 | 内容 |
|---|---|
| 目标 | 创建预约、快照、PENDING；24h 接受/拒绝/超时 |
| 涉及文件 | `module/reservation/domain`、`service/ReservationService`、`repository/ReservationWriteRepository`、`repository/ReservationQueryRepository`、`controller/BuyerReservationController`、`controller/SellerReservationController`、DTO、ErrorCode |
| 数据库 | `reservations`、`reservation_snapshots`、`reservation_snapshot_images`、`audit_logs`、`notifications`、`scheduled_tasks` |
| API | POST 创建、GET 详情/我的、accept/reject/withdraw |
| 测试 | 并发预约、商品下架/编辑竞争、快照、24h 超时、重复请求、活动预约唯一 |
| 验收 | 同一商品最多一条有效预约；超时释放；商品模块现有测试全通过 |
| 依赖 | 通知 outbox 基础、Snowflake 已有 |
| 复杂度 | 高 |

### 阶段 2：取消协商与 48 小时升级

| 项 | 内容 |
|---|---|
| 目标 | CANCEL_PENDING、双方同意/拒绝/撤回、24/40 提醒、48h PLATFORM_REVIEW |
| 文件 | `CancellationService`、`CancellationRequestRepository`、`CancellationTimeoutJob`、通知任务 |
| 数据库 | `cancellation_requests`、`notifications`、`case_deadlines`、`scheduled_tasks`、`audit_logs` |
| API | 发起、同意、拒绝、撤回 |
| 测试 | 双方同时发起、确认与超时竞争、通知失败、提醒幂等、48h 不自动同意 |
| 验收 | 48h 后商品仍占用，预约 PLATFORM_REVIEW，取消申请仍 PENDING |
| 依赖 | 阶段 1、通知 outbox |
| 复杂度 | 高 |

### 阶段 3：交易约定版本

| 项 | 内容 |
|---|---|
| 目标 | 版本创建、重要变更双方确认、旧版本继续有效 |
| 文件 | `TradeArrangementService`、Repository、Controller、DTO |
| 数据库 | `trade_arrangements`、`audit_logs` |
| API | 创建/确认/拒绝/历史 |
| 测试 | 版本号并发、两个 CONFIRMED 冲突、旧确认保持、普通备注 |
| 验收 | 新版本未确认前旧版本有效；确认后唯一 CONFIRMED |
| 依赖 | 阶段 1 |
| 复杂度 | 中高 |

### 阶段 4：完成与 SOLD

| 项 | 内容 |
|---|---|
| 目标 | 双方完成确认；COMPLETED + products.SOLD 同事务 |
| 文件 | `CompletionService`、product repository `markSold`、Controller |
| 数据库 | `reservations`、`products`、`audit_logs`（过渡确认事件） |
| API | completion-confirmations |
| 测试 | 同一用户重复确认、双方同时确认、SOLD 回滚、取消/审查阻断 |
| 验收 | 任一步失败两者都回滚；SOLD 后不可再预约 |
| 依赖 | 阶段 1/3；需决定完成确认存储方案 |
| 复杂度 | 高 |

### 阶段 5：平台审查

| 项 | 内容 |
|---|---|
| 目标 | 管理员调查、双方证据、维持/强制终止 |
| 文件 | `PlatformReviewService`、Admin Controller、Evidence Service |
| 数据库 | `dispute_cases`、`evidences`、`case_decisions`、`case_deadlines`、`scheduled_tasks`、`audit_logs` |
| API | 列表/详情/分配/证据/维持/强制终止 |
| 测试 | 升级幂等、双方证据、管理员与用户竞争、强制终止不认定过错 |
| 验收 | 维持恢复原状态；强制终止释放商品；均不自动认定责任 |
| 依赖 | 阶段 2；**需解决 V4/V6 的案件/证据期限缺口** |
| 复杂度 | 很高 |

### 阶段 6：通知与任务运维完善

| 项 | 内容 |
|---|---|
| 目标 | 通知重试、任务租约、监控、死信 |
| 文件 | notification module、scheduler |
| 数据库 | `notifications`、`notification_delivery_attempts`、`scheduled_tasks` |
| 测试 | 重复执行、租约过期、发送失败、DB 失败补偿 |
| 验收 | 通知不丢、不重复；任务幂等 |
| 依赖 | 各阶段 |
| 复杂度 | 中高 |

---

## 11. 尚存的业务规则疑点

1. **PENDING 预约的买家撤回是否允许？**
   - 规则只明确“已接受预约取消必须协商”；
   - 建议：PENDING 允许买家直接撤回，卖家可直接拒绝；ACCEPTED 才走取消协商。
   - 需要确认。

2. **PENDING 阶段是否允许走 cancellation_requests？**
   - `reservation_status_before` 允许 PENDING，但规则 4 只讲已接受；
   - 建议 PENDING 不走协商取消，避免重复语义。

3. **商品预约前置状态是否必须是 LISTED？**
   - 建议：必须 `APPROVED + LISTED + 卖家 ACTIVE + 分类 active`；
   - 仍可讨论是否允许 DELISTED 商品被预约。

4. **完成确认没有专用表。**
   - V1–V7 无 `completion_confirmations`；
   - 过渡用 `audit_logs` 事件，生产前建议 V8 明确表。

5. **完成是否必须先有 CONFIRMED 交易约定？**
   - 建议必须；否则无法保证交易方式/地点/时间已确认。
   - 需要确认。

6. **平台审查证据无法直接挂到 cancellation_request。**
   - 只能借 `dispute_cases`；
   - `opened_by` 无语义合适的 SYSTEM 创建人；
   - 需要 V8 或明确接受过渡语义。

7. **双方各自 48h 证据期限不能由 `case_deadlines` 唯一约束表达。**
   - 需要 `scheduled_tasks` 每方一条；
   - 或后续新增期限表。

8. **管理员维持/强制终止没有结构化处置字段。**
   - `case_decisions` 只有责任结果；强制终止不得认定过错；
   - 需要用自由文本 + 审计，生产前建议结构化。

9. **`cancellation_requests` 没有 PLATFORM_REVIEW 状态。**
   - 设计为 reservation 状态 + cancellation PENDING + escalated_at；
   - 需确认这个表达。

10. **通知“成功收到”的判定。**
    - 当前只能以 `notifications.delivery_status=SENT + sent_at` 作为收到事实；
    - `read_at` 只是已读，不应作为 48h 起算依据。
    - 需确认 SENT 是否等同“成功收到”。

11. **24/40 提醒是否必须双方都收到？**
    - 规则说“24小时和40小时发送提醒”，未明确接收方；
    - 建议提醒未处理方，并抄送发起人；需要确认。

12. **卖家接受后交易约定由谁创建、何时必须完成？**
    - 规则只规定版本确认，没有规定首版创建人/时限；
    - 建议接受后由卖家或买家创建首版，双方确认；完成前必须有 CONFIRMED。

13. **商品快照图片是否复制字节？**
    - 设计建议复制到独立 key；否则商品图片删除后历史快照会损坏。
    - 需要确认存储成本和清理策略。

14. **SOLD 后评价/纠纷窗口？**
    - V4 有 reviews/disputes，但本阶段不实现；
    - 属于后续阶段。

---

## 12. 本次检查修改文件清单

**业务代码和 SQL：无修改。**

本阶段新增设计文档：

```text
docs/architecture/reservation-stage0-design.md
```

没有修改 V1–V7，没有新增 V8，没有修改现有商品/认证/审核规则。

---

## 13. 最终建议与下一阶段开发提示词

### 13.1 最终建议

1. **先做预约创建/响应/超时**，不要同时启动取消、平台审查、完成；并发和状态太多。
2. **先建设通知 outbox + scheduled_tasks 基础**，否则取消 48h 无法可靠起算。
3. **所有写操作严格按 product -> reservation -> cancellation -> dependent 加锁**，并在锁内重读状态。
4. **不要用 `active_product_id` 手动更新**，它是生成列。
5. **不要把未实现的通知/平台审查说成已完成**。
6. **完成确认和平台审查证据是 V1–V7 的结构缺口**，阶段 4/5 前必须做一次 schema 决策（接受过渡方案或新增 V8）。
7. **商品规则保持不变**：有效预约阻断商品编辑/审核/上下架；预约完成才 SOLD。
8. **测试必须包含真实 MySQL 并发/锁竞争**，不能只做单元 mock。

### 13.2 下一阶段开发提示词建议

```text
NeighborTrade 预约模块阶段1：预约创建与卖家响应。

只实现：
1. 买家创建预约，含商品快照和快照图片；
2. 卖家 24 小时内接受/拒绝；
3. 买家撤回 PENDING；
4. 24 小时超时 EXPIRED；
5. 通知 outbox 与 24 小时超时任务的必要基础；
6. 预约详情/我的预约查询；
7. 所有写操作按 products -> reservations 加锁；
8. 真实 MySQL 并发测试。

禁止：
- 不实现取消协商、平台审查、交易约定、完成/SOLD；
- 不修改 V1–V7，不新增 V8；
- 不修改商品既有规则；
- 不修改认证；
- 不删除已有测试；
- 不把未实现功能描述为完成。

必须交付：
- 修改文件清单；
- API 和数据库映射；
- 并发测试结果；
- 全量 mvn clean test；
- V1–V7 SHA-256；
- 数据库结构统计；
- MySQL80/3306 未触碰证明。
```