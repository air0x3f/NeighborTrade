# NeighborTrade 数据库验证结果

> 更新时间：2026-11-28（Asia/Shanghai）
> 结论先行：**MySQL 8.4.13 上 Flyway 迁移 V1-V7 成功，`info`/`migrate`/`info`/`validate` 全部通过；124 项数据库测试 PASS / 0 FAIL；MySQL 8.0.46 此前也达到 124 PASS / 0 FAIL。**
>
> 重要限制：Flyway **10.22.0** 对 MySQL 8.4 发出“支持未测试”的警告；生产前应使用官方支持 8.4 的 Flyway 版本复跑。

## 1. 两个环境

| 项目 | MySQL 8.0.46（前一轮） | MySQL 8.4.13（本次） |
|---|---|---|
| 实例 | 隔离进程，端口 3307，独立数据目录 | 隔离进程，端口 3308，独立数据目录 |
| 原有 MySQL80/3306 | 未连接、未修改 | 未连接、未修改、未停止 |
| 迁移方式 | mysql 客户端顺序执行 V1-V7 | **Flyway 10.22.0** |
| 测试库 | `neighbortrade_design_fix_test` | `neighbortrade_84_test` |
| Flyway 库 | 无 | `neighbortrade_flyway_test` |
| 测试结果 | 124 PASS / 0 FAIL | 124 PASS / 0 FAIL |

本次 MySQL 8.4.13 实例信息：

- 服务端：MySQL Community Server 8.4.13。
- 端口：3308。
- 数据目录：`NeighborTrade/.tools/mysql84/data`（临时验证目录，验证后删除）。
- 测试库 1：`neighbortrade_flyway_test`（Flyway 迁移）。
- 测试库 2：`neighbortrade_84_test`（124 项测试，独立于 Flyway 库）。
- Flyway：10.22.0 OSS Edition，自带 JRE 17.0.11。
- MySQL Connector/J：9.2.0，放在 Flyway `drivers/`。
- 系统 Java：17.0.20.1；Maven 未安装。

## 2. Flyway 实际结果

完整命令输出见 [mysql84-flyway-command-output.txt](mysql84-flyway-command-output.txt)，专项报告见 [mysql84-flyway-validation.md](mysql84-flyway-validation.md)。

| 命令 | 结果 |
|---|---|
| `flyway info`（迁移前） | 7 个迁移全部 Pending |
| `flyway migrate` | 成功创建 `flyway_schema_history`，V1-V7 全部应用，schema version=7 |
| `flyway info`（迁移后） | V1-V7 全部 Success，无 Failed/Pending/Out of Order |
| `flyway validate` | `Successfully validated 7 migrations` |

`flyway_schema_history` 7 条记录全部 `success=1`，checksum 与当前 V1-V7 文件一致：

```text
V1 2075148896
V2 1350330012
V3 1101692903
V4 -683755192
V5 -1322609731
V6 -525248378
V7 913306415
```

Flyway 10.22.0 警告：

```text
WARNING: Flyway upgrade recommended: MySQL 8.4 is newer than this version of Flyway
and support has not been tested. The latest supported version of MySQL is 8.1.
```

该警告是本次验证的遗留限制：**实际迁移通过，但不是 Flyway 官方支持的版本组合**。生产前应升级到支持 8.4 的 Flyway（公开支持信息指向 11.13.3 及以上）并复跑。

## 3. 最终结构统计

MySQL 8.4.13 的 Flyway 库和测试库结构一致：

| 检查项 | 结果 |
|---|---|
| 应用表 | 31 |
| Flyway 库总表（含历史表） | 32 |
| 主键 | 31 |
| 外键 | 73，全部 `RESTRICT` |
| CHECK 约束 | 156 |
| 生成列 | 8 |
| `AUTO_INCREMENT` 列 | 0 |
| 基础角色 | 3 |
| 基础商品分类 | 18 |
| 表引擎/排序规则 | 全部 InnoDB / `utf8mb4_0900_ai_ci` |

MySQL 8.4.13 实际确认：

- STORED generated column 可创建、可建唯一索引、可被外键引用。
- `notifications.successful_notification_id` 生成列及引用它的两个外键正常。
- 两张重新审查表的 `open_appeal_id` 唯一索引正常。
- `punishment_suspension_requests` 的 `UNIQUE(id, punishment_id)` 正常。
- `punishment_action_logs` 的组合外键 `(suspension_request_id, punishment_id)` 正常，列顺序和引用列正确。
- 组合索引 `(suspension_request_id, punishment_id)` 正常。

## 4. 124 项数据库测试

测试脚本：[run_database_tests.py](../../database/tests/run_database_tests.py)  
完整日志：[functional-test-log.txt](functional-test-log.txt)  
MySQL 8.0.46 历史日志：[functional-test-log-mysql80.txt](functional-test-log-mysql80.txt)

```text
MySQL server version: 8.4.13
SUMMARY pass=124 fail=0
```

覆盖范围：

- V1-V7 迁移及 31 张表结构。
- 商品预约有效占用唯一性、历史预约保留。
- 取消申请唯一、取消期限 48 小时、失败通知不可用。
- 交易约定版本唯一、已确认版本唯一。
- 评价唯一性。
- 纠纷双方分别认定、证据 XOR、申诉唯一。
- 普通纠纷/账户关联重新审查多轮、轮次唯一、处理中唯一。
- 处罚暂停独立审批、范围非空且不含 `ALL`、拒绝、ACTIVE、COMPLETED、EXPIRED。
- 处罚日志组合外键：正确关联成功、跨处罚失败、普通日志 `NULL` 成功。
- 通知幂等、任务幂等、V7 幂等。
- 2 项数据库层真实并发测试。
- 商品封面唯一、基础角色/分类数据。

## 5. 两项并发测试结果（MySQL 8.4.13）

普通纠纷：

```text
rounds=51,52
return_codes=[0, 1]
failed_index=uk_reexaminations_open
round_index_present=False
active_count=1
```

账户关联：

```text
rounds=51,52
return_codes=[0, 1]
failed_index=uk_account_association_reexam_open
round_index_present=False
active_count=1
```

两条 SQL 使用同一申诉、**不同轮次 51/52**，因此失败不可能来自 `(appeal_id, reexamination_round)` 唯一索引；测试显式检查失败索引名和最终处理中记录数。

## 6. 组合外键测试结果（MySQL 8.4.13）

```text
PASS  correct punishment and suspension association accepted
PASS  wrong punishment with suspension request rejected
      (1452, contains fk_punishment_action_logs_suspension)
PASS  ordinary punishment log with NULL suspension accepted
```

结构元数据：

- `punishment_suspension_requests`：`UNIQUE(id, punishment_id)`，2 列，`Non_unique=0`。
- `punishment_action_logs`：`FOREIGN KEY (suspension_request_id, punishment_id)`，列顺序 1/2，引用 `punishment_suspension_requests(id, punishment_id)`，`RESTRICT/RESTRICT`。
- 普通日志 `suspension_request_id=NULL` 时组合外键按 MySQL `MATCH SIMPLE` 跳过，插入成功。

## 7. 8.0.46 与 8.4.13 对比

| 项目 | 8.0.46 | 8.4.13 |
|---|---|---|
| V1-V7 | 成功（mysql 客户端） | 成功（Flyway 10.22.0） |
| 应用表 | 31 | 31 |
| 主键 | 31 | 31 |
| 外键 | 73 | 73 |
| CHECK | 156 | 156 |
| 生成列 | 8 | 8 |
| 124 项测试 | 124 PASS | 124 PASS |
| 并发测试 | 2 PASS | 2 PASS |

8.4.13 没有出现新的 SQL 兼容性错误；唯一新增的是 Flyway 对 8.4 的支持警告，以及 MySQL 的 `Integer display width is deprecated` 非失败警告。

## 8. 尚未执行的验证

1. 9 项后端业务规则：
   - 48 小时到期进入 `PLATFORM_REVIEW`，不自动取消。
   - 24/40 小时提醒在正确时间各发送一次。
   - `case_deadlines.started_at` 与 `notifications.sent_at` 的事务一致性。
   - 相同证据/理由不得反复提交。
   - 审核人独立于原决定人/原调查人。
   - 暂停范围是原处罚范围子集且不解除安全限制。
   - 暂停到期自动结束、申诉后恢复/调整/撤销处罚。
   - `punishment_decider_id = punishments.created_by`。
   - 预约/取消/暂停状态迁移合法性。
2. 2 项后端事务并发测试：预约创建行锁、暂停审批行锁。
3. 备份恢复、PITR、对象存储文件恢复。
4. 生产数据量性能、慢查询、全文检索效果。
5. 使用官方支持 MySQL 8.4 的 Flyway 版本复跑迁移。
6. Flyway `repair`/`baseline`/`clean` 等异常或破坏性流程。

## 9. 结论

- MySQL 8.4.13 实际执行 V1-V7 成功，生成列、唯一索引和组合外键兼容。
- Flyway 10.22.0 的 `migrate`、`info`、`validate` 全部成功，历史表 7 条记录全部成功，checksum 一致。
- 124 项数据库测试在 MySQL 8.4.13 上全部通过；两项并发测试通过；组合外键三项测试通过。
- Flyway 10.22.0 对 MySQL 8.4 只有“支持未测试”警告，生产前必须升级到官方支持 8.4 的 Flyway 并复跑。
- 后端业务规则、后端事务并发、备份恢复和生产性能仍未执行。
- 原有 MySQL80/3306 未被连接、修改或删除。