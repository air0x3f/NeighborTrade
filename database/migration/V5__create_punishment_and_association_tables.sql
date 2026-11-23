-- =============================================================================
-- NeighborTrade 数据库迁移 V5
-- 主题：处罚、永久限制双人复核、账户关联案件
--
-- 重要说明：
-- 1. 永久限制必须经过“提议人 + 独立复核人”两名不同管理员。本迁移用
--    punishment_approvals 的 CHECK 保证两个字段不是同一人，但“复核人是否
--    真正独立”“永久限制是否已有 APPROVED 记录”仍必须由后端事务校验。
-- 2. 处罚状态变化只追加 punishment_action_logs，不删除或覆盖历史。
-- 3. 永久处罚初次审批（punishment_approvals）与处罚暂停审批
--    （punishment_suspension_requests）是两条独立流程，不能混用。
-- 4. 暂停必须由申请人之外的独立管理员批准；数据库保证批准人不同于
--    申请人，也不同于原处罚决定人快照。其余独立性由应用层保证。
-- 5. 账户关联不能仅凭相同 IP/设备直接认定；相关证据写入 evidences，
--    调查结论和依据写入 account_association_cases。
-- 6. evidences.account_association_case_id 的外键在本文件末尾补充，
--    因为 evidences 先于账户关联表创建。
-- =============================================================================

SET NAMES utf8mb4 COLLATE utf8mb4_0900_ai_ci;

