# 历史阶段记录（不代表当前范围）

# NeighborTrade（邻里易物）

## 课程交付检查点 · 2026-12-05

个人项目：S26051405 孙鹏。当前有六个实际业务包、USER/AUDITOR/ADMIN三种角色，完整用户端、商品审核和平台取消只读队列。下文阶段记录保留历史，最新状态以本节和docs/quality为准。

已验证：后端401项（397通过、4跳过，0失败/错误）；前端21项与严格构建；OpenAPI58操作/51路径；V1–V7两份14文件哈希保持，无V8。四项跳过是Windows环境不能创建符号链接的文件存储测试，不算通过；Linux CI应重新执行。有效物理代码行近似统计：后端9536、前端4963，方法与排除规则见docs/quality/effective-lines.json，不等于覆盖率或作者归因。

### 快速启动（Docker Linux容器模式 + Python3.10+）

```text
python scripts/run_stack.py up
python scripts/create_demo_accounts.py
```

打开http://127.0.0.1:18000。四个演示身份和随机密码保存在本机.secrets/demo-accounts.json，不要公开；图片示例在demo/assets，可自行发布并用审核员审批。仅前端映射回环18000，不占用主机MySQL3306；停止用python scripts/run_stack.py stop，不删除数据卷。

完整部署指南：docs/deployment/README.md；API：docs/api/openapi.yaml；架构：docs/architecture/架构设计说明书.md及12份ADR；Skill：skills/README.md。Maven Wrapper已实际验证为3.9.16；根目录mvnw.cmd -f backend/pom.xml verify可跑测试，需独立MySQL测试账号与TEST_DB/TEST_FLYWAY环境变量。

当前Docker引擎尚未检测到。Compose配置校验与打包后的原生迁移入口已通过，完整镜像构建、代理和冷启动计时仍待实测；演示账号辅助脚本和远程CI也未实际运行。首次网络下载耗时不预先声称少于10分钟。测试、原生浏览器检查与容器验证分别留证。

演示视频为6分30秒AI配音、真实界面关键帧和源码摘录讲解草稿，非本人连续操作录屏；提交前须本人复核补录。没有公网地址或可验证六周Git历史，不倒签提交；教师意见和本人声明待真实确认。


面向全国普通用户的闲置物品交易与可信流转平台。当前仓库已完成数据库设计（MySQL 8.4 + Flyway V1-V7）、Spring Boot 后端骨架以及**用户注册、登录、JWT 认证、角色权限控制**和**商品模块阶段0/1/2/3（公开只读接口、商品创建与编辑、图片上传与管理、审核与上下架）**，并包含**预约阶段1、阶段2取消协商和阶段3交易约定版本及双方确认**；已包含双方完成交易、商品已售与双向评价；现已接入 Vue 用户端与商品审核后台；完整纠纷处理接口仍待实现。

## 当前范围

已覆盖：

- 用户、角色与权限基础表。
- 商品发布、图片、审核与分类。
- 预约、商品快照、交易约定版本和双方协商取消。
- 双向评价已实现；纠纷、证据、处理决定、申诉和重新审查目前仅有数据库结构。
- 处罚、永久限制双人复核、处罚暂停独立审批、处罚历史的数据库结构；业务接口尚未实现。
- 账户关联案件、独立申诉和可多轮重新审查的数据库结构；业务接口尚未实现。
- 站内通知、投递尝试、案件期限、定时任务和审计日志。
- Spring Boot 后端骨架：统一响应、全局异常、健康检查、数据库连接检查、安全默认拒绝基线。
- 用户注册、BCrypt 密码哈希、用户名/邮箱/手机号登录、JWT 认证、账号状态检查和 USER/AUDITOR/ADMIN 角色控制。
- 应用账号与 Flyway 迁移账号分离，应用账号无 DDL 权限。

明确不在第一版范围：

- 在线支付和资金托管。
- 第三方物流接口和实时物流跟踪。
- 复杂信用评分算法。
- Redis、RabbitMQ、Kafka 等基础设施。

## 目录结构

