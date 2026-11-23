-- Proposal only: not yet in a Flyway migration directory.
ALTER TABLE evidence_links MODIFY COLUMN target_type VARCHAR(40) NOT NULL COMMENT '关联目标类型；容纳33字符账户关联复审类型';
ALTER TABLE notifications MODIFY COLUMN business_type VARCHAR(40) NOT NULL COMMENT '业务类型';
ALTER TABLE scheduled_tasks MODIFY COLUMN business_type VARCHAR(40) NOT NULL COMMENT '关联业务类型';
ALTER TABLE audit_logs MODIFY COLUMN business_type VARCHAR(40) NOT NULL COMMENT '关联业务类型';