CREATE TABLE punishments (
    id BIGINT UNSIGNED NOT NULL COMMENT '处罚 ID，由应用层生成',
    user_id BIGINT UNSIGNED NOT NULL COMMENT '被处罚用户 ID',
    punishment_type VARCHAR(32) NOT NULL COMMENT '处罚类型',
    reason VARCHAR(1000) NOT NULL COMMENT '处罚原因',
    scope_code VARCHAR(24) NOT NULL COMMENT '执行范围代码',
    scope_detail VARCHAR(500) NULL COMMENT '执行范围补充说明',
    is_permanent TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否永久限制',
    status VARCHAR(24) NOT NULL DEFAULT 'PROPOSED' COMMENT '处罚状态',
    start_at DATETIME(3) NOT NULL COMMENT '生效时间（UTC）',
    end_at DATETIME(3) NULL COMMENT '临时处罚结束时间；永久限制必须为 NULL',
    source_decision_id BIGINT UNSIGNED NULL COMMENT '关联的纠纷处理决定 ID',
    created_by BIGINT UNSIGNED NOT NULL COMMENT '创建处罚记录的管理员 ID',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间（UTC）',
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
        ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间（UTC）',
    PRIMARY KEY (id),
    KEY idx_punishments_user_status (user_id, status),
    KEY idx_punishments_type_status (punishment_type, status),
    KEY idx_punishments_end_at (end_at),
    KEY idx_punishments_source_decision (source_decision_id),
    CONSTRAINT fk_punishments_user
        FOREIGN KEY (user_id) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_punishments_source_decision
        FOREIGN KEY (source_decision_id) REFERENCES case_decisions (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_punishments_created_by
        FOREIGN KEY (created_by) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_punishments_type
        CHECK (punishment_type IN (
            'WARNING',
            'FEATURE_RESTRICTION',
            'TEMPORARY_SUSPENSION',
            'PERMANENT_BAN',
            'CONTENT_REMOVAL'
        )),
    CONSTRAINT chk_punishments_scope
        CHECK (scope_code IN ('ACCOUNT', 'LOGIN', 'LISTING', 'TRADING', 'COMMUNICATION', 'ALL')),
    CONSTRAINT chk_punishments_status
        CHECK (status IN ('PROPOSED', 'PENDING_APPROVAL', 'ACTIVE', 'PAUSED', 'EXPIRED', 'REVOKED', 'REJECTED')),
    CONSTRAINT chk_punishments_is_permanent
        CHECK (is_permanent IN (0, 1)),
    CONSTRAINT chk_punishments_duration
        CHECK (
            (is_permanent = 1 AND end_at IS NULL)
            OR
            (is_permanent = 0 AND end_at IS NOT NULL AND end_at > start_at)
        ),
    CONSTRAINT chk_punishments_type_duration
        CHECK (
            (punishment_type <> 'PERMANENT_BAN' OR is_permanent = 1)
            AND (punishment_type <> 'TEMPORARY_SUSPENSION' OR is_permanent = 0)
        ),
    CONSTRAINT chk_punishments_id_positive
        CHECK (id > 0)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='处罚主表；永久限制不能设置到期时间，到期恢复由任务和业务层执行';

CREATE TABLE punishment_approvals (
    id BIGINT UNSIGNED NOT NULL COMMENT '复核记录 ID，由应用层生成',
    punishment_id BIGINT UNSIGNED NOT NULL COMMENT '处罚 ID；每个处罚一条复核记录',
    proposed_by BIGINT UNSIGNED NOT NULL COMMENT '提议管理员 ID',
    proposed_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '提议时间（UTC）',
    proposal_basis TEXT NOT NULL COMMENT '提议依据',
    reviewed_by BIGINT UNSIGNED NULL COMMENT '独立复核管理员 ID',
    reviewed_at DATETIME(3) NULL COMMENT '复核时间（UTC）',
    review_basis TEXT NULL COMMENT '复核依据',
    review_decision VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT '复核结论',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间（UTC）',
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
        ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间（UTC）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_punishment_approvals_punishment (punishment_id),
    KEY idx_punishment_approvals_proposer (proposed_by),
    KEY idx_punishment_approvals_reviewer (reviewed_by, reviewed_at),
    CONSTRAINT fk_punishment_approvals_punishment
        FOREIGN KEY (punishment_id) REFERENCES punishments (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_punishment_approvals_proposer
        FOREIGN KEY (proposed_by) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_punishment_approvals_reviewer
        FOREIGN KEY (reviewed_by) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_punishment_approvals_decision
        CHECK (review_decision IN ('PENDING', 'APPROVED', 'REJECTED')),
    CONSTRAINT chk_punishment_approvals_distinct_admins
        CHECK (reviewed_by IS NULL OR reviewed_by <> proposed_by),
    CONSTRAINT chk_punishment_approvals_review_consistency
        CHECK (
            (review_decision = 'PENDING'
                AND reviewed_by IS NULL AND reviewed_at IS NULL AND review_basis IS NULL)
            OR
            (review_decision IN ('APPROVED', 'REJECTED')
                AND reviewed_by IS NOT NULL AND reviewed_at IS NOT NULL AND review_basis IS NOT NULL)
        ),
    CONSTRAINT chk_punishment_approvals_review_time
        CHECK (reviewed_at IS NULL OR reviewed_at >= proposed_at),
    CONSTRAINT chk_punishment_approvals_id_positive
        CHECK (id > 0)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='永久限制双人复核；数据库保证提议人与复核人不同，独立性由应用层保证';

CREATE TABLE punishment_suspension_requests (
    id BIGINT UNSIGNED NOT NULL COMMENT '处罚暂停申请 ID，由应用层生成',
    punishment_id BIGINT UNSIGNED NOT NULL COMMENT '被暂停的处罚 ID',
    punishment_decider_id BIGINT UNSIGNED NOT NULL COMMENT '原处罚决定人快照；应用必须等于 punishments.created_by',
    requested_by BIGINT UNSIGNED NOT NULL COMMENT '暂停申请人管理员 ID',
    requested_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '申请时间（UTC）',
    request_reason TEXT NOT NULL COMMENT '暂停申请理由',
    scope_codes JSON NOT NULL COMMENT '本次暂停解除的功能范围代码数组，至少一个；不得包含 ALL',
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT '暂停申请/执行状态',
    reviewed_by BIGINT UNSIGNED NULL COMMENT '独立审批管理员 ID',
    reviewed_at DATETIME(3) NULL COMMENT '审批时间（UTC）',
    review_reason TEXT NULL COMMENT '批准或拒绝理由',
    approved_start_at DATETIME(3) NULL COMMENT '批准的暂停开始时间（UTC）',
    approved_end_at DATETIME(3) NULL COMMENT '批准的暂停结束时间（UTC）',
    actual_started_at DATETIME(3) NULL COMMENT '实际开始暂停时间（UTC）',
    actual_ended_at DATETIME(3) NULL COMMENT '实际结束暂停时间（UTC）',
    end_reason VARCHAR(500) NULL COMMENT '结束原因，如到期、提前恢复、处罚撤销',
    open_punishment_id BIGINT UNSIGNED
        GENERATED ALWAYS AS (
            CASE WHEN status IN ('PENDING', 'APPROVED', 'ACTIVE') THEN punishment_id ELSE NULL END
        ) STORED
        COMMENT '生成列：同一处罚同一时刻最多一条未结束的暂停申请',
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
        ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间（UTC）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_punishment_suspension_id_punishment (id, punishment_id),
    UNIQUE KEY uk_punishment_suspension_open (open_punishment_id),
    KEY idx_punishment_suspension_punishment (punishment_id, status, requested_at),
    KEY idx_punishment_suspension_requester (requested_by, requested_at),
    KEY idx_punishment_suspension_reviewer (reviewed_by, reviewed_at),
    KEY idx_punishment_suspension_due (status, approved_end_at),
    CONSTRAINT fk_punishment_suspension_punishment
        FOREIGN KEY (punishment_id) REFERENCES punishments (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_punishment_suspension_decider
        FOREIGN KEY (punishment_decider_id) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_punishment_suspension_requester
        FOREIGN KEY (requested_by) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_punishment_suspension_reviewer
        FOREIGN KEY (reviewed_by) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_punishment_suspension_status
        CHECK (status IN ('PENDING', 'APPROVED', 'ACTIVE', 'REJECTED', 'COMPLETED', 'EXPIRED', 'CANCELLED')),
    CONSTRAINT chk_punishment_suspension_scope
        CHECK (
            JSON_TYPE(scope_codes) = 'ARRAY'
            AND JSON_LENGTH(scope_codes) > 0
            AND JSON_CONTAINS(scope_codes, '"ALL"') = 0
        ),
    CONSTRAINT chk_punishment_suspension_distinct_reviewer
        CHECK (
            reviewed_by IS NULL
            OR (reviewed_by <> requested_by AND reviewed_by <> punishment_decider_id)
        ),
    CONSTRAINT chk_punishment_suspension_duration
        CHECK (approved_start_at IS NULL OR approved_end_at IS NULL OR approved_end_at > approved_start_at),
    CONSTRAINT chk_punishment_suspension_actual_duration
        CHECK (actual_started_at IS NULL OR actual_ended_at IS NULL OR actual_ended_at >= actual_started_at),
    CONSTRAINT chk_punishment_suspension_actual_start
        CHECK (actual_started_at IS NULL OR approved_start_at IS NULL OR actual_started_at >= approved_start_at),
    CONSTRAINT chk_punishment_suspension_state
        CHECK (
            (status = 'PENDING'
                AND reviewed_by IS NULL AND reviewed_at IS NULL AND review_reason IS NULL
                AND approved_start_at IS NULL AND approved_end_at IS NULL
                AND actual_started_at IS NULL AND actual_ended_at IS NULL
                AND end_reason IS NULL)
            OR
            (status = 'APPROVED'
                AND reviewed_by IS NOT NULL AND reviewed_at IS NOT NULL AND review_reason IS NOT NULL
                AND approved_start_at IS NOT NULL AND approved_end_at IS NOT NULL
                AND actual_started_at IS NULL AND actual_ended_at IS NULL
                AND end_reason IS NULL)
            OR
            (status = 'ACTIVE'
                AND reviewed_by IS NOT NULL AND reviewed_at IS NOT NULL AND review_reason IS NOT NULL
                AND approved_start_at IS NOT NULL AND approved_end_at IS NOT NULL
                AND actual_started_at IS NOT NULL AND actual_ended_at IS NULL
                AND end_reason IS NULL)
            OR
            (status IN ('COMPLETED', 'EXPIRED')
                AND reviewed_by IS NOT NULL AND reviewed_at IS NOT NULL AND review_reason IS NOT NULL
                AND approved_start_at IS NOT NULL AND approved_end_at IS NOT NULL
                AND actual_started_at IS NOT NULL AND actual_ended_at IS NOT NULL
                AND end_reason IS NOT NULL)
            OR
            (status = 'REJECTED'
                AND reviewed_by IS NOT NULL AND reviewed_at IS NOT NULL AND review_reason IS NOT NULL
                AND approved_start_at IS NULL AND approved_end_at IS NULL
                AND actual_started_at IS NULL AND actual_ended_at IS NULL
                AND end_reason IS NULL)
            OR
            (status = 'CANCELLED'
                AND approved_start_at IS NULL AND approved_end_at IS NULL
                AND actual_started_at IS NULL AND actual_ended_at IS NULL
                AND end_reason IS NOT NULL)
        ),
    CONSTRAINT chk_punishment_suspension_id_positive
        CHECK (id > 0)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='处罚暂停独立审批；批准人不得是申请人或原处罚决定人，历史记录永久保留';

CREATE TABLE punishment_action_logs (
    id BIGINT UNSIGNED NOT NULL COMMENT '处罚操作日志 ID，由应用层生成',
    punishment_id BIGINT UNSIGNED NOT NULL COMMENT '处罚 ID',
    suspension_request_id BIGINT UNSIGNED NULL COMMENT '关联的处罚暂停申请 ID；非暂停操作为空',
    action_type VARCHAR(32) NOT NULL COMMENT '操作类型',
    actor_type VARCHAR(16) NOT NULL COMMENT '操作者类型',
    actor_id BIGINT UNSIGNED NULL COMMENT '操作管理员 ID；SYSTEM 操作可为空',
    reason VARCHAR(1000) NULL COMMENT '操作原因',
    previous_status VARCHAR(24) NULL COMMENT '变更前状态',
    new_status VARCHAR(24) NULL COMMENT '变更后状态',
    previous_end_at DATETIME(3) NULL COMMENT '变更前结束时间',
    new_end_at DATETIME(3) NULL COMMENT '变更后结束时间',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '操作时间（UTC）',
    PRIMARY KEY (id),
    KEY idx_punishment_action_logs_punishment (punishment_id, created_at),
    KEY idx_punishment_action_logs_suspension (suspension_request_id, created_at),
    KEY idx_punishment_action_logs_suspension_punishment (suspension_request_id, punishment_id),
    KEY idx_punishment_action_logs_actor (actor_id, created_at),
    CONSTRAINT fk_punishment_action_logs_punishment
        FOREIGN KEY (punishment_id) REFERENCES punishments (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_punishment_action_logs_suspension
        FOREIGN KEY (suspension_request_id, punishment_id)
        REFERENCES punishment_suspension_requests (id, punishment_id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_punishment_action_logs_actor
        FOREIGN KEY (actor_id) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_punishment_action_logs_action
        CHECK (action_type IN (
            'PROPOSED',
            'REVIEWED',
            'APPROVED',
            'REJECTED',
            'ACTIVATED',
            'PAUSED',
            'RESUMED',
            'EXTENDED',
            'REVOKED',
            'EXPIRED',
            'SUSPENSION_REQUESTED',
            'SUSPENSION_APPROVED',
            'SUSPENSION_REJECTED',
            'SUSPENSION_STARTED',
            'SUSPENSION_ENDED',
            'SUSPENSION_EXPIRED',
            'SUSPENSION_CANCELLED'
        )),
    CONSTRAINT chk_punishment_action_logs_suspension_link
        CHECK (
            action_type NOT IN (
                'SUSPENSION_REQUESTED',
                'SUSPENSION_APPROVED',
                'SUSPENSION_REJECTED',
                'SUSPENSION_STARTED',
                'SUSPENSION_ENDED',
                'SUSPENSION_EXPIRED',
                'SUSPENSION_CANCELLED'
            )
            OR suspension_request_id IS NOT NULL
        ),
    CONSTRAINT chk_punishment_action_logs_actor_type
        CHECK (actor_type IN ('ADMIN', 'SYSTEM')),
    CONSTRAINT chk_punishment_action_logs_actor
        CHECK (actor_type = 'SYSTEM' OR actor_id IS NOT NULL),
    CONSTRAINT chk_punishment_action_logs_id_positive
        CHECK (id > 0)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='处罚操作历史；追加写入，不更新或删除';

CREATE TABLE account_association_cases (
    id BIGINT UNSIGNED NOT NULL COMMENT '账户关联案件 ID，由应用层生成',
    case_no VARCHAR(32) NOT NULL COMMENT '对外案件编号',
    primary_user_id BIGINT UNSIGNED NOT NULL COMMENT '原账户用户 ID',
    suspected_user_id BIGINT UNSIGNED NOT NULL COMMENT '疑似关联账户用户 ID',
    status VARCHAR(24) NOT NULL DEFAULT 'OPEN' COMMENT '案件状态',
    allegation_reason TEXT NOT NULL COMMENT '关联线索与指控说明',
    evidence_summary TEXT NULL COMMENT '证据摘要',
    investigation_conclusion TEXT NULL COMMENT '调查结论与依据',
    opened_by BIGINT UNSIGNED NOT NULL COMMENT '立案管理员 ID',
    assigned_to BIGINT UNSIGNED NULL COMMENT '调查负责人 ID',
    decided_by BIGINT UNSIGNED NULL COMMENT '结论确认管理员 ID',
    opened_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '立案时间（UTC）',
    closed_at DATETIME(3) NULL COMMENT '结案时间（UTC）',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间（UTC）',
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
        ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间（UTC）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_account_association_cases_case_no (case_no),
    KEY idx_account_association_cases_primary (primary_user_id, status),
    KEY idx_account_association_cases_suspected (suspected_user_id, status),
    KEY idx_account_association_cases_assignee (assigned_to, status),
    CONSTRAINT fk_account_association_cases_primary
        FOREIGN KEY (primary_user_id) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_account_association_cases_suspected
        FOREIGN KEY (suspected_user_id) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_account_association_cases_opened_by
        FOREIGN KEY (opened_by) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_account_association_cases_assigned_to
        FOREIGN KEY (assigned_to) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_account_association_cases_decided_by
        FOREIGN KEY (decided_by) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_account_association_cases_distinct_users
        CHECK (primary_user_id <> suspected_user_id),
    CONSTRAINT chk_account_association_cases_status
        CHECK (status IN ('OPEN', 'INVESTIGATING', 'CONFIRMED', 'DISMISSED', 'CLOSED')),
    CONSTRAINT chk_account_association_cases_closed
        CHECK (status <> 'CLOSED' OR closed_at IS NOT NULL),
    CONSTRAINT chk_account_association_cases_closed_time
        CHECK (closed_at IS NULL OR closed_at >= opened_at),
    CONSTRAINT chk_account_association_cases_id_positive
        CHECK (id > 0)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='账户关联调查案件；相同 IP/设备只是线索，不能单独作为认定依据';

CREATE TABLE account_association_appeals (
    id BIGINT UNSIGNED NOT NULL COMMENT '账户关联申诉 ID，由应用层生成',
    appeal_no VARCHAR(32) NOT NULL COMMENT '对外申诉编号',
    association_case_id BIGINT UNSIGNED NOT NULL COMMENT '账户关联案件 ID',
    appellant_id BIGINT UNSIGNED NOT NULL COMMENT '申诉人用户 ID',
    reason TEXT NOT NULL COMMENT '申诉理由',
    status VARCHAR(20) NOT NULL DEFAULT 'SUBMITTED' COMMENT '申诉状态',
    submitted_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '提交时间（UTC）',
    reviewed_by BIGINT UNSIGNED NULL COMMENT '处理申诉的管理员 ID',
    reviewed_at DATETIME(3) NULL COMMENT '处理时间（UTC）',
    review_note TEXT NULL COMMENT '处理说明',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间（UTC）',
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
        ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间（UTC）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_account_association_appeals_no (appeal_no),
    UNIQUE KEY uk_account_association_appeals_party (association_case_id, appellant_id),
    KEY idx_account_association_appeals_status (status, submitted_at),
    KEY idx_account_association_appeals_reviewer (reviewed_by, reviewed_at),
    CONSTRAINT fk_account_association_appeals_case
        FOREIGN KEY (association_case_id) REFERENCES account_association_cases (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_account_association_appeals_appellant
        FOREIGN KEY (appellant_id) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_account_association_appeals_reviewer
        FOREIGN KEY (reviewed_by) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_account_association_appeals_status
        CHECK (status IN ('SUBMITTED', 'UNDER_REVIEW', 'ACCEPTED', 'REJECTED', 'WITHDRAWN')),
    CONSTRAINT chk_account_association_appeals_review
        CHECK (
            (status IN ('SUBMITTED', 'UNDER_REVIEW', 'WITHDRAWN')
                AND reviewed_by IS NULL AND reviewed_at IS NULL)
            OR
            (status IN ('ACCEPTED', 'REJECTED')
                AND reviewed_by IS NOT NULL AND reviewed_at IS NOT NULL)
        ),
    CONSTRAINT chk_account_association_appeals_reviewer_distinct
        CHECK (reviewed_by IS NULL OR reviewed_by <> appellant_id),
    CONSTRAINT chk_account_association_appeals_id_positive
        CHECK (id > 0)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='账户关联申诉；与普通交易纠纷申诉分开建模';

CREATE TABLE account_association_reexaminations (
    id BIGINT UNSIGNED NOT NULL COMMENT '账户关联重新审查 ID，由应用层生成',
    appeal_id BIGINT UNSIGNED NOT NULL COMMENT '原账户关联申诉 ID；同一申诉允许多轮',
    association_case_id BIGINT UNSIGNED NOT NULL COMMENT '原账户关联案件 ID',
    reexamination_round SMALLINT UNSIGNED NOT NULL COMMENT '重新审查轮次，从 1 开始',
    applicant_id BIGINT UNSIGNED NOT NULL COMMENT '重新审查申请人 ID',
    applied_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '申请时间（UTC）',
    application_reason TEXT NOT NULL COMMENT '申请理由',
    new_evidence_summary TEXT NOT NULL COMMENT '此前未提交、未审查的重要新证据摘要',
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT '申请/审查状态',
    reviewer_id BIGINT UNSIGNED NULL COMMENT '审核人员 ID；待受理时为空',
    review_result VARCHAR(20) NULL COMMENT '审查结论',
    review_basis TEXT NULL COMMENT '审核理由',
    result_summary TEXT NULL COMMENT '处理结果说明',
    started_at DATETIME(3) NULL COMMENT '受理并开始审查时间（UTC）',
    completed_at DATETIME(3) NULL COMMENT '申请/审查完成时间（UTC）',
    open_appeal_id BIGINT UNSIGNED
        GENERATED ALWAYS AS (
            CASE WHEN status IN ('PENDING', 'IN_PROGRESS') THEN appeal_id ELSE NULL END
        ) STORED
        COMMENT '生成列：同一账户关联申诉最多一条正在处理的重新审查',
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
        ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间（UTC）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_account_association_reexam_round (appeal_id, reexamination_round),
    UNIQUE KEY uk_account_association_reexam_open (open_appeal_id),
    KEY idx_account_association_reexam_case (association_case_id),
    KEY idx_account_association_reexam_applicant (applicant_id, applied_at),
    KEY idx_account_association_reexam_reviewer (reviewer_id, started_at),
    KEY idx_account_association_reexam_status (status, applied_at),
    CONSTRAINT fk_account_association_reexam_appeal
        FOREIGN KEY (appeal_id) REFERENCES account_association_appeals (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_account_association_reexam_case
        FOREIGN KEY (association_case_id) REFERENCES account_association_cases (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_account_association_reexam_applicant
        FOREIGN KEY (applicant_id) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_account_association_reexam_reviewer
        FOREIGN KEY (reviewer_id) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_account_association_reexam_round
        CHECK (reexamination_round >= 1),
    CONSTRAINT chk_account_association_reexam_status
        CHECK (status IN ('PENDING', 'IN_PROGRESS', 'COMPLETED', 'REJECTED', 'CANCELLED')),
    CONSTRAINT chk_account_association_reexam_result
        CHECK (review_result IS NULL OR review_result IN ('UPHOLD', 'OVERTURN', 'PARTIAL_OVERTURN')),
    CONSTRAINT chk_account_association_reexam_new_evidence
        CHECK (CHAR_LENGTH(new_evidence_summary) > 0),
    CONSTRAINT chk_account_association_reexam_reviewer_distinct
        CHECK (reviewer_id IS NULL OR reviewer_id <> applicant_id),
    CONSTRAINT chk_account_association_reexam_state
        CHECK (
            (status = 'PENDING'
                AND reviewer_id IS NULL
                AND started_at IS NULL
                AND completed_at IS NULL
                AND review_basis IS NULL
                AND review_result IS NULL
                AND result_summary IS NULL)
            OR
            (status = 'IN_PROGRESS'
                AND reviewer_id IS NOT NULL
                AND started_at IS NOT NULL
                AND completed_at IS NULL
                AND review_result IS NULL
                AND result_summary IS NULL)
            OR
            (status = 'COMPLETED'
                AND reviewer_id IS NOT NULL
                AND started_at IS NOT NULL
                AND completed_at IS NOT NULL
                AND review_basis IS NOT NULL
                AND review_result IS NOT NULL
                AND result_summary IS NOT NULL)
            OR
            (status = 'REJECTED'
                AND reviewer_id IS NOT NULL
                AND completed_at IS NOT NULL
                AND review_basis IS NOT NULL
                AND result_summary IS NOT NULL
                AND review_result IS NULL)
            OR
            (status = 'CANCELLED'
                AND completed_at IS NOT NULL
                AND review_result IS NULL)
        ),
    CONSTRAINT chk_account_association_reexam_started_time
        CHECK (started_at IS NULL OR started_at >= applied_at),
    CONSTRAINT chk_account_association_reexam_completed_time
        CHECK (completed_at IS NULL OR completed_at >= applied_at),
    CONSTRAINT chk_account_association_reexam_order
        CHECK (completed_at IS NULL OR started_at IS NULL OR completed_at >= started_at),
    CONSTRAINT chk_account_association_reexam_id_positive
        CHECK (id > 0)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='账户关联重新审查；同一申诉可多轮，同一时刻最多一条处理中记录';

-- evidences 在 V4 中先创建，账户关联案件外键在此补充。
ALTER TABLE evidences
    ADD CONSTRAINT fk_evidences_account_association_case
        FOREIGN KEY (account_association_case_id) REFERENCES account_association_cases (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT;