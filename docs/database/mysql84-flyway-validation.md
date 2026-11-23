# MySQL 8.4 + Flyway 实际迁移验证

> 验证日期：2026-11-28
> 结论：**MySQL 8.4.13 上 V1-V7 迁移成功，Flyway `info`/`migrate`/`info`/`validate` 全部成功；124 项数据库测试 PASS / 0 FAIL。Flyway 10.22.0 对 MySQL 8.4 发出“支持未测试”警告，属于本次验证的限制，不等于官方支持。**

## 1. 安全边界与环境

| 项目 | 实际值 |
|---|---|
| 用户原有 MySQL | `MySQL80`，端口 3306；本次**未连接、未修改、未停止** |
| 8.4 实例 | MySQL Community Server **8.4.13**，独立进程、独立数据目录、端口 **3308** |
| 数据目录 | `NeighborTrade/.tools/mysql84/data`（临时验证目录，验证后删除） |
| MySQL 8.4 ZIP | `mysql-8.4.13-winx64.zip`，MD5 `7b94489d5524dea9b27097068bea25a8`（已校验） |
| 测试库 1 | `neighbortrade_flyway_test`：Flyway 迁移与历史表 |
| 测试库 2 | `neighbortrade_84_test`：124 项数据库测试（独立于 Flyway 库） |
| Flyway CLI | **10.22.0 OSS Edition**，发行包自带 JRE 17.0.11 |
| Flyway ZIP | `flyway-commandline-10.22.0-windows-x64.zip`，MD5 `46b1303aa238d55b37b834e350844a9b`（已校验） |
| MySQL JDBC | `mysql-connector-j-9.2.0.jar`，放入 Flyway `drivers/` |
| 操作系统 | Windows NT 10.0.26200.0 |
| 系统 Java | OpenJDK 17.0.20.1；Flyway CLI 使用自带 JRE |
| Maven | 未安装，未使用 |

两个测试库都在 **3308** 的 8.4.13 实例中；原有的 3306 `MySQL80` 始终保持运行且未被连接。

## 2. Flyway 版本与支持警告

实际使用 Flyway **10.22.0**。连接 MySQL 8.4.13 时，Flyway 输出：

```text
WARNING: Flyway upgrade recommended: MySQL 8.4 is newer than this version of Flyway
and support has not been tested. The latest supported version of MySQL is 8.1.
```

这意味着：

- 本次迁移是**实际执行成功**的，不是静态推断。
- 但 Flyway 10.22.0 **没有官方声明支持 MySQL 8.4**。
- 生产前应升级到官方支持 MySQL 8.4 的 Flyway 版本（公开支持信息指向 Flyway 11.13.3 及以上），并重新执行同样的迁移和校验。
- 未使用 Flyway 11/12/13，是因为本次可获取的发行包体积较大且下载受限；这一点作为遗留限制记录，不把 10.22.0 描述为官方支持 8.4。

参考：Redgate Flyway 支持矩阵/社区答复（外部资料，仅作版本依据）：
- https://documentation.red-gate.com/flyway/getting-started-with-flyway/system-requirements/supported-databases-and-versions
- https://productsupport.red-gate.com/hc/en-us/community/posts/38029489360029

## 3. 执行的命令与结果

命令均在 `NeighborTrade` 根目录执行，密码通过进程环境变量 `FLYWAY_PASSWORD` 注入，不写入命令、日志或仓库。

```powershell
flyway -locations=filesystem:database/migration -baselineOnMigrate=false info
flyway -locations=filesystem:database/migration -baselineOnMigrate=false migrate
flyway -locations=filesystem:database/migration -baselineOnMigrate=false info
flyway -locations=filesystem:database/migration -baselineOnMigrate=false validate
```

完整输出见 [mysql84-flyway-command-output.txt](mysql84-flyway-command-output.txt)。

### 3.1 `info`（迁移前）

```text
Schema history table ... does not exist yet
Schema version: << Empty Schema >>
V1 ... V7：Pending
```

### 3.2 `migrate`

```text
Successfully validated 7 migrations
Creating Schema History table ...flyway_schema_history
Migrating ... version "1 ..." 至 "7 ..."
Successfully applied 7 migrations ... now at version v7
```

### 3.3 `info`（迁移后）

```text
Schema version: 7
V1-V7：Success
```

### 3.4 `validate`

```text
Successfully validated 7 migrations
```

### 3.5 警告

迁移过程中有 MySQL 的 `Integer display width is deprecated` 警告（例如 `TINYINT(1)` 显示宽度），不是失败；所有迁移仍成功。该警告可作为后续清理项，不影响当前结构。

## 4. `flyway_schema_history`

实际内容摘要：

| rank | version | script | checksum | success |
|---:|---:|---|---:|---:|
| 1 | 1 | `V1__create_user_and_role_tables.sql` | 2075148896 | 1 |
| 2 | 2 | `V2__create_product_tables.sql` | 1350330012 | 1 |
| 3 | 3 | `V3__create_reservation_tables.sql` | 1101692903 | 1 |
| 4 | 4 | `V4__create_review_and_dispute_tables.sql` | -683755192 | 1 |
| 5 | 5 | `V5__create_punishment_and_association_tables.sql` | -1322609731 | 1 |
| 6 | 6 | `V6__create_notification_task_audit_tables.sql` | -525248378 | 1 |
| 7 | 7 | `V7__initialize_base_data.sql` | 913306415 | 1 |

- 7 条记录全部 `success=1`。
- 没有 Failed、Pending 或 Out of Order 记录。
- `validate` 成功，说明当前 V1-V7 文件与历史 checksum 一致。
- 迁移执行时间合计约 1 秒，单条 28-258ms。

