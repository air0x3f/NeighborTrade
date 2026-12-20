# NeighborTrade 数据库说明

## V13 版本说明

产品 V13 新增 Flyway V14。运行结构为 80 表、820 列，包含议价和需求市场的 8 张新表。见[字典](../docs/architecture/数据字典-全部80表.md)与[迁移说明](../docs/database/v13-negotiation-migration.md)。

## 历史记录

## V12 历史基线

Flyway V13 追加十张聊天表。两套脚本与 MIGRATION-SHA256-current.txt 同步。[字典](../docs/architecture/数据字典-全部72表.md) · [迁移说明](../docs/database/v12-messaging-migration.md)。

## 历史交付 V11-C

最新版本 V12 的七张新增表及旧数据语义见[迁移、授权与恢复](../docs/database/v11c-migration.md)。[当前 SHA-256](MIGRATION-SHA256-current.txt)覆盖两处同步副本。下文旧版本规模及操作为历史记录。

当前 V11-B 对应 V1–V11，55 张业务表共 591 列。DDL 镜像与后端 Flyway 资源一致，核验见 [哈希](MIGRATION-SHA256-current.txt)、[当前字典](../docs/architecture/数据字典-全部55表.md)、[迁移与授权](../docs/database/database-migration-notes.md)。只通过隔离项目迁移服务执行。不要连接本机 MySQL80/3306。

## V9 及更早历史记录

本目录保存数据库迁移的审阅副本；前后端工程位于项目根。当时V1–V9：43业务表534列、101外键约束、190个CHECK、9个生成列。V1–V8保持不变；本次获准V9仅新增交易意向六列，不扩任何原字段。执行与发布使用项目根Compose入口；两处迁移字节一致，哈希见docs/quality/migration-hashes.json。

以下V1–V7、31表说明保留为原始基线历史，不是当前运行结构或升级指令。当时完整字典为docs/architecture/数据字典-全部43表.md。不要手工重新运行历史SQL或连接原有MySQL80/3306；原生旧neighbortrade_dev未批准升级。

## 1. 技术基线

| 项目 | 约定 |
|---|---|
| 数据库 | MySQL 8.4 LTS |
| 存储引擎 | InnoDB |
| 字符集 | `utf8mb4` |
| 排序规则 | `utf8mb4_0900_ai_ci` |
| ID | `BIGINT UNSIGNED`，由应用层生成，不使用 `AUTO_INCREMENT` |
| 业务时间 | `DATETIME(3)`，统一按 UTC 存储和解释 |
| 商品价格 | `DECIMAL(10,2)` |
| 灵活结构 | `scheduled_tasks.payload`、`punishment_suspension_requests.scope_codes` |
| 外键删除策略 | 全部为 `RESTRICT`，不级联删除历史数据 |

### 保留 ID 段

- `roles.id`：`1-999`。基础角色固定为 1/2/3。
- `categories.id`：`1001-1999`。V7 初始化分类使用该区间。
- 应用层的业务 ID 生成器必须避开上述区间，建议使用从 `10^12` 开始的时间有序 ID（Snowflake 等），并在应用层做全局唯一性保证。
- 迁移脚本不会创建 `AUTO_INCREMENT` 主键；如果后续开发者新增表，也应遵守该约定。

### 时间与时区

- 所有 `created_at`、`updated_at`、`*_at` 使用 `DATETIME(3)`。
- 建议 MySQL 会话和 JDBC 连接统一使用 UTC：
  - JDBC URL 增加 `serverTimezone=UTC`。
  - 服务器设置 `default-time-zone='+00:00'`，或由连接初始化语句设置 `time_zone = '+00:00'`。
- 定时任务和取消期限比较必须使用服务器时间，不依赖用户浏览器时间。

## 2. 迁移文件