```text
NeighborTrade/
├── .gitignore
├── README.md
├── backend/
│   ├── .env.example
│   ├── .gitignore
│   ├── MIGRATION-SHA256.txt
│   ├── README.md
│   ├── pom.xml
│   ├── scripts/{grant-app.sql,grant-migrator.sql}
│   └── src/
│       ├── main/
│       │   ├── java/com/neighbortrade/
│       │   │   ├── NeighborTradeApplication.java
│       │   │   ├── common/{api,config,exception,health,id}/
│       │   │   ├── security/{jwt,authentication}/
│       │   │   ├── module/user/{controller,dto,entity,repository,service}/
│       │   │   └── module/{product,reservation,review,dispute,notification,admin}/
│       │   └── resources/
│       │       ├── application.yml
│       │       └── db/migration/V1..V7.sql
│       └── test/java/com/neighbortrade/
├── frontend/                 # Vue 3 + TypeScript 用户端与商品审核后台
├── database/
│   ├── README.md
│   ├── migration/
│   │   ├── V1__create_user_and_role_tables.sql
│   │   ├── V2__create_product_tables.sql
│   │   ├── V3__create_reservation_tables.sql
│   │   ├── V4__create_review_and_dispute_tables.sql
│   │   ├── V5__create_punishment_and_association_tables.sql
│   │   ├── V6__create_notification_task_audit_tables.sql
│   │   └── V7__initialize_base_data.sql
│   └── tests/
│       ├── README.md
│       └── run_database_tests.py
└── docs/
    └── database/
        ├── database-migration-notes.md
        ├── functional-test-log.txt
        ├── functional-test-log-mysql80.txt
        ├── mysql84-flyway-command-output.txt
        ├── mysql84-flyway-validation.md
        └── validation-results.md
```

## 快速开始

1. 安装 MySQL 8.4 LTS，并启动 MySQL 服务。
2. 创建 `neighbortrade` 数据库，字符集 `utf8mb4`，排序规则 `utf8mb4_0900_ai_ci`。
3. 按顺序执行 `database/migration/` 下的 V1 至 V7，或使用 Flyway `migrate`。
4. 用 `database/README.md` 中的 SQL 检查 31 张表和关键索引。

详细步骤、备份恢复、常见错误见 [database/README.md](../../database/README.md)。

## 后端工程骨架

`backend/` 是 Spring Boot 3.5.16 + Java 17 + Maven 3.9.16 的骨架，使用
Flyway 11.20.3 管理 V1-V7，使用 JPA 的 `ddl-auto=validate` 防止 Hibernate
改表。应用运行账号只有业务表 DML 权限，Flyway 使用独立迁移账号，账号创建和
授权脚本在 `backend/scripts/`。当前包含统一响应、全局异常、健康检查、
数据库连接检查、注册/登录/JWT 认证、角色权限控制，以及商品模块阶段0/1的
公开只读接口、商品创建与编辑、图片管理、商品审核与上下架；**已有预约阶段1和阶段2取消协商，尚无评价及完整纠纷处理接口**。

认证接口：

- `POST /api/auth/register`：注册普通 USER。
- `POST /api/auth/login`：用户名、邮箱或手机号登录，返回 30 分钟 access token。
- `GET /api/auth/me`：当前用户信息。
- `GET /api/admin/ping`：仅 ADMIN 可访问的权限探针。

数据库实际角色为 `USER`、`AUDITOR`、`ADMIN`；产品描述中的 REVIEWER 在本项目
中对应数据库记录 `AUDITOR`，没有创建不存在的 REVIEWER 角色。

```powershell
cd backend
Copy-Item .env.example .env
mvn clean test
mvn spring-boot:run
```

详细配置、测试和 Flyway 版本限制见 [backend/README.md](../../backend/README.md)。

## 设计要点

- 所有业务主键由应用层生成，统一使用 `BIGINT UNSIGNED`，不使用 `AUTO_INCREMENT`。
- `reservations.active_product_id` 是生成列，配合唯一索引保证同一商品同一时刻只有一条有效占用预约。
- 取消申请必须双方协商一致，`CANCELLED` 与管理员强制终止的 `FORCE_TERMINATED` 是两个不同状态。
- 取消期限只从“成功通知”起算；失败通知不能被取消申请或案件期限引用。
- 交易约定按版本保存，重要事项修改需要买卖双方重新确认，旧确认版本在新版本确认前继续有效。
- 重新审查按 `(appeal_id, reexamination_round)` 保留多轮历史，同一申诉同一时刻最多一条 PENDING/IN_PROGRESS。
- 永久限制必须由两名不同管理员分别提议和复核；处罚暂停另走独立审批表，原处罚决定人不能独自批准暂停。
- 证据同时只能归属普通纠纷或账户关联案件，文件只保存对象存储 `object_key`，不依赖公开 URL。
- 历史交易、证据、处罚和审计记录不做物理删除，外键统一使用 `RESTRICT`。

