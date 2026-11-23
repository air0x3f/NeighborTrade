-- =============================================================================
-- NeighborTrade 数据库迁移 V4
-- 主题：双向评价、纠纷、证据、处理决定、申诉、重新审查
--
-- 关键设计：
-- 1. 一条预约中，每个评价人最多评价一次（UNIQUE reservation_id + reviewer_id）。
-- 2. 纠纷双方的责任分别记录，case_decisions 按 subject_role + decision_round 唯一。
-- 3. 证据归属普通纠纷或账户关联案件，二者必须且只能填写一个（XOR CHECK）。
--    account_association_case_id 的外键在 V5 创建账户关联表后再补充。
-- 4. evidence_links.target_type/target_id 是多态关联，数据库无法建立目标外键，
--    必须由应用服务校验目标存在性、归属和操作权限。
-- =============================================================================

SET NAMES utf8mb4 COLLATE utf8mb4_0900_ai_ci;

CREATE TABLE reviews (
    id BIGINT UNSIGNED NOT NULL COMMENT '评价 ID，由应用层生成',
    reservation_id BIGINT UNSIGNED NOT NULL COMMENT '已完成预约 ID',
    reviewer_id BIGINT UNSIGNED NOT NULL COMMENT '评价人用户 ID',
    reviewee_id BIGINT UNSIGNED NOT NULL COMMENT '被评价人用户 ID',
    rating TINYINT UNSIGNED NOT NULL COMMENT '评分 1-5',
    content VARCHAR(2000) NULL COMMENT '评价内容',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间（UTC）',
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
        ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间（UTC）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_reviews_reservation_reviewer (reservation_id, reviewer_id),
    KEY idx_reviews_reviewee_created (reviewee_id, created_at),
    KEY idx_reviews_reviewer_created (reviewer_id, created_at),
    CONSTRAINT fk_reviews_reservation
        FOREIGN KEY (reservation_id) REFERENCES reservations (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_reviews_reviewer
        FOREIGN KEY (reviewer_id) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_reviews_reviewee
        FOREIGN KEY (reviewee_id) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_reviews_rating
        CHECK (rating BETWEEN 1 AND 5),
    CONSTRAINT chk_reviews_distinct_users
        CHECK (reviewer_id <> reviewee_id),
    CONSTRAINT chk_reviews_id_positive
        CHECK (id > 0)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='双向信用评价；同一预约同一评价人最多一条';

CREATE TABLE dispute_cases (
    id BIGINT UNSIGNED NOT NULL COMMENT '纠纷案件 ID，由应用层生成',
    case_no VARCHAR(32) NOT NULL COMMENT '对外案件编号',
    reservation_id BIGINT UNSIGNED NOT NULL COMMENT '关联预约 ID',
    opened_by BIGINT UNSIGNED NOT NULL COMMENT '发起纠纷的用户 ID',
    assigned_auditor_id BIGINT UNSIGNED NULL COMMENT '当前分配的审核员 ID',
    dispute_type VARCHAR(24) NOT NULL DEFAULT 'TRANSACTION' COMMENT '纠纷类型',
    status VARCHAR(24) NOT NULL DEFAULT 'OPEN' COMMENT '案件状态',
    title VARCHAR(200) NOT NULL COMMENT '案件标题',
    description TEXT NOT NULL COMMENT '纠纷事实描述',
    opened_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '立案时间（UTC）',
    closed_at DATETIME(3) NULL COMMENT '结案时间（UTC）',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '记录创建时间（UTC）',
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
        ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间（UTC）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_dispute_cases_case_no (case_no),
    KEY idx_dispute_cases_reservation_status (reservation_id, status),
    KEY idx_dispute_cases_auditor_status (assigned_auditor_id, status),
    KEY idx_dispute_cases_opened_by (opened_by),
    CONSTRAINT fk_dispute_cases_reservation
        FOREIGN KEY (reservation_id) REFERENCES reservations (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_dispute_cases_opened_by
        FOREIGN KEY (opened_by) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_dispute_cases_auditor
        FOREIGN KEY (assigned_auditor_id) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_dispute_cases_type
        CHECK (dispute_type IN ('TRANSACTION', 'PRODUCT', 'COMMUNICATION', 'OTHER')),
    CONSTRAINT chk_dispute_cases_status
        CHECK (status IN ('OPEN', 'UNDER_REVIEW', 'WAITING_EVIDENCE', 'DECIDED', 'APPEALED', 'CLOSED')),
    CONSTRAINT chk_dispute_cases_closed
        CHECK (status <> 'CLOSED' OR closed_at IS NOT NULL),
    CONSTRAINT chk_dispute_cases_closed_time
        CHECK (closed_at IS NULL OR closed_at >= opened_at),
    CONSTRAINT chk_dispute_cases_id_positive
        CHECK (id > 0)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='普通交易纠纷案件；账户关联案件使用独立表';

CREATE TABLE evidences (
    id BIGINT UNSIGNED NOT NULL COMMENT '证据 ID，由应用层生成',
    dispute_case_id BIGINT UNSIGNED NULL COMMENT '普通纠纷案件 ID；与账户关联案件二选一',
    account_association_case_id BIGINT UNSIGNED NULL COMMENT '账户关联案件 ID；与普通纠纷二选一',
    submitter_id BIGINT UNSIGNED NOT NULL COMMENT '提交人用户 ID',
    source_type VARCHAR(24) NOT NULL COMMENT '证据来源类型',
    source_description VARCHAR(500) NULL COMMENT '来源说明，如聊天记录导出、平台日志',
    storage_provider VARCHAR(32) NOT NULL DEFAULT 'OBJECT_STORAGE' COMMENT '存储提供方标识',
    bucket_name VARCHAR(128) NULL COMMENT '对象存储桶名称',
    object_key VARCHAR(512) NOT NULL COMMENT '证据文件对象 key，不保存公开 URL',
    original_filename VARCHAR(255) NULL COMMENT '原始文件名',
    mime_type VARCHAR(127) NOT NULL COMMENT 'MIME 类型',
    file_size_bytes BIGINT UNSIGNED NOT NULL COMMENT '文件大小（字节）',
    sha256 CHAR(64) NULL COMMENT '文件 SHA-256，十六进制小写',
    description TEXT NULL COMMENT '证据说明',
    status VARCHAR(20) NOT NULL DEFAULT 'SUBMITTED' COMMENT '证据状态',
    submitted_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '提交时间（UTC）',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '记录创建时间（UTC）',
    PRIMARY KEY (id),
    KEY idx_evidences_dispute_case (dispute_case_id, submitted_at),
    KEY idx_evidences_account_case (account_association_case_id, submitted_at),
    KEY idx_evidences_submitter (submitter_id, submitted_at),
    CONSTRAINT fk_evidences_dispute_case
        FOREIGN KEY (dispute_case_id) REFERENCES dispute_cases (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_evidences_submitter
        FOREIGN KEY (submitter_id) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_evidences_owner_xor
        CHECK (
            (dispute_case_id IS NOT NULL AND account_association_case_id IS NULL)
            OR
            (dispute_case_id IS NULL AND account_association_case_id IS NOT NULL)
        ),
    CONSTRAINT chk_evidences_source_type
        CHECK (source_type IN ('USER_UPLOAD', 'PLATFORM_RECORD', 'THIRD_PARTY', 'SYSTEM_LOG')),
    CONSTRAINT chk_evidences_status
        CHECK (status IN ('SUBMITTED', 'ACCEPTED', 'REJECTED', 'WITHDRAWN')),
    CONSTRAINT chk_evidences_file_size
        CHECK (file_size_bytes > 0),
    CONSTRAINT chk_evidences_object_key
        CHECK (CHAR_LENGTH(object_key) > 0),
    CONSTRAINT chk_evidences_sha256
        CHECK (sha256 IS NULL OR sha256 REGEXP '^[0-9a-f]{64}$'),
    CONSTRAINT chk_evidences_id_positive
        CHECK (id > 0)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='纠纷/账户关联证据；归属案件二选一，文件元数据完整保存';

CREATE TABLE case_decisions (
    id BIGINT UNSIGNED NOT NULL COMMENT '处理决定 ID，由应用层生成',
    dispute_case_id BIGINT UNSIGNED NOT NULL COMMENT '纠纷案件 ID',
    subject_role VARCHAR(12) NOT NULL COMMENT '责任主体角色：买家或卖家',
    subject_user_id BIGINT UNSIGNED NOT NULL COMMENT '被调查的用户 ID',
    decision_round SMALLINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '处理轮次，从 1 开始',
    responsibility_result VARCHAR(24) NOT NULL COMMENT '责任认定结果',
    decision_text TEXT NOT NULL COMMENT '处理决定正文',
    basis TEXT NULL COMMENT '事实与依据摘要',
    is_final TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否为该轮最终决定',
    decided_by BIGINT UNSIGNED NOT NULL COMMENT '作出决定的审核员 ID',
    decided_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '决定时间（UTC）',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '记录创建时间（UTC）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_case_decisions_party_round (dispute_case_id, subject_role, decision_round),
    KEY idx_case_decisions_subject (subject_user_id, decided_at),
    KEY idx_case_decisions_decider (decided_by, decided_at),
    KEY idx_case_decisions_case_round (dispute_case_id, decision_round),
    CONSTRAINT fk_case_decisions_case
        FOREIGN KEY (dispute_case_id) REFERENCES dispute_cases (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_case_decisions_subject
        FOREIGN KEY (subject_user_id) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_case_decisions_decider
        FOREIGN KEY (decided_by) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_case_decisions_subject_role
        CHECK (subject_role IN ('BUYER', 'SELLER')),
    CONSTRAINT chk_case_decisions_round
        CHECK (decision_round >= 1),
    CONSTRAINT chk_case_decisions_result
        CHECK (responsibility_result IN ('NO_VIOLATION', 'VIOLATION', 'INSUFFICIENT_EVIDENCE')),
    CONSTRAINT chk_case_decisions_is_final
        CHECK (is_final IN (0, 1)),
    CONSTRAINT chk_case_decisions_id_positive
        CHECK (id > 0)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='纠纷处理决定；买卖双方分别调查、分别认定责任';

CREATE TABLE evidence_links (
    id BIGINT UNSIGNED NOT NULL COMMENT '证据关联 ID，由应用层生成',
    evidence_id BIGINT UNSIGNED NOT NULL COMMENT '证据 ID',
    target_type VARCHAR(32) NOT NULL COMMENT '关联目标类型',
    target_id BIGINT UNSIGNED NOT NULL COMMENT '关联目标 ID',
    linked_by BIGINT UNSIGNED NOT NULL COMMENT '建立关联的用户 ID',
    linked_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '关联时间（UTC）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_evidence_links_target (evidence_id, target_type, target_id),
    KEY idx_evidence_links_target (target_type, target_id),
    KEY idx_evidence_links_linked_by (linked_by),
    CONSTRAINT fk_evidence_links_evidence
        FOREIGN KEY (evidence_id) REFERENCES evidences (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_evidence_links_linked_by
        FOREIGN KEY (linked_by) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_evidence_links_target_type
        CHECK (target_type IN (
            'DISPUTE_CASE',
            'CASE_DECISION',
            'APPEAL',
            'ACCOUNT_ASSOCIATION_CASE',
            'ACCOUNT_ASSOCIATION_APPEAL',
            'REEXAMINATION',
            'ACCOUNT_ASSOCIATION_REEXAMINATION',
            'PUNISHMENT'
        )),
    CONSTRAINT chk_evidence_links_id_positive
        CHECK (id > 0)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='证据与案件/决定/申诉/处罚的多态关联；目标由应用层校验';

CREATE TABLE appeals (
    id BIGINT UNSIGNED NOT NULL COMMENT '申诉 ID，由应用层生成',
    appeal_no VARCHAR(32) NOT NULL COMMENT '对外申诉编号',
    case_decision_id BIGINT UNSIGNED NOT NULL COMMENT '被申诉的最终处理决定 ID',
    appellant_id BIGINT UNSIGNED NOT NULL COMMENT '申诉人用户 ID',
    reason TEXT NOT NULL COMMENT '申诉理由',
    status VARCHAR(20) NOT NULL DEFAULT 'SUBMITTED' COMMENT '申诉状态',
    submitted_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '提交时间（UTC）',
    reviewed_by BIGINT UNSIGNED NULL COMMENT '处理申诉的审核员 ID',
    reviewed_at DATETIME(3) NULL COMMENT '处理时间（UTC）',
    review_note TEXT NULL COMMENT '申诉处理说明',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '记录创建时间（UTC）',
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
        ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间（UTC）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_appeals_appeal_no (appeal_no),
    UNIQUE KEY uk_appeals_decision (case_decision_id),
    KEY idx_appeals_appellant (appellant_id, submitted_at),
    KEY idx_appeals_status (status, submitted_at),
    KEY idx_appeals_reviewer (reviewed_by, reviewed_at),
    CONSTRAINT fk_appeals_decision
        FOREIGN KEY (case_decision_id) REFERENCES case_decisions (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_appeals_appellant
        FOREIGN KEY (appellant_id) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_appeals_reviewer
        FOREIGN KEY (reviewed_by) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_appeals_status
        CHECK (status IN ('SUBMITTED', 'UNDER_REVIEW', 'ACCEPTED', 'REJECTED', 'WITHDRAWN')),
    CONSTRAINT chk_appeals_review
        CHECK (
            (status IN ('SUBMITTED', 'UNDER_REVIEW', 'WITHDRAWN')
                AND reviewed_by IS NULL AND reviewed_at IS NULL)
            OR
            (status IN ('ACCEPTED', 'REJECTED')
                AND reviewed_by IS NOT NULL AND reviewed_at IS NOT NULL)
        ),
    CONSTRAINT chk_appeals_reviewer_distinct
        CHECK (reviewed_by IS NULL OR reviewed_by <> appellant_id),
    CONSTRAINT chk_appeals_id_positive
        CHECK (id > 0)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='交易纠纷申诉；一个最终处理决定原则上仅一条正式申诉';

CREATE TABLE reexaminations (
    id BIGINT UNSIGNED NOT NULL COMMENT '重新审查 ID，由应用层生成',
    appeal_id BIGINT UNSIGNED NOT NULL COMMENT '原申诉 ID；同一申诉允许多轮重新审查',
    original_decision_id BIGINT UNSIGNED NOT NULL COMMENT '本轮审查针对的原处理决定 ID',
    reexamination_round SMALLINT UNSIGNED NOT NULL COMMENT '重新审查轮次，从 1 开始',
    applicant_id BIGINT UNSIGNED NOT NULL COMMENT '重新审查申请人 ID',
    applied_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '申请时间（UTC）',
    application_reason TEXT NOT NULL COMMENT '申请理由',
    new_evidence_summary TEXT NOT NULL COMMENT '此前未提交、未审查的重要新证据摘要',
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT '申请/审查状态',
    reviewer_id BIGINT UNSIGNED NULL COMMENT '审核人员 ID；待受理时为空',
    review_basis TEXT NULL COMMENT '审核理由',
    review_result VARCHAR(20) NULL COMMENT '审查结论',
    result_summary TEXT NULL COMMENT '处理结果说明',
    result_decision_id BIGINT UNSIGNED NULL COMMENT '审查后新作出的处理决定 ID',
    started_at DATETIME(3) NULL COMMENT '受理并开始审查时间（UTC）',
    completed_at DATETIME(3) NULL COMMENT '申请/审查完成时间（UTC）',
    open_appeal_id BIGINT UNSIGNED
        GENERATED ALWAYS AS (
            CASE WHEN status IN ('PENDING', 'IN_PROGRESS') THEN appeal_id ELSE NULL END
        ) STORED
        COMMENT '生成列：同一申诉最多一条正在处理的重新审查',
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
        ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间（UTC）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_reexaminations_round (appeal_id, reexamination_round),
    UNIQUE KEY uk_reexaminations_open (open_appeal_id),
    UNIQUE KEY uk_reexaminations_result_decision (result_decision_id),
    KEY idx_reexaminations_original_decision (original_decision_id),
    KEY idx_reexaminations_applicant (applicant_id, applied_at),
    KEY idx_reexaminations_reviewer (reviewer_id, started_at),
    KEY idx_reexaminations_status (status, applied_at),
    CONSTRAINT fk_reexaminations_appeal
        FOREIGN KEY (appeal_id) REFERENCES appeals (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_reexaminations_original_decision
        FOREIGN KEY (original_decision_id) REFERENCES case_decisions (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_reexaminations_applicant
        FOREIGN KEY (applicant_id) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_reexaminations_reviewer
        FOREIGN KEY (reviewer_id) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_reexaminations_result_decision
        FOREIGN KEY (result_decision_id) REFERENCES case_decisions (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_reexaminations_round
        CHECK (reexamination_round >= 1),
    CONSTRAINT chk_reexaminations_status
        CHECK (status IN ('PENDING', 'IN_PROGRESS', 'COMPLETED', 'REJECTED', 'CANCELLED')),
    CONSTRAINT chk_reexaminations_result
        CHECK (review_result IS NULL
            OR review_result IN ('UPHOLD', 'OVERTURN', 'PARTIAL_OVERTURN')),
    CONSTRAINT chk_reexaminations_new_evidence
        CHECK (CHAR_LENGTH(new_evidence_summary) > 0),
    CONSTRAINT chk_reexaminations_reviewer_distinct
        CHECK (reviewer_id IS NULL OR reviewer_id <> applicant_id),
    CONSTRAINT chk_reexaminations_state
        CHECK (
            (status = 'PENDING'
                AND reviewer_id IS NULL
                AND started_at IS NULL
                AND completed_at IS NULL
                AND review_basis IS NULL
                AND review_result IS NULL
                AND result_summary IS NULL
                AND result_decision_id IS NULL)
            OR
            (status = 'IN_PROGRESS'
                AND reviewer_id IS NOT NULL
                AND started_at IS NOT NULL
                AND completed_at IS NULL
                AND review_result IS NULL
                AND result_summary IS NULL
                AND result_decision_id IS NULL)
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
                AND review_result IS NULL
                AND result_decision_id IS NULL)
            OR
            (status = 'CANCELLED'
                AND completed_at IS NOT NULL
                AND review_result IS NULL
                AND result_decision_id IS NULL)
        ),
    CONSTRAINT chk_reexaminations_started_time
        CHECK (started_at IS NULL OR started_at >= applied_at),
    CONSTRAINT chk_reexaminations_completed_time
        CHECK (completed_at IS NULL OR completed_at >= applied_at),
    CONSTRAINT chk_reexaminations_order
        CHECK (completed_at IS NULL OR started_at IS NULL OR completed_at >= started_at),
    CONSTRAINT chk_reexaminations_overturn
        CHECK (
            review_result IS NULL
            OR (review_result = 'UPHOLD' AND result_decision_id IS NULL)
            OR (review_result IN ('OVERTURN', 'PARTIAL_OVERTURN')
                AND result_decision_id IS NOT NULL)
        ),
    CONSTRAINT chk_reexaminations_id_positive
        CHECK (id > 0)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='纠纷重新审查；同一申诉可多轮，同一时刻最多一条处理中记录';