| 顺序 | 文件 | 内容 |
|---|---|---|
| V1 | `V1__create_user_and_role_tables.sql` | `users`、`roles`、`user_roles` |
| V2 | `V2__create_product_tables.sql` | `categories`、`products`、`product_images`、`product_audits` |
| V3 | `V3__create_reservation_tables.sql` | `reservations`、`reservation_snapshots`、`reservation_snapshot_images`、`trade_arrangements`、`cancellation_requests`；取消申请保存 `notice_notification_id`，不重复存通知时间 |
| V4 | `V4__create_review_and_dispute_tables.sql` | `reviews`、`dispute_cases`、`evidences`、`case_decisions`、`evidence_links`、`appeals`、`reexaminations`；重新审查支持多轮 |
| V5 | `V5__create_punishment_and_association_tables.sql` | `punishments`、`punishment_approvals`、`punishment_suspension_requests`、`punishment_action_logs`、`account_association_cases`、`account_association_appeals`、`account_association_reexaminations`；暂停日志使用 `(suspension_request_id, punishment_id)` 组合外键；补齐 `evidences` 的账户关联外键 |
| V6 | `V6__create_notification_task_audit_tables.sql` | `notifications`、`notification_delivery_attempts`、`case_deadlines`、`scheduled_tasks`、`audit_logs`；补齐 `cancellation_requests.notice_notification_id` 外键 |
| V7 | `V7__initialize_base_data.sql` | 3 个基础角色、18 个基础商品分类；可重复执行 |

当前有两处跨文件补外键：

- V5 末尾补 `evidences.account_association_case_id`，因为 `evidences` 在 V4 创建，账户关联案件在 V5 创建。
- V6 在 `notifications` 创建后补 `cancellation_requests.notice_notification_id`，因为取消申请在 V3 创建，通知在 V6 创建。

两处都只补约束，不改变业务分组。

## 3. 安装与启动 MySQL 8.4

### Windows

1. 从 MySQL 官方下载 MySQL Installer 8.4 LTS：
   `https://dev.mysql.com/downloads/mysql/8.4.html`
2. 安装 **MySQL Server 8.4**。建议：
   - 端口：`3306`。
   - 服务名：`MySQL84`（以安装器实际显示为准）。
   - 认证方式：`caching_sha2_password`。
   - 设置一个仅保存在密码管理器中的 root 密码。
3. 启动服务（需要管理员权限）：

   ```powershell
   Get-Service *mysql*
   Start-Service MySQL84
   ```

4. 只对当前终端临时加入 PATH，不修改系统环境变量：

   ```powershell
   $env:Path = "C:\Program Files\MySQL\MySQL Server 8.4\bin;$env:Path"
   mysql --version
   ```

   输出应为 `8.4.x`。如果仍是 8.0.x 或其他版本，说明当前终端命中了旧客户端，不要把它当作 8.4 验证。

### Linux

按 MySQL 官方 APT/YUM 仓库安装 8.4 LTS 后启动服务，并使用 `mysql --version` 确认版本。不同发行版的服务名可能是 `mysql` 或 `mysqld`，以实际安装结果为准。

## 4. 创建数据库和账号

使用管理员账号登录（不要在命令里写真实密码）：

```powershell
mysql -u root -p --default-character-set=utf8mb4
```

在 MySQL 客户端中执行：

```sql
CREATE DATABASE neighbortrade
  CHARACTER SET utf8mb4
  COLLATE utf8mb4_0900_ai_ci;

-- 占位符，必须替换为你自己的强密码；不要把真实密码提交到仓库
CREATE USER 'neighbortrade_migrator'@'localhost'
  IDENTIFIED BY '<CHANGE_ME_MIGRATION_PASSWORD>';
CREATE USER 'neighbortrade_app'@'localhost'
  IDENTIFIED BY '<CHANGE_ME_APP_PASSWORD>';

-- 迁移账号需要 DDL 权限；只授权本数据库
GRANT ALL PRIVILEGES ON neighbortrade.* TO 'neighbortrade_migrator'@'localhost';

-- 应用账号只做运行时读写；不要给它 DDL 权限
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade.* TO 'neighbortrade_app'@'localhost';
```

生产环境建议把迁移账号和应用账号彻底分开，并由 CI/密钥管理系统注入密码。不得把密码写进 SQL 文件、README、`.env.example` 之外的文件或 Git 提交。

## 5. 使用 Flyway 执行迁移

### 安装与版本

