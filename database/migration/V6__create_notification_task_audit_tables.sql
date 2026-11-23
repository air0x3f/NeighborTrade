-- =============================================================================
-- NeighborTrade 数据库迁移 V6
-- 主题：站内通知、通知投递尝试、案件期限、定时任务、操作审计
--
-- 关键设计：
-- 1. 取消申请的 48 小时期限以 notifications.sent_at 为唯一交付事实。
--    notifications.successful_notification_id 仅在 SENT 且 sent_at 非空时有值；
--    cancellation_requests.notice_notification_id 和
--    case_deadlines.start_notification_id 都引用该生成列，因此 PENDING/FAILED
--    通知无法作为期限起算依据。
--    case_deadlines 用 CHECK 保证 deadline_at 恰好等于 started_at + 48 小时；
--    started_at 必须等于 notifications.sent_at，无法用普通外键表达，
--    由后端事务保证。
-- 2. scheduled_tasks.idempotency_key 唯一，配合租约字段避免重复执行。
-- 3. audit_logs 只追加，不更新、不删除。
-- 4. business_type + business_id 为多态关联，数据库无法建普通外键；
--    允许值由 CHECK 限定，存在性、归属和权限由应用服务校验。
-- =============================================================================

SET NAMES utf8mb4 COLLATE utf8mb4_0900_ai_ci;

CREATE TABLE notifications (
    id BIGINT UNSIGNED NOT NULL COMMENT '通知 ID，由应用层生成',
    recipient_id BIGINT UNSIGNED NOT NULL COMMENT '接收用户 ID',
    business_type VARCHAR(32) NOT NULL COMMENT '业务类型',
    business_id BIGINT UNSIGNED NULL COMMENT '业务对象 ID；SYSTEM 类型可为空',
    notification_type VARCHAR(64) NOT NULL COMMENT '通知事件类型',
    title VARCHAR(200) NOT NULL COMMENT '通知标题',
    content TEXT NOT NULL COMMENT '通知正文',
    delivery_status VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT '发送状态',
    sent_at DATETIME(3) NULL COMMENT '发送成功时间（UTC）',
    read_at DATETIME(3) NULL COMMENT '阅读时间（UTC）',
    dedupe_key VARCHAR(160) NULL COMMENT '幂等键；同一业务事件不重复通知',
    successful_notification_id BIGINT UNSIGNED
        GENERATED ALWAYS AS (
            CASE WHEN delivery_status = 'SENT' AND sent_at IS NOT NULL THEN id ELSE NULL END
        ) STORED
        COMMENT '生成列：仅成功通知有值；供期限/取消申请外键引用',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间（UTC）',
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
        ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间（UTC）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_notifications_dedupe (dedupe_key),
    UNIQUE KEY uk_notifications_successful (successful_notification_id),
    KEY idx_notifications_recipient_read (recipient_id, read_at, created_at),
    KEY idx_notifications_recipient_status (recipient_id, delivery_status, created_at),
    KEY idx_notifications_business (business_type, business_id),
    CONSTRAINT fk_notifications_recipient
        FOREIGN KEY (recipient_id) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_notifications_business_type
        CHECK (business_type IN (
            'USER',
            'ROLE',
            'CATEGORY',
            'PRODUCT',
            'RESERVATION',
            'CANCELLATION_REQUEST',
            'TRADE_ARRANGEMENT',
            'REVIEW',
            'DISPUTE_CASE',
            'EVIDENCE',
            'CASE_DECISION',
            'APPEAL',
            'PUNISHMENT',
            'ACCOUNT_ASSOCIATION_CASE',
            'ACCOUNT_ASSOCIATION_APPEAL',
            'NOTIFICATION',
            'SYSTEM'
        )),
    CONSTRAINT chk_notifications_business_id
        CHECK (
            (business_type = 'SYSTEM' AND business_id IS NULL)
            OR
            (business_type <> 'SYSTEM' AND business_id IS NOT NULL)
        ),
    CONSTRAINT chk_notifications_delivery_status
        CHECK (delivery_status IN ('PENDING', 'SENT', 'FAILED')),
    CONSTRAINT chk_notifications_sent_at
        CHECK (
            (delivery_status = 'SENT' AND sent_at IS NOT NULL)
            OR (delivery_status <> 'SENT' AND sent_at IS NULL)
        ),
    CONSTRAINT chk_notifications_read_at
        CHECK (read_at IS NULL OR sent_at IS NOT NULL),
    CONSTRAINT chk_notifications_id_positive
        CHECK (id > 0)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='站内通知；dedupe_key 唯一以支持幂等发送';

-- cancellation_requests 在 V3 创建，notifications 在 V6 创建，故此处补外键。
ALTER TABLE cancellation_requests
    ADD CONSTRAINT fk_cancellation_requests_notice_notification
        FOREIGN KEY (notice_notification_id) REFERENCES notifications (successful_notification_id)
        ON DELETE RESTRICT ON UPDATE RESTRICT;

CREATE TABLE notification_delivery_attempts (
    id BIGINT UNSIGNED NOT NULL COMMENT '投递尝试 ID，由应用层生成',
    notification_id BIGINT UNSIGNED NOT NULL COMMENT '通知 ID',
    attempt_no SMALLINT UNSIGNED NOT NULL COMMENT '同一通知的第几次尝试，从 1 开始',
    channel VARCHAR(20) NOT NULL COMMENT '投递渠道',
    status VARCHAR(20) NOT NULL COMMENT '尝试结果',
    attempted_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '尝试时间（UTC）',
    error_code VARCHAR(64) NULL COMMENT '失败错误码',
    error_message VARCHAR(1000) NULL COMMENT '失败原因',
    provider_message_id VARCHAR(128) NULL COMMENT '外部渠道消息 ID（如有）',
    next_retry_at DATETIME(3) NULL COMMENT '下一次重试时间（UTC）',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间（UTC）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_notification_attempts_no (notification_id, attempt_no),
    KEY idx_notification_attempts_status (status, next_retry_at),
    KEY idx_notification_attempts_notification (notification_id, attempted_at),
    CONSTRAINT fk_notification_attempts_notification
        FOREIGN KEY (notification_id) REFERENCES notifications (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_notification_attempts_no
        CHECK (attempt_no >= 1),
    CONSTRAINT chk_notification_attempts_channel
        CHECK (channel IN ('IN_APP', 'EMAIL', 'SMS')),
    CONSTRAINT chk_notification_attempts_status
        CHECK (status IN ('SUCCESS', 'FAILED')),
    CONSTRAINT chk_notification_attempts_id_positive
        CHECK (id > 0)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='通知发送尝试、失败原因和重试信息';

CREATE TABLE case_deadlines (
    id BIGINT UNSIGNED NOT NULL COMMENT '案件期限 ID，由应用层生成',
    case_type VARCHAR(32) NOT NULL COMMENT '业务案件类型',
    case_id BIGINT UNSIGNED NOT NULL COMMENT '业务案件 ID',
    deadline_type VARCHAR(32) NOT NULL COMMENT '期限类型',
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT '期限处理状态',
    started_at DATETIME(3) NOT NULL COMMENT '期限起算时间（UTC）',
    deadline_at DATETIME(3) NOT NULL COMMENT '截止时间（UTC）',
    start_notification_id BIGINT UNSIGNED NULL COMMENT '作为起算依据的成功通知 ID',
    completed_at DATETIME(3) NULL COMMENT '完成或取消时间（UTC）',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间（UTC）',
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
        ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间（UTC）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_case_deadlines_type (case_type, case_id, deadline_type),
    KEY idx_case_deadlines_due (status, deadline_at),
    KEY idx_case_deadlines_case (case_type, case_id),
    KEY idx_case_deadlines_notification (start_notification_id),
    CONSTRAINT fk_case_deadlines_notification
        FOREIGN KEY (start_notification_id) REFERENCES notifications (successful_notification_id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_case_deadlines_case_type
        CHECK (case_type IN (
            'CANCELLATION_REQUEST',
            'DISPUTE_CASE',
            'APPEAL',
            'ACCOUNT_ASSOCIATION_CASE',
            'ACCOUNT_ASSOCIATION_APPEAL'
        )),
    CONSTRAINT chk_case_deadlines_deadline_type
        CHECK (deadline_type IN (
            'CANCELLATION_CONFIRMATION',
            'APPEAL_WINDOW',
            'REEXAMINATION',
            'EVIDENCE_SUBMISSION',
            'OTHER'
        )),
    CONSTRAINT chk_case_deadlines_status
        CHECK (status IN ('PENDING', 'NOTIFIED', 'OVERDUE', 'COMPLETED', 'CANCELLED')),
    CONSTRAINT chk_case_deadlines_time
        CHECK (deadline_at > started_at),
    CONSTRAINT chk_case_deadlines_cancellation
        CHECK (
            deadline_type <> 'CANCELLATION_CONFIRMATION'
            OR (
                start_notification_id IS NOT NULL
                AND deadline_at = DATE_ADD(started_at, INTERVAL 48 HOUR)
            )
        ),
    CONSTRAINT chk_case_deadlines_completed
        CHECK (status <> 'COMPLETED' OR completed_at IS NOT NULL),
    CONSTRAINT chk_case_deadlines_completed_time
        CHECK (completed_at IS NULL OR completed_at >= started_at),
    CONSTRAINT chk_case_deadlines_id_positive
        CHECK (id > 0)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='案件期限；取消确认期限必须由成功通知起算且恰好 48 小时';

CREATE TABLE scheduled_tasks (
    id BIGINT UNSIGNED NOT NULL COMMENT '定时任务 ID，由应用层生成',
    task_type VARCHAR(64) NOT NULL COMMENT '任务类型',
    business_type VARCHAR(32) NOT NULL COMMENT '关联业务类型',
    business_id BIGINT UNSIGNED NULL COMMENT '关联业务对象 ID；SYSTEM 任务可为空',
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT '执行状态',
    scheduled_at DATETIME(3) NOT NULL COMMENT '计划执行时间（UTC）',
    started_at DATETIME(3) NULL COMMENT '开始执行时间（UTC）',
    finished_at DATETIME(3) NULL COMMENT '结束时间（UTC）',
    attempt_count TINYINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '已尝试次数',
    max_attempts TINYINT UNSIGNED NOT NULL DEFAULT 5 COMMENT '最大尝试次数',
    last_error VARCHAR(1000) NULL COMMENT '最近一次错误摘要',
    lease_owner VARCHAR(128) NULL COMMENT '当前租约持有者标识',
    lease_expires_at DATETIME(3) NULL COMMENT '租约到期时间（UTC）',
    idempotency_key VARCHAR(160) NOT NULL COMMENT '幂等键；全局唯一',
    payload JSON NULL COMMENT '任务参数；仅用于确实需要灵活结构的任务',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间（UTC）',
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
        ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间（UTC）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_scheduled_tasks_idempotency (idempotency_key),
    KEY idx_scheduled_tasks_due (status, scheduled_at),
    KEY idx_scheduled_tasks_lease (status, lease_expires_at),
    KEY idx_scheduled_tasks_business (business_type, business_id),
    CONSTRAINT chk_scheduled_tasks_business_type
        CHECK (business_type IN (
            'USER',
            'ROLE',
            'CATEGORY',
            'PRODUCT',
            'RESERVATION',
            'CANCELLATION_REQUEST',
            'TRADE_ARRANGEMENT',
            'REVIEW',
            'DISPUTE_CASE',
            'EVIDENCE',
            'CASE_DECISION',
            'APPEAL',
            'PUNISHMENT',
            'ACCOUNT_ASSOCIATION_CASE',
            'ACCOUNT_ASSOCIATION_APPEAL',
            'NOTIFICATION',
            'SYSTEM'
        )),
    CONSTRAINT chk_scheduled_tasks_business_id
        CHECK (
            (business_type = 'SYSTEM' AND business_id IS NULL)
            OR
            (business_type <> 'SYSTEM' AND business_id IS NOT NULL)
        ),
    CONSTRAINT chk_scheduled_tasks_status
        CHECK (status IN ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED', 'DEAD', 'CANCELLED')),
    CONSTRAINT chk_scheduled_tasks_attempts
        CHECK (max_attempts > 0 AND attempt_count <= max_attempts),
    CONSTRAINT chk_scheduled_tasks_lease
        CHECK (
            status <> 'RUNNING'
            OR (lease_owner IS NOT NULL AND lease_expires_at IS NOT NULL)
        ),
    CONSTRAINT chk_scheduled_tasks_finished
        CHECK (
            status NOT IN ('SUCCEEDED', 'DEAD', 'CANCELLED')
            OR finished_at IS NOT NULL
        ),
    CONSTRAINT chk_scheduled_tasks_id_positive
        CHECK (id > 0)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='待执行/重试任务；幂等键唯一，租约防止多实例重复执行';

CREATE TABLE audit_logs (
    id BIGINT UNSIGNED NOT NULL COMMENT '审计日志 ID，由应用层生成',
    actor_type VARCHAR(16) NOT NULL COMMENT '操作者类型',
    actor_id BIGINT UNSIGNED NULL COMMENT '操作者用户 ID；SYSTEM 可为空',
    action_type VARCHAR(64) NOT NULL COMMENT '操作类型',
    business_type VARCHAR(32) NOT NULL COMMENT '业务类型',
    business_id BIGINT UNSIGNED NULL COMMENT '业务对象 ID；SYSTEM 可为空',
    summary VARCHAR(2000) NOT NULL COMMENT '操作摘要，不保存密码等敏感信息',
    request_id VARCHAR(64) NULL COMMENT '请求追踪 ID',
    ip_address VARCHAR(45) NULL COMMENT 'IPv4/IPv6 地址',
    user_agent VARCHAR(512) NULL COMMENT '客户端标识',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '操作时间（UTC）',
    PRIMARY KEY (id),
    KEY idx_audit_logs_actor (actor_id, created_at),
    KEY idx_audit_logs_business (business_type, business_id, created_at),
    KEY idx_audit_logs_action (action_type, created_at),
    KEY idx_audit_logs_created (created_at),
    CONSTRAINT fk_audit_logs_actor
        FOREIGN KEY (actor_id) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_audit_logs_actor_type
        CHECK (actor_type IN ('USER', 'ADMIN', 'SYSTEM')),
    CONSTRAINT chk_audit_logs_actor
        CHECK (actor_type = 'SYSTEM' OR actor_id IS NOT NULL),
    CONSTRAINT chk_audit_logs_business_type
        CHECK (business_type IN (
            'USER',
            'ROLE',
            'CATEGORY',
            'PRODUCT',
            'RESERVATION',
            'CANCELLATION_REQUEST',
            'TRADE_ARRANGEMENT',
            'REVIEW',
            'DISPUTE_CASE',
            'EVIDENCE',
            'CASE_DECISION',
            'APPEAL',
            'PUNISHMENT',
            'ACCOUNT_ASSOCIATION_CASE',
            'ACCOUNT_ASSOCIATION_APPEAL',
            'NOTIFICATION',
            'SYSTEM'
        )),
    CONSTRAINT chk_audit_logs_business_id
        CHECK (
            (business_type = 'SYSTEM' AND business_id IS NULL)
            OR
            (business_type <> 'SYSTEM' AND business_id IS NOT NULL)
        ),
    CONSTRAINT chk_audit_logs_id_positive
        CHECK (id > 0)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='重要操作审计；追加写入，不更新、不删除';