## 验证状态

- 最新（2026-12-05）：全量 `mvn -o clean test` **380项，376通过，4跳过，0失败/错误**。
- 阶段4与评价新增 **65项真实MySQL集成测试全部通过**；阶段3的51项测试继续通过。
- 以下迁移与旧阶段数字保留为历史验证记录，不代表当前测试总数。

- 已对 V1 至 V7 做静态结构检查。
- 已在**隔离的 MySQL 8.0.46 实例**上执行 V1-V7，并完成 124 PASS / 0 FAIL 的数据库测试（前一轮基线）。
- 已在**隔离的 MySQL 8.4.13 实例**上使用 **Flyway 10.22.0** 实际执行 V1-V7：`info`/`migrate`/`info`/`validate` 全部成功，7 条历史记录全部 Success，checksum 一致。
- 在 MySQL 8.4.13 的独立测试库上重新执行 124 项数据库测试：**124 PASS / 0 FAIL**，含 2 项数据库层并发测试和处罚日志组合外键测试。
- 重要限制：Flyway 10.22.0 会警告 MySQL 8.4 支持未测试；生产前应升级到官方支持 8.4 的 Flyway 版本（公开信息指向 11.13.3 及以上）并复跑。
- 后端骨架使用 **Flyway 11.20.3**，在 MySQL 8.4.13 上实际执行 V1-V7 并通过；它不再打印 8.4 支持警告，但 Redgate 当前支持矩阵仍未明确列出 MySQL 8.4，因此不声称“官方认证兼容”。
- 后端骨架 + 认证模块 + 商品模块阶段0/1/2/3和预约模块阶段1实际执行 `mvn clean test`：**225 tests: 221 PASS, 4 SKIPPED, 0 FAIL**，覆盖原有 37 项认证/基础测试，以及商品状态策略、FREE/RESERVED 派生、分类树、公开列表/详情、封禁卖家和停用分类过滤、公开图片访问策略、商品创建/编辑所有权、版本冲突、图片上传/排序/封面/删除，以及预约创建/快照/卖家响应/撤回/超时和审计。
- 实际启动并验证 `FLYWAY_ENABLED=false` 路径：已迁移数据库、应用账号启动成功，`/api/health` 返回 UP。
- 实际 HTTP 验证：注册 201、登录 200、`/api/auth/me` 200、无 Token 401、USER 访问 admin 403、ADMIN 访问 admin 200。
- 9 项后端业务规则、2 项后端事务并发、备份恢复和生产性能仍未执行。
- 原有 MySQL80/3306 未被连接、修改或停止。

详细记录：

- [MySQL 8.4 + Flyway 专项报告](../database/mysql84-flyway-validation.md)
- [跨版本验证结果](../database/validation-results.md)
- [Flyway 命令输出](../database/mysql84-flyway-command-output.txt)
- [MySQL 8.4 测试日志](../database/functional-test-log.txt)

## 下一步

预约阶段1至阶段4及双向评价均已实现并完成回归。
接下来优先贯通 Vue 用户端和审核后台的可演示主流程，
再按边界评审推进平台纠纷处理及课程交付。生产部署前仍需复核数据库迁移兼容性和环境配置。

## 预约取消阶段2（2026-12-04）

已新增已接受预约的取消申请、双方查询、对方同意/拒绝、申请人撤回，
以及原始站内通知成功后的24/40小时提醒与48小时平台审查升级。
超时不会自动同意或释放商品。取消通知、期限和任务在同一事务中建立，
旧领取凭证、过期租约、业务抑制和基础设施失败分别处理。

阶段2仅支持 IN_APP，不包含邮件、短信、平台证据、责任裁定、处罚或申诉。
详细接口和失败语义见 `backend/README.md`；新增接口契约位于
`docs/api/reservation-stage2.openapi.yaml`。当前仍无前端或 Git 历史，不能据此宣称课程交付已完成。


### 2026-12-04 阶段2实际验证

恢复项目专用 MySQL 8.4.13 / 127.0.0.1:3308 后执行全量 `mvn -o clean test`：
**264项，260通过，4跳过，0失败/错误**。4项跳过均为原有Windows符号链接环境限制。
最后调整结果通知中文文案后，再次执行 `CancellationIntegrationTest`：**39项全部通过**。
包含真实1213死锁重试、1205锁等待超时、领取凭证失效、通知/期限/审计失败回滚和并发竞争。
V1–V7两处共14份文件SHA-256与交接基准一致；未新增V8。测试未连接MySQL80/3306。


