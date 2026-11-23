# 数据库测试脚本

`run_database_tests.py` 是 NeighborTrade 的数据库级测试脚本，覆盖 V1-V7 建表、关键唯一约束、生成列、CHECK、外键、重新审查多轮、处罚暂停审批、取消通知期限和数据库层并发插入。

## 安全边界

脚本**只允许**操作名称匹配 `[A-Za-z0-9_]+_test`、以 `_test` 结尾的独立测试库，并且必须显式传入 `--reset`。它会执行：

```sql
DROP DATABASE IF EXISTS <database>;
CREATE DATABASE <database>;
```

因此：

- 不要把 `--database` 指向 `neighbortrade`、`mysql`、`sys`、`performance_schema` 或 `information_schema`。
- 不要在包含真实数据的库上运行。
- 不要把真实密码写进脚本、命令历史或 README。
- 优先使用 `MYSQL_PASSWORD` 环境变量；命令行 `--password` 可能进入 shell 历史。
- 脚本会把密码只放进子进程的 `MYSQL_PWD`，不会打印。

## 环境要求

- Python 3.10+（本机使用 3.13）。
- MySQL 8.4 或用于兼容性检查的 MySQL 8.0.46。
- `mysql` 客户端在 PATH 中，或通过 `--mysql` 指定。

## 执行

从 `NeighborTrade` 根目录执行：

```powershell
$env:MYSQL_PASSWORD = "<从密码管理器读取，不要提交>"

python database/tests/run_database_tests.py `
  --host 127.0.0.1 `
  --port 3306 `
  --user neighbortrade_test `
  --database neighbortrade_test `
  --reset
```

如果 `mysql` 不在 PATH：

```powershell
python database/tests/run_database_tests.py `
  --mysql "C:\Program Files\MySQL\MySQL Server 8.4\bin\mysql.exe" `
  --host 127.0.0.1 --port 3306 `
  --user neighbortrade_test `
  --database neighbortrade_test `
  --reset
```

不指定 `--log` 时，结果写入 `docs/database/functional-test-log.txt`。

## 结果判定

- 退出码 `0`：全部数据库级断言通过。
- 退出码 `1`：存在失败断言，日志会记录失败标签和 MySQL 错误。
- 退出码 `2`：环境或迁移执行失败。

脚本输出区分：

- `PASS`：已实际执行通过。
- `PENDING`：后端业务规则或后端事务并发，**没有执行**。
- `DB-EXECUTED CONCURRENCY`：数据库层真实并发插入测试。

## 覆盖范围

已实际执行（当前结果：**MySQL 8.4.13：124 PASS / 0 FAIL**；MySQL 8.0.46 历史结果同为 124 PASS / 0 FAIL）：

- V1-V7 迁移。
- 31 张表、31 个主键、73 个 RESTRICT 外键、156 个 CHECK、8 个生成列。
- 商品有效预约唯一、取消申请唯一、交易约定版本/确认版本唯一。
- 普通纠纷和账户关联重新审查的多轮历史、轮次唯一、处理中唯一、审核人不同于申请人。
- 处罚暂停的独立审批、原处罚决定人不能审批、范围非空且不能为 `ALL`、拒绝、ACTIVE、COMPLETED/EXPIRED、动作日志。
- 处罚操作日志的组合外键：正确处罚+暂停申请成功、错误处罚+其他暂停申请失败、普通日志 `NULL` 暂停成功。
- 失败通知不能作为取消申请或案件期限的起算依据；48 小时期限精确；24/40 小时提醒任务幂等键。
- V7 幂等。
- 普通纠纷和账户关联各一项数据库层并发测试：同一申诉、不同轮次 51/52，只有一个成功，失败索引是 `open_appeal_id` 唯一索引，不是轮次唯一索引。

未执行（脚本会标记 `PENDING`）：

- 48 小时到期调度任务进入 `PLATFORM_REVIEW`。
- 24/40 小时提醒的真实发送时间和“只发一次”。
- `case_deadlines.started_at` 与 `notifications.sent_at` 的事务复制。
- 相同证据/理由去重。
- 审核人独立于原决定人/原调查人。
- 暂停范围子集、安全限制保护、暂停到期自动结束。
- 申诉结束后的处罚恢复/调整/撤销。
- 后端事务行锁并发（预约创建、暂停审批）。

## 与 Flyway 的关系

该脚本直接用 mysql 客户端按文件顺序执行迁移，**不验证 Flyway checksum 和历史表**。Flyway 迁移在独立数据库 `neighbortrade_flyway_test` 上验证，124 项测试在独立数据库 `neighbortrade_84_test` 上执行；两者位于同一个隔离 MySQL 8.4.13 实例（端口 3308）。详见 [MySQL 8.4 + Flyway 报告](../../docs/database/mysql84-flyway-validation.md)。

正式环境仍必须用支持 MySQL 8.4 的 Flyway 执行 V1-V7，并保留 `flyway_schema_history` 和命令输出。