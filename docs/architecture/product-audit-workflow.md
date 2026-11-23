# 商品审核与上下架工作流

## 状态模型

`products.audit_status` 和 `products.listing_status` 是两个独立事实。
公开可见性仍然要求 `APPROVED + LISTED + 活跃卖家 + 活跃分类`。

| audit_status | listing_status | 业务含义 | 是否公开 |
|---|---|---|---|
| PENDING | DRAFT | 新建草稿，尚未提交审核 | 否 |
| PENDING | DRAFT | 已提交审核，等待审核员处理 | 否 |
| REJECTED | DRAFT | 审核驳回，可修改后重新提交 | 否 |
| APPROVED | DRAFT | 审核通过，尚未上架 | 否 |
| APPROVED | LISTED | 已上架 | 是（同时满足其他公开条件） |
| APPROVED | DELISTED | 卖家下架或管理员强制下架 | 否 |
| 任意 | SOLD | 已售出，终态 | 否 |

### 关键点：PENDING + DRAFT 不能单独表达“已提交”

`product_audits` 的 `decision` CHECK 只允许 `APPROVED` 和 `REJECTED`，
它没有“提交审核”结论，也没有提交时间/提交人字段。因此不能向
`product_audits` 插入一条伪造的 `PENDING` 决定。

在不修改 V1–V7 的前提下，本阶段使用现有 `audit_logs` 追加记录：

```text
action_type = PRODUCT_SUBMITTED_FOR_AUDIT
business_type = PRODUCT
business_id = products.id
```

`PENDING + DRAFT` 只有在审核生命周期的最新事件是
`PRODUCT_SUBMITTED_FOR_AUDIT` 时，才表示“已提交、等待审核”。

没有提交记录的 `PENDING + DRAFT` 仍只是草稿，不会进入审核员待审核列表。

### 生命周期事件排序

同一商品的审核生命周期事件统一从 `audit_logs` 读取：

- `PRODUCT_SUBMITTED_FOR_AUDIT`
- `PRODUCT_AUDIT_APPROVED`
- `PRODUCT_AUDIT_REJECTED`

排序规则：

```text
ORDER BY id DESC
```

`created_at` 是 `DATETIME(3)`，仅供展示和审计，不参与生命周期先后判断。
生命周期事件的唯一排序依据是 `audit_logs.id`。当前项目使用单节点
Snowflake 生成器：

- `nextId()` 是 `synchronized`；
- 同一毫秒内递增序列；
- 序列用尽时等待下一毫秒；
- 时钟回拨时拒绝生成 ID；
- 因此同一应用实例内生成的 ID 单调递增。

审核事件和提交事件都通过同一个 `AuditLogService`、同一个生成器写入，
所以同一商品的事件 ID 顺序与事务内写入顺序一致。当前部署是单实例；
多实例部署必须使用不同 worker id，或改用数据库序列/专用事件序列字段，
否则 `id` 不能作为跨实例排序依据。

### 应用重启后的高水位恢复

`SnowflakeIdGenerator` 在内存中保存 `lastTimestamp` 和 `sequence`，重启后
不能从零重新开始。启动时 `SnowflakeHighWaterMarkInitializer`：

1. 强制初始化 Flyway 迁移 bean，确保 V1–V7 已存在；
2. 对 V1–V7 中全部 28 个“由应用层生成”的 BIGINT 主键分别取最大值，
   再统一取最大；包括用户、商品、图片、审核日志，以及预约、评价、处罚、
   通知、定时任务等尚未实现模块的表；
3. 解析最大 ID 的毫秒时间戳、worker id 和序列；
4. 当前时间早于持久化时间时抛出异常，应用启动失败；
5. 当前时间等于持久化时间时，从已使用序列继续；
6. 当前时间晚于持久化时间时，从序列 0 开始。

`roles.id`、`categories.id` 是固定基础数据 ID；外键列、`product_images`
的生成列、对象存储 UUID key 和 JWT 的 UUID jti 不是独立 Snowflake 主键，
不纳入高水位。V3–V6 当前没有 Java 写入代码，但其应用生成主键已纳入
查询，避免这些模块启用后遗漏；未来新增表仍必须显式加入同一查询。