## 当前交付目标与路线（2026-12-05）

最终交付是全国普通用户可使用、按角色可演示的闲置交易平台：
普通用户完成发布、浏览、预约、协商、约定、取消或完成及评价；
审核员处理商品审核；管理员处理平台介入及运营查询。前端计划沿用
Vue 3 + TypeScript + Element Plus，后端沿用现有模块化 Spring Boot 与 MySQL。
不引入支付托管、物流平台、实时聊天或不必要的微服务/中间件。

| 交付部分 | 当前真实进度 / 后续工作 |
|---|---|
| 账号与权限 | 已有注册、登录、JWT和三类角色；已接入登录注册与个人中心页面 |
| 商品发布与检索 | 已有发布、图片、审核、上下架、公开查询及对应页面 |
| 预约与交易协作 | 预约、取消、约定、双方完成及SOLD已接入真实页面 |
| 站内通知与期限 | 已有可靠发送任务、取消提醒/升级；已接入消息、未读数与收件人已读 |
| 双向评价 | 已有不可直接改写的双方评价、个人历史、公开评分汇总及页面 |
| 审核与平台处理 | 商品审核已有；纠纷举证/裁决等须先完成结构与边界评审 |
| 可演示前端 | 已建立 Vue 用户端与商品审核后台，通过本地真实 API 联调 |
| 课程交付 | 五视图、至少8条ADR、至少3个Skill与真实使用记录、部署/视频/答辩材料待逐步补齐 |

课程要求按个人项目至少6个职责明确的模块验收，不能把交易子步骤或空包凑成独立模块。
当前仍没有Git仓库，真实版本记录需后续建立，不能补造历史或使用记录。

## 交易约定阶段3

新增提案、历史、详情、双方确认和有理由的拒绝/撤回。
重要事项变更须双方分别确认；新版本生效前保留旧约定。仅备注变化可继承既有同意，
服务器自行比较内容，不能由客户端跳过确认。取消/平台审查期间暂停约定写入，历史保留。

接口与实现说明见 `backend/README.md`，契约见 `docs/api/reservation-stage3.openapi.yaml`。
本阶段没有增加数据库表或修改V1–V7，也不包含交易完成或评价功能。


## 双方完成与评价（2026-12-05）

后端已贯通预约创建、卖家接受、约定版本确认、双方声明交易完成、商品已售及双方评价。
完成确认与当前约定和协商版本绑定；一方确认不释放商品，第二方确认才原子写入COMPLETED和SOLD。
取消、平台审查及待处理约定会阻断完成；协商变化后旧确认保留历史但不能跨版本生效。

评价只允许已完成交易双方各写一次；相同请求重试不重复，不同内容不能覆盖。
公开接口仅提供评分总数、均分及星级分布，评价正文限双方及自己的收发评价历史。
评分汇总为真实SQL聚合，并过滤跨表关系不合法或时间早于完成的异常记录。

本阶段沿用已设计的审计流水过渡方案保存完成确认，不复用约定同意字段。
没有改V1–V7或增加V8；专用完成确认表的生产方案仍需单独评审。
该阶段之后已建立前端并通过本地浏览器联调；尚未完成公网部署。
接口契约：`docs/api/completion-review.openapi.yaml`；详情与测试说明见 `backend/README.md`。


## Vue 用户端与商品审核后台（2026-12-05）

前端位于 `frontend/`，使用 Vue 3、TypeScript、Vue Router 和 Element Plus。
包含真实商品大厅、发布与图片管理、审核、预约、协商、约定、完成、评价、消息及账户页面；
交易双方与审核员的权限仍由后端逐请求验证。具体启动步骤见 `frontend/README.md`。

新增本人商品列表、未读数和已读接口；完整状态筛选支持取消、平台审查和完成状态。
客户端使用无损 Long ID 解析、私有图片授权加载、当前标签页令牌及明确的版本确认。
前端21项测试、严格类型检查与构建通过；后端387项回归中383通过，4项为原有Windows符号链接跳过。
本地浏览器实际验证了发布/上传/审核通过与拒绝、预约/接受、双方约定确认、取消/撤回、双方完成和评价。

本轮没有修改V1–V7或新增V8；没有连接MySQL80/3306。独立开发库和测试库位于本地3308实例。
仍待完成：纠纷等后续业务、容器/部署、完整五视图和ADR、可执行Skills及真实使用记录、演示材料和真实Git版本记录。