- 安装支持 MySQL 8.4 的 Flyway CLI（建议使用当前稳定版），并确认 `flyway --version` 可执行。
- 本次实测使用 **Flyway 10.22.0 + MySQL Connector/J 9.2.0**；该版本会警告 MySQL 8.4 支持未测试。生产前应使用官方支持 8.4 的版本（公开信息指向 11.13.3 及以上）。
- Flyway 的 MySQL 支持可能需要额外的 MySQL JDBC 驱动；把 `mysql-connector-j-*.jar` 放入 `drivers/` 或按官方文档配置。
- 不要把 Flyway 的账号密码写入 `flyway.conf` 后提交。通过环境变量或 CI Secret 注入。

### 配置环境变量

在项目根目录执行，以下值全部是占位符：

```powershell
$env:FLYWAY_URL = "jdbc:mysql://127.0.0.1:3306/neighbortrade?useUnicode=true&characterEncoding=UTF-8&serverTimezone=UTC"
$env:FLYWAY_USER = "neighbortrade_migrator"
$env:FLYWAY_PASSWORD = "<从密码管理器或 CI Secret 注入，不要写入仓库>"
```

### 执行

```powershell
flyway -locations="filesystem:database/migration" -baselineOnMigrate=false migrate
```

推荐让 Flyway 从 `FLYWAY_URL`、`FLYWAY_USER`、`FLYWAY_PASSWORD` 环境变量读取连接信息，不要把密码放到命令行参数或提交到脚本中。

执行顺序由 Flyway 按 V1、V2、……、V7 保证。不要手工跳号执行，也不要修改已经应用过的迁移文件。

### 查看执行结果

```powershell
flyway -locations="filesystem:database/migration" info
flyway -locations="filesystem:database/migration" validate
```

SQL 查询：

```sql
SELECT installed_rank, version, description, type, success, installed_on
FROM flyway_schema_history
ORDER BY installed_rank;
```

正常结果应包含 V1 至 V7，且 `success = 1`。

### 新数据库与已有数据库

- 全新空库：`baselineOnMigrate=false`，直接 `migrate`。
- 已有表但没有 Flyway 历史的数据库：先人工比对结构，不要直接 `baseline` 跳过迁移。
- 已经应用过的迁移：只能新增 V8、V9，不要改 V1-V7。Flyway 会校验 checksum；修改历史文件会导致 `validate` 失败。
- `flyway clean` 会删除整个 schema，禁止在生产或有数据的库执行。
- `flyway repair` 只用于修复失败迁移记录或校验和，必须先确认原因，不能当作日常操作。

## 6. 验证表、索引和约束

### 6.1 表和引擎

```sql
SELECT COUNT(*) AS table_count
FROM information_schema.tables
WHERE table_schema = 'neighbortrade';
-- 期望：31

SELECT table_name, engine, table_collation
FROM information_schema.tables
WHERE table_schema = 'neighbortrade'
ORDER BY table_name;
-- 期望：31 行，全部 InnoDB，全部 utf8mb4_0900_ai_ci
```

### 6.2 主键和自增

```sql
SELECT COUNT(*) AS primary_keys
FROM information_schema.table_constraints
WHERE constraint_schema = 'neighbortrade'
  AND constraint_type = 'PRIMARY KEY';
-- 期望：31

SELECT COUNT(*) AS auto_increment_columns
FROM information_schema.columns
WHERE table_schema = 'neighbortrade'
  AND extra LIKE '%auto_increment%';
-- 期望：0
```

### 6.3 外键

```sql
SELECT COUNT(*) AS foreign_keys
FROM information_schema.referential_constraints
WHERE constraint_schema = 'neighbortrade';
-- 当前为 73

SELECT delete_rule, COUNT(*)
FROM information_schema.referential_constraints
WHERE constraint_schema = 'neighbortrade'
GROUP BY delete_rule;
-- 期望：全部 RESTRICT
```

### 6.4 关键唯一索引

```sql
SHOW INDEX FROM reservations;
SHOW INDEX FROM cancellation_requests;
SHOW INDEX FROM trade_arrangements;
SHOW INDEX FROM reviews;
SHOW INDEX FROM punishment_approvals;
SHOW INDEX FROM punishment_suspension_requests;
SHOW INDEX FROM reexaminations;
SHOW INDEX FROM account_association_reexaminations;
SHOW INDEX FROM notifications;
SHOW INDEX FROM scheduled_tasks;
```

应重点确认：

- `reservations.uk_reservations_active_product`：`Non_unique = 0`。
- `cancellation_requests.uk_cancellation_requests_pending`：`Non_unique = 0`。
- `trade_arrangements.uk_trade_arrangements_version`：`Non_unique = 0`。
- `trade_arrangements.uk_trade_arrangements_confirmed`：`Non_unique = 0`。
- `reviews.uk_reviews_reservation_reviewer`：`Non_unique = 0`。
- `punishment_approvals.uk_punishment_approvals_punishment`：`Non_unique = 0`。
- `punishment_suspension_requests.uk_punishment_suspension_id_punishment`：`Non_unique = 0`（组合外键引用目标）。
- `punishment_suspension_requests.uk_punishment_suspension_open`：`Non_unique = 0`。
- `reexaminations.uk_reexaminations_round`：`Non_unique = 0`。
- `reexaminations.uk_reexaminations_open`：`Non_unique = 0`。
- `account_association_reexaminations.uk_account_association_reexam_round`：`Non_unique = 0`。
- `account_association_reexaminations.uk_account_association_reexam_open`：`Non_unique = 0`。
- `notifications.uk_notifications_successful`：`Non_unique = 0`。
- `scheduled_tasks.uk_scheduled_tasks_idempotency`：`Non_unique = 0`。

### 6.5 生成列

```sql
SELECT table_name, column_name, generation_expression
FROM information_schema.columns
WHERE table_schema = 'neighbortrade'
  AND generation_expression <> ''
ORDER BY table_name, ordinal_position;
```

应看到 8 个生成列：

- `reservations.active_product_id`
- `product_images.cover_product_id`
- `cancellation_requests.pending_reservation_id`
- `trade_arrangements.confirmed_reservation_id`
- `reexaminations.open_appeal_id`
- `account_association_reexaminations.open_appeal_id`
- `punishment_suspension_requests.open_punishment_id`
- `notifications.successful_notification_id`

### 6.6 CHECK 约束

```sql
SELECT COUNT(*) AS check_constraints
FROM information_schema.table_constraints
WHERE constraint_schema = 'neighbortrade'
  AND constraint_type = 'CHECK';
-- 当前为 156
```

抽查：

```sql
SHOW CREATE TABLE reservations\G
SHOW CREATE TABLE cancellation_requests\G
SHOW CREATE TABLE trade_arrangements\G
SHOW CREATE TABLE evidences\G
SHOW CREATE TABLE punishment_approvals\G
SHOW CREATE TABLE punishment_suspension_requests\G
SHOW CREATE TABLE reexaminations\G
SHOW CREATE TABLE account_association_reexaminations\G
SHOW CREATE TABLE case_deadlines\G
```

### 6.7 初始化数据

```sql
SELECT id, role_code, role_name FROM roles ORDER BY id;
-- 期望 3 行：USER / AUDITOR / ADMIN

SELECT COUNT(*) FROM categories;
-- 期望 18（10 个一级 + 8 个二级）
```

`V7__initialize_base_data.sql` 使用 `NOT EXISTS` 按唯一业务编码判断，重复执行不会重复插入角色或分类。可以用下面方式验证：

```powershell
# 第二次执行 V7 应成功，且 counts 不变
mysql -u neighbortrade_migrator -p --default-character-set=utf8mb4 neighbortrade < database/migration/V7__initialize_base_data.sql

mysql -u neighbortrade_migrator -p -e "SELECT COUNT(*) FROM neighbortrade.roles; SELECT COUNT(*) FROM neighbortrade.categories;"
```

PowerShell 不支持 `<` 重定向时，请在 `cmd.exe` 中执行，或使用 MySQL 客户端的 `source` 命令。

### 6.8 自动化测试脚本

`database/tests/run_database_tests.py` 会重建一个独立的 `*_test` 数据库并执行 V1-V7 及数据库约束测试。它会 **DROP/CREATE** 测试库，因此必须显式传 `--reset`，且库名必须以 `_test` 结尾。

```powershell
$env:MYSQL_PASSWORD = "<从密码管理器读取，不要提交>"

python database/tests/run_database_tests.py `
  --host 127.0.0.1 --port 3306 `
  --user neighbortrade_test `
  --database neighbortrade_test `
  --reset
```

详细说明见 [tests/README.md](tests/README.md)。

## 7. 备份与恢复

### 7.1 备份

使用 `mysqldump` 的 `--result-file`，避免 PowerShell 文本重定向改变编码：

```powershell
mysqldump `
  --single-transaction `
  --routines `
  --triggers `
  --events `
  --no-tablespaces `
  --set-gtid-purged=OFF `
  --default-character-set=utf8mb4 `
  --result-file="D:\backup\neighbortrade-20261128-213000.sql" `
  -u neighbortrade_backup -p `
  neighbortrade
```

`-p` 后面不要直接跟密码，让客户端提示输入。备份账号需要 `SELECT`、`LOCK TABLES`、`SHOW VIEW`、`TRIGGER` 等权限；按实际恢复需求最小化授权。

### 7.2 恢复

先恢复到新数据库，验证通过后再切换，不要直接覆盖生产库：

```sql
CREATE DATABASE neighbortrade_restore
  CHARACTER SET utf8mb4
  COLLATE utf8mb4_0900_ai_ci;
```

在 `cmd.exe` 中执行（PowerShell 对 `<` 支持不同）：

```bat
mysql -u neighbortrade_migrator -p --default-character-set=utf8mb4 neighbortrade_restore < D:\backup\neighbortrade-20261128-213000.sql
```

恢复后至少检查：

```sql
SELECT COUNT(*) FROM information_schema.tables
WHERE table_schema = 'neighbortrade_restore';

SELECT COUNT(*) FROM neighbortrade_restore.roles;
SELECT COUNT(*) FROM neighbortrade_restore.categories;

SELECT COUNT(*) FROM flyway_schema_history;
```

### 7.3 对象存储

证据和商品图片只保存 `object_key`，文件本体在对象存储中。数据库备份**不包含**这些文件。必须同时备份：

- 对象存储桶/前缀。
- 文件元数据表（`product_images`、`reservation_snapshot_images`、`evidences`）。
- 访问策略和加密密钥。

### 7.4 恢复演练

至少每季度在隔离环境做一次恢复演练，记录：

- 备份文件校验和。
- 恢复耗时。
- 表数量、关键行数、外键和 CHECK 是否完整。
- 对象存储文件是否可读取。

## 8. 常见错误与处理

| 错误 | 常见原因 | 处理 |
|---|---|---|
| `ERROR 1045 (28000)` | 用户名/密码/主机不匹配 | 检查 `user@host`；不要猜密码；通过密码管理器或 `-p` 交互输入 |
| `ERROR 1049 (42000)` | 数据库不存在 | 先创建 `neighbortrade`，确认连接串中的库名 |
| `ERROR 1062 (23000)` | 唯一键冲突 | 查看错误里的索引名；预约占用、待处理取消、评价、版本号、重新审查轮次/处理中记录、暂停申请、幂等键都可能触发 |
| `ERROR 1452 (23000)` | 外键父记录不存在或组合不匹配 | 检查插入顺序和 ID；失败通知、暂停日志的 `(suspension_request_id, punishment_id)` 组合不匹配都会被拒绝 |
| `ERROR 1215 (HY000)` | 外键字段类型/符号/引擎不匹配 | 外键列必须是同类型 `BIGINT UNSIGNED`；两张表都使用 InnoDB |
| `ERROR 3819 (HY000)` | CHECK 约束失败 | 按约束名定位业务状态；暂停范围为空/`ALL`、重新审查状态不完整等都会触发 |
| `Unknown collation: utf8mb4_0900_ai_ci` | 使用了低于 8.0 的 MySQL/MariaDB | 安装 MySQL 8.4 LTS；不要用 MariaDB 代替 |
| `Specified key was too long` | 旧版本/旧行格式 | 使用 MySQL 8.4 + InnoDB + DYNAMIC 行格式；检查索引列长度 |
| `FlywayValidateException: Detected failed migration` | 迁移中断或 checksum 变化 | 先看 `flyway_schema_history` 和错误日志；修复后按 Flyway 官方流程处理，不要手改历史 |
| `Flyway checksum mismatch` | 修改了已应用的 V1-V7 | 恢复原文件；需要变更时新增 V8，不要改历史 |
| `Public Key Retrieval is not allowed` | JDBC 使用 `caching_sha2_password` 但未配置安全连接 | 生产使用 TLS；本地临时才考虑 `allowPublicKeyRetrieval=true`，不要默认开启 |
| `The server time zone value ...` | JDBC 时区未配置 | URL 加 `serverTimezone=UTC`，并统一服务器时区 |
| `Lock wait timeout exceeded` | 并发事务长时间持锁 | 检查预约创建/终止事务；缩短事务、按固定顺序锁商品行，应用层重试 |
| `Cannot delete or update a parent row` | 外键 `RESTRICT` 阻止删除历史 | 这是预期行为；用状态字段处理业务变化，不物理删除历史 |

## 9. 安全要求

- 数据库密码、JWT 密钥、对象存储密钥不得写入仓库。
- 应用账号只授予运行所需的最小权限；迁移账号单独管理。
- 生产连接使用 TLS，禁止明文公网连接。
- 备份文件加密保存，并限制访问权限。
- `audit_logs.summary`、通知内容、日志中不得写入密码、完整身份证号、完整银行卡号等敏感信息。
- 证据和商品图片使用私有对象存储桶；数据库只保存 `object_key`，下载必须经过鉴权。
- 不执行 `flyway clean`、`DROP DATABASE`、`TRUNCATE` 等破坏性操作，除非是在明确隔离的测试环境。

## 10. 当前验证状态

已验证环境：

| 环境 | 用途 | 结果 |
|---|---|---|
| MySQL 8.0.46，端口 3307 | 前一轮兼容性基线，mysql 客户端执行 V1-V7 | 124 PASS / 0 FAIL |
| MySQL 8.4.13，端口 3308 | 本次真实 8.4 验证，Flyway 10.22.0 | V1-V7 迁移成功；124 PASS / 0 FAIL |
| 原有 MySQL80，端口 3306 | 用户原有服务 | **未连接、未修改、未停止** |

MySQL 8.4.13 + Flyway 10.22.0：

- `flyway info`（迁移前）：V1-V7 全部 Pending。
- `flyway migrate`：成功创建 `flyway_schema_history`，V1-V7 全部应用，schema version=7。
- `flyway info`（迁移后）：V1-V7 全部 Success，无 Failed/Pending/Out-of-Order。
- `flyway validate`：`Successfully validated 7 migrations`。
- `flyway_schema_history`：7 条记录全部 `success=1`，checksum 一致。
- 31 张应用表、31 个主键、73 个 `RESTRICT` 外键、156 个 CHECK、8 个生成列、0 个 `AUTO_INCREMENT`。
- 124 项数据库测试全部通过，含 2 项并发测试和处罚日志组合外键测试。

**重要限制**：Flyway 10.22.0 对 MySQL 8.4 输出“support has not been tested”的警告；实际迁移通过，但不是官方支持的版本组合。生产前应升级到支持 8.4 的 Flyway（公开信息指向 11.13.3 及以上）并复跑。

未完成：

- 使用官方支持 MySQL 8.4 的 Flyway 版本复跑。
- 9 项后端业务规则测试和 2 项后端事务并发测试。
- 备份恢复、PITR、对象存储恢复。
- 生产规模数据量、慢查询、全文检索效果。

详细记录：

- [MySQL 8.4 + Flyway 专项报告](../docs/database/mysql84-flyway-validation.md)
- [跨版本验证结果](../docs/database/validation-results.md)
- [MySQL 8.4 测试日志](../docs/database/functional-test-log.txt)
- [Flyway 命令输出](../docs/database/mysql84-flyway-command-output.txt)
