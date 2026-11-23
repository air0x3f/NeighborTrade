# 业务类型字段长度补充迁移提案

状态：用户明确暂不批准；不创建V9、不修改V1–V8。改用REEXAMINATION共同线类型及严格唯一归属解析，实际子类型保存在40字符的治理期限/结果记录中；见后续实现与测试记录。

真实MySQL集成测试已复现：ACCOUNT_ASSOCIATION_REEXAMINATION共33字符；V4 evidence_links.target_type和V6 notifications/scheduled_tasks/audit_logs.business_type均为VARCHAR(32)。CHECK枚举允许某值不代表字段长度足够。

拟新增 V9__widen_governance_business_types.sql，只执行下列4条ALTER，不新增表、枚举、业务规则或权限。43表/101外键/187CHECK/9生成列数量保持不变。

```sql
-- Proposal only: not yet in a Flyway migration directory.
ALTER TABLE evidence_links MODIFY COLUMN target_type VARCHAR(40) NOT NULL COMMENT '关联目标类型；容纳33字符账户关联复审类型';
ALTER TABLE notifications MODIFY COLUMN business_type VARCHAR(40) NOT NULL COMMENT '业务类型';
ALTER TABLE scheduled_tasks MODIFY COLUMN business_type VARCHAR(40) NOT NULL COMMENT '关联业务类型';
ALTER TABLE audit_logs MODIFY COLUMN business_type VARCHAR(40) NOT NULL COMMENT '关联业务类型';
```

这是VARCHAR扩容，已有值与外键关系保留；相关复合索引仍远低于MySQL索引长度上限。升级仅针对隔离3308测试库与本项目Docker库。应用运行账号仍无DDL；部署迁移目标/历史白名单从8同步升到9，保留旧迁移校验值。

MySQL DDL不能保证多语句整体原子回滚。先在隔离测试库升级并验证旧数据不变，升级前保留开发库/图片/密钥备份。失败即停，不自动repair/clean，不删除卷。回退保留扩容后的字段并回退兼容代码，不缩列截断已产生的33字符记录。

验收：完整账户关联新证据复审链路（申请→双方成功通知→48/24小时回应→独立结论）通过；全部回归通过；V1–V8哈希保持不变。

实际结果：保留V1–V8与32字符字段，REEXAMINATION作为两类复审的共同线类型。以两张复审表的唯一匹配定位，业务锁后再次校验，0/多匹配拒绝；40字符的治理期限/结果表保留明确子类型。32项真库专项测试全部通过，含完整账户关联复审和双方回应，不新增V9。
