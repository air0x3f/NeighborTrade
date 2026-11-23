# 完整范围补齐：数据库与业务变更提案

日期：2026-12-05；状态：用户已批准并实施V8；下文为原始提案记录，当前实现与验证以架构正文、ADR013–015和release-verification.md为准。

用户已确认：完整以物换物流程；工作日采用中国大陆法定节假日与调休日历。
原提案阶段未执行结构变更；后续经用户批准仅新增V8，V1–V7保持原始字节。V9未获批准，不创建。

## 1. 需要新增迁移的具体原因

1. V3 reservations 一行只指向一件商品；仅复制两个独立预约无法保证换物同时接受、同时取消与同时完成。
2. V4 dispute_cases 没有来源取消申请关联、双方独立陈述和联系记录，也没有与责任决定分开的预约处理决定。
3. V6 case_deadlines 的唯一键是 (case_type, case_id, deadline_type)，同案两人的 EVIDENCE_SUBMISSION 会冲突；CHECK 不允许复审对象类型和逐阶段工作日期限。
4. V4 appeals.status 只有 ACCEPTED/REJECTED 等，无法独立表达维持、修改、撤销原责任决定的详细结果。
5. 没有可追溯的节假日/调休日历、一次延期的原始期限和审批记录。
6. 通知、任务、审计的 business_type CHECK 不包含 EXCHANGE、REEXAMINATION、ACCOUNT_ASSOCIATION_REEXAMINATION。

不采用把双方期限全部塞进 OTHER、用 SYSTEM 通知假关联、把完整换物只写进描述、覆盖责任决定或使用大段 JSON 代替关键关系的方案。

## 2. 拟新增的12张表

| 表 | 主要字段与约束 | 用途 |
|---|---|---|
| cancellation_case_links | id、cancellation_request_id UNIQUE FK、dispute_case_id UNIQUE FK、created_at | 取消升级与正式案件一对一；重复升级幂等 |
| case_statements | id、dispute_case_id FK、submitter_id FK、version_no、content、submitted_at；UNIQUE(case, submitter, version) | 双方文字陈述逐版追加，不能覆盖旧材料 |
| case_contact_records | id、dispute_case_id FK、party_user_id FK、contacted_by FK、method、outcome、note、contacted_at | 管理员主动联系双方的真实记录，不把点击按钮当成已联系 |
| reservation_resolutions | id、dispute_case_id FK、resolution_round、outcome、reason、decided_by FK、decided_at；UNIQUE(case, round)；一次延期生成唯一键 | 独立记录 MAINTAIN / TERMINATE / EXTEND，不自动决定任何一方责任 |
| governance_windows | id、owner_type/id、subject_user_id FK、phase、start_notification_id FK、started_at、original_deadline_at、deadline_at、status、extension_count、calendar_release_id；UNIQUE(owner, subject, phase) | 双方独立举证、7天申诉、复审受理/审核、对方48h/申请人24h、关联48h的期限；只有SENT通知才生成需通知起算的期限 |
| governance_window_events | id、window_id FK、action、old_deadline_at、new_deadline_at、reason、actor_id FK、created_at | 一次延期的不可变历史，拒绝第二次延期及超过允许上限 |
| governance_outcomes | id、owner_type/id、outcome、original_decision_id FK、result_decision_id FK、reason、decided_by FK、created_at；UNIQUE(owner_type, owner_id) | 申诉/复审维持、修改、撤销与原/新责任决定明确关联；旧决定不删除 |
| business_calendar_releases | id、year UNIQUE、source_url、source_title、source_sha256、coverage_start/end、imported_at | 官方年度日历来源、完整覆盖与内容指纹 |
| business_calendar_dates | calendar_release_id FK、calendar_date PK、is_workday、day_type、description | 明确每一天的工作/休息/调休状态，不能默默退化成周一至周五 |
| exchange_proposals | id、proposer_id FK、counterparty_id FK、offered_product_id FK、target_product_id FK、status、offer_message、expires_at、expected_*_updated_at、first_reservation_id UNIQUE FK、second_reservation_id UNIQUE FK、idempotency_key；CHECK不同用户/商品/预约 | 一件换一件的完整提案；双商品占用与后续共同生命周期的协调根 |
| exchange_snapshots | id、proposal_id FK、side、product_id FK、seller_id FK、category/title/description/price/condition/defects/usage/repair/location、captured_at；UNIQUE(proposal, side) | 提案时两件商品的不可变资料，不把后续编辑伪装成原提案 |
| exchange_snapshot_images | id、snapshot_id FK、storage_provider/object_key/mime/file_size/sha256/width/height/sort_order/is_cover | 两件商品独立图片快照，文件与数据库失败均补偿回滚 |

除 calendar_dates 使用日期主键外，其余新增主键采用当前 Snowflake；所有外键 RESTRICT，不级联删除历史。禁止将含姓名、联系方式、证据正文放入公开投影。

## 3. 对现有结构的变更

仅通过新增迁移执行：扩展 notifications、scheduled_tasks、audit_logs 的 business_type CHECK，保留现有全部枚举并增加三个新类型。历史 V6 文件字节保持不变。
为 reexaminations 和 account_association_reexaminations 各新增可空 evidence_discovered_at 与 discovery_explanation，用于核验30天新证据申请规则；历史记录保持NULL，不编造发现日期；新申请由应用强制填写。
不删除现有表、字段、数据或约束中的旧允许值；不改变现有取消48h、生成列占用、成功通知外键和 attempt 语义。
Flyway部署目标从7显式升到8，迁移历史白名单、43表运行用户DML授权、ID高水位查询同步调整。应用账号仍无DDL、root和迁移凭证。

## 4. 换物事务与接口边界

第一版采用一件换一件；不增加平台支付、托管、物流API，不做自动估值或自动补差价。
提案待处理24小时，不提前占用商品；双方仍可处理其他交易。接受时重新校验双方权限、所有权、商品上架审核、版本和可用性；任一商品变化或被占用则拒绝接受，不能只成功一半。
接受事务按商品ID升序锁两件商品，再按预约ID升序锁已有预约，最后锁提案；校验后原子建立两条相互对应的 ACCEPTED 预约、两份预约快照并绑定提案。两条占用继续共用原有 active_product_id UNIQUE 约束，与普通买卖预约竞争时也最多一个成功。
已接受换物的约定、双方完成、取消和平台决定均以共同交易处理：只能同时释放或同时完成两件商品。原有单腿预约写接口必须检测换物归属并拒绝单独操作；参与者查询跳转换物详情。普通买卖保持原流程。
交易约定复用主预约上的版本与确认记录；完成context包含换物提案、两腿状态、最新约定与取消版本。双向评价只在主预约各一次，避免一次换物算成两笔评分。
待处理提案可由发起人撤回、对方拒绝；接受与撤回、两提案争抢同一商品、普通预约与换物接受均有真实MySQL交错测试。

拟接口：POST /api/exchanges；GET /api/my/exchanges；GET /api/exchanges/{id}；POST accept/reject/withdraw；GET/POST arrangements、completion、cancellation-requests。接口增加预期版本/幂等键，过期请求409且不自动重放。

## 5. 平台审查、责任、处罚与申诉

取消48h到期：原子标记PLATFORM_REVIEW并幂等立案，分别发送双方举证通知；一方未送达不启动该方48h，更不能按创建时间提前裁定。通知耗尽只告警、保留占用，不自动认责。
管理员须记录双方联系情况；正式决定前检查两方举证状态、有效期限及材料。未回复不等于同意或有责。延期最多一次48h，必须写原因与原/新截止。
预约维持/终止与责任决定使用独立接口和记录。责任按买卖双方分别追加 case_decisions；强制终止绝不自动附加处罚。
处罚接口复用已有 punishments、punishment_approvals、punishment_suspension_requests、punishment_action_logs。永久限制在不同第二管理员批准前不得生效；暂停由与原决定/提议者不同管理员审批，保留高风险保护；按start/end实时判断功能权限，受限用户保留通知、本人历史、证据和申诉。
最终决定成功通知后7个自然日内申诉；审核5个工作日，可延期一次最多5工作日；结果维持/修改/撤销以新责任决定和操作日志留痕，同事务更新相关处罚/信用投影，历史不删除。
新证据应在发现或取得后30天内申请（保存发现时间与说明）；受理、复审各5工作日且分别只能延期一次5工作日；对方48h、申请人24h独立通知起算。没有明确覆盖的官方年度日历时阻止自动结算并提醒管理员补日历，不自动按周末推算。
账号关联案件仅由手机号/邮箱等可解释线索提交人工审核，不能仅凭IP/设备认定；处理48h、可延长一次48h、最长96h。关联申诉成功只恢复新账户因该关联产生的权限，不撤销旧账户原处罚。

## 6. 权限、锁序与审计

用户仅能访问本人/参与案件，ADMIN权限校验到服务层；AUDITOR仅商品审核，无责任裁定授权。
全局顺序：products(升序) → reservations(升序) → exchange_proposals(如有) → cancellation_requests → dispute_cases/association_cases → review/decision/punishment实体 → windows → notifications(升序) → scheduled_tasks(升序)。任何路由普通读后，持锁须重新校验归属与状态；禁止先锁任务再等通知或实体。
通知事务通过业务端口接入；成功送达、期限激活和lease末尾校验同事务。只有IN_APP；所有1213/1205/提交失败不伪造渠道失败attempt。相同业务事件集中Outbox创建，幂等键统一。
所有业务决定、处罚审批、期限延期、证据状态与账户权限变化均与审计同事务；敏感审计内容只给有权管理员，不能公开个人陈述。

## 7. 迁移兼容、升级与回退

先对3308隔离测试schema做V7→V8升级，以及空库V1→V8完整迁移；验证历史行不变、原有约束仍在、原7个SHA-256不变。
MySQL DDL不提供整体事务回滚；新增迁移先在临时测试schema演练，任何失败停止，不自动repair/clean，不触碰原MySQL80/3306。
真实开发数据升级前备份DB、图片及独立密钥；密钥不入交付包。容器DB不映射宿主3306。
回退采用兼容的代码回退及修复迁移；不能DROP新表删除新业务历史。业务开始产生V8数据后，禁止旧版单腿预约写接口重新上线。

## 8. 必须验证的场景与交付

新增真库测试：双商品原子占用/任一腿失败全部回滚；普通预约竞争；快照复制补偿；组级取消/完成；旧context冲突；两方不同sent_at；失败不计时；独立一次延期；跨春节/调休/跨年5工作日；日历缺失关闭自动流程；永久处罚双人复核；原决定者不得审批暂停；受限可读可申诉不可交易；申诉/复审同事务更新与旧历史保留；关联撤销不撤销旧账号处罚；对象越权；重复任务与旧租约。

完成后更新前端真实页面、全量OpenAPI、架构/ER/字典/ADR/追溯矩阵、测试报告、部署实际结果与源码交付包。现有PDF和视频在实现后重生成；用户本人签名、教师审批和历史Git记录必须由真实事实补充，不能由工具编造。

## 9. 本次请求的批准范围

允许新增一份 V8__extend_exchange_and_governance.sql（两处迁移副本内容一致），按上述12张表、3处CHECK扩展、两类复审各2个发现日期/说明字段和部署授权/高水位配套实现。
仅对隔离3308测试与本项目Docker数据库执行迁移；V1–V7保持字节不变。具体字段长度和非业务性索引可在该范围内调整；若新增其他业务范围或改变核心规则，另行说明。