## 5. MySQL 8.4 结构检查

Flyway 库 `neighbortrade_flyway_test`：

| 检查项 | 结果 |
|---|---|
| 应用表 | 31 |
| 总表（含 `flyway_schema_history`） | 32 |
| 应用表主键 | 31 |
| 外键 | 73，全部 `RESTRICT` |
| CHECK 约束 | 156 |
| 生成列 | 8 |
| `AUTO_INCREMENT` 列 | 0 |
| 基础角色 | 3 |
| 基础分类 | 18 |
| 表引擎/排序规则 | 全部 InnoDB / `utf8mb4_0900_ai_ci` |

MySQL 8.4.13 下实际确认：

- 5 个业务生成列 + 3 个并发/成功标记生成列，共 8 个；STORED generated column 可创建、可索引。
- `reservations.uk_reservations_active_product` 等唯一索引正常。
- `notifications.successful_notification_id` 作为生成列被外键引用正常。
- `punishment_action_logs` 的组合外键 `(suspension_request_id, punishment_id)` 正常，列顺序和引用列正确。
- `reexaminations` / `account_association_reexaminations` 的 `open_appeal_id` 唯一索引正常。
- 组合索引 `(suspension_request_id, punishment_id)` 正常。

## 6. 124 项数据库测试

在 `neighbortrade_84_test`（同一 8.4.13 实例）执行：

```powershell
python database/tests/run_database_tests.py `
  --mysql ".../mysql-8.4.13-winx64/bin/mysql.exe" `
  --host 127.0.0.1 --port 3308 --user root `
  --database neighbortrade_84_test --reset
```

结果：

```text
MySQL server version: 8.4.13
SUMMARY pass=124 fail=0
```

覆盖：

- 全部 V1-V7 结构、主键、外键、CHECK、生成列、基础数据。
- 商品预约有效占用唯一性、取消申请唯一性、交易约定版本唯一性、评价唯一性。
- 普通纠纷/账户关联重新审查多轮、轮次唯一、同一时刻一条处理中。
- 处罚暂停独立审批、范围约束、拒绝、ACTIVE/COMPLETED/EXPIRED。
- 处罚日志组合外键：正确关联成功、跨处罚关联失败、普通日志 `NULL` 成功。
- 取消通知成功时间与 48 小时期限、失败通知不可用、24/40 小时任务幂等。
- V7 幂等。
- 2 项数据库层真实并发测试。

完整 124 条记录见 [functional-test-log.txt](functional-test-log.txt)。MySQL 8.0.46 的历史记录保留在 [functional-test-log-mysql80.txt](functional-test-log-mysql80.txt)。

## 7. 两项并发测试结果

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

说明 MySQL 8.4.13 下，`open_appeal_id` 唯一索引在并发写入时只允许一条处理中记录；由于两条 SQL 轮次不同，失败不可能来自 `(appeal_id, reexamination_round)` 唯一索引。

## 8. 处罚日志组合外键结果

实际执行：

```text
PASS  correct punishment and suspension association accepted
PASS  wrong punishment with suspension request rejected
      (1452, contains fk_punishment_action_logs_suspension)
PASS  ordinary punishment log with NULL suspension accepted
```

结构元数据确认：

- `punishment_suspension_requests`：`UNIQUE(id, punishment_id)`，2 列，`Non_unique=0`。
- `punishment_action_logs`：`FOREIGN KEY (suspension_request_id, punishment_id)`，列顺序 1/2，引用 `punishment_suspension_requests(id, punishment_id)`，`RESTRICT/RESTRICT`。
- 普通日志 `suspension_request_id=NULL` 时组合外键按 MySQL `MATCH SIMPLE` 跳过，插入成功。

## 9. 与 MySQL 8.0.46 的关系

| 项目 | MySQL 8.0.46 | MySQL 8.4.13 |
|---|---|---|
| V1-V7 迁移 | 成功（mysql 客户端） | 成功（Flyway 10.22.0） |
| 30+1 张表 | 31 | 31 |
| 主键 | 31 | 31 |
| 外键 | 73 | 73 |
| CHECK | 156 | 156 |
| 生成列 | 8 | 8 |
| 124 项测试 | 124 PASS | 124 PASS |
| 并发测试 | 2 PASS | 2 PASS |

8.0.46 是前一轮验证环境；8.4.13 是本次新环境。两者结果一致，但本次新增了 Flyway 历史表和真实迁移验证。

## 10. 尚未执行的测试

1. 9 项后端业务规则（提醒实际发送、48 小时调度、证据去重、审核独立性、暂停范围安全校验、暂停到期、处罚恢复/撤销、状态机等）。
2. 2 项后端事务并发测试（预约创建行锁、暂停审批行锁）。
3. 备份恢复、PITR、对象存储恢复。
4. 生产数据量性能、慢查询、全文检索效果。
5. 使用**官方支持 MySQL 8.4 的 Flyway 版本**复跑迁移（本次 10.22.0 有支持警告）。
6. Flyway 的 `repair`、`baseline`、`clean` 等破坏性或异常场景流程。

## 11. 结论

- MySQL 8.4.13 能实际执行 V1-V7；生成列、STORED 生成列、唯一索引、组合外键均正常。
- Flyway 10.22.0 的 `info`、`migrate`、`info`、`validate` 全部成功，checksum 一致，无 Failed/Pending/Out-of-Order。
- 但 Flyway 10.22.0 明确警告 MySQL 8.4 支持未测试；生产前必须用官方支持 8.4 的 Flyway 版本复跑。
- 124 项数据库测试在 8.4.13 上全部通过；后端规则和事务并发仍未执行。
- 未连接、修改或删除原有 MySQL80/3306。