`SnowflakeIdGenerator.nextId()` 在初始化前会失败关闭，不会生成 ID；
初始化在 `@PostConstruct` 中完成，发生在 Web 服务开始接收请求之前。
该机制是单实例方案，不是多实例全局 ID 分配。

### 待审核提交时间与队列

- `latestSubmissionAt()` 先按提交事件 `id DESC` 取最新提交，再读取其
  `created_at`；不再使用 `MAX(created_at)`。
- 待审核列表的 `oldest`/`newest` 排序使用最新提交事件的 `id`，不是
  `created_at`。
- `submitted_at` 仍作为展示字段。
- 待审核过滤仍要求最新生命周期事件是 `PRODUCT_SUBMITTED_FOR_AUDIT`。

### 自我审核限制

`AUDITOR` 和 `ADMIN` 都不得审核自己在数据库中作为 `seller_id` 的商品。
检查在 `ProductAuditService.decide()` 中、持有商品行锁后执行，适用于
审核通过和审核驳回，管理员权限不能绕过。被拒绝的自审不会写入
`product_audits`，也不会产生审核决定审计事件。

错误码：

```text
PRODUCT_SELF_REVIEW_NOT_ALLOWED
```

## 状态转换

| 操作 | 前置状态 | 结果 |
|---|---|---|
| 创建商品 | 无 | `PENDING + DRAFT`，无提交记录 |
| 卖家提交审核 | 自有商品、DRAFT/DELISTED、非 APPROVED、无有效预约、至少一张有效 JPEG/PNG、字段完整 | 写入提交记录；状态保持或变为 `PENDING`；不自动上架 |
| 重复提交 | 存在未结束提交记录 | 409，不新增提交记录 |
| 审核通过 | PENDING、存在未结束提交记录、无有效预约、字段和图片仍有效 | `APPROVED`；listing 保持原状态；不自动上架 |
| 审核驳回 | PENDING、存在未结束提交记录、原因非空 | `REJECTED`；listing 保持原状态 |
| 卖家编辑 | DRAFT/DELISTED、无有效预约、无未结束提交 | 更新内容；APPROVED 变 PENDING；REJECTED 保持 REJECTED |
| 卖家上架 | 自有、APPROVED、DRAFT/DELISTED、无有效预约、非 SOLD、有效封面 | `LISTED`，设置 published_at |
| 卖家下架 | 自有、APPROVED、LISTED、无有效预约 | `DELISTED`，设置 delisted_at |
| 管理员强制下架 | ADMIN、LISTED、无有效预约、原因非空 | `DELISTED`，记录原状态和原因 |
| 已售出 | 任意 | 不允许上架、下架或强制下架 |

提交审核不改变 listing_status，审核通过也不改变 listing_status。卖家必须
在审核通过后显式调用上架接口。

## 锁和事务

所有审核、提交、上架、下架写操作都先锁定 `products` 行：

```text
products -> reservations -> cancellation_requests -> 其他从属记录
```

在商品锁内：

1. 校验所有权或审核员/管理员角色；
2. 检查商品状态；
3. 检查有效预约；
4. 校验图片和字段；
5. 更新 products；
6. 写 product_audits（审核决定）或提交记录（audit_logs）；
7. 写 audit_logs；
8. 同一事务提交。

审核失败、审计写入失败或提交失败都整体回滚。预约只读检查，不修改预约状态。

## 审核历史

`product_audits` 只追加，不更新或删除：

- `audit_round = MAX(audit_round) + 1`
- `auditor_id` 来自认证上下文
- `product_updated_at` 是审核时商品版本快照
- `decided_at` 使用数据库服务器 UTC 时间
- 旧记录永不覆盖

提交记录保存在 `audit_logs`，审核决定保存在 `product_audits`。这是当前不改变
数据库结构下的最小可行实现。