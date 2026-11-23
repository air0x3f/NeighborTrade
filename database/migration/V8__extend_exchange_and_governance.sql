-- Approved by user on 2026-12-05. Additive full-scope extension; V1-V7 remain immutable.

SET NAMES utf8mb4 COLLATE utf8mb4_0900_ai_ci;

CREATE TABLE cancellation_case_links (
    id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
    cancellation_request_id BIGINT UNSIGNED NOT NULL UNIQUE,
    dispute_case_id BIGINT UNSIGNED NOT NULL UNIQUE,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    FOREIGN KEY (cancellation_request_id) REFERENCES cancellation_requests (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    FOREIGN KEY (dispute_case_id) REFERENCES dispute_cases (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE case_statements (
    id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
    dispute_case_id BIGINT UNSIGNED NOT NULL,
    submitter_id BIGINT UNSIGNED NOT NULL,
    version_no INT UNSIGNED NOT NULL,
    content TEXT NOT NULL,
    submitted_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_statements_version(dispute_case_id,submitter_id,version_no),
    CHECK(version_no>0 AND CHAR_LENGTH(content)>0),
    FOREIGN KEY (dispute_case_id) REFERENCES dispute_cases (id) ON DELETE RESTRICT ON UPDATE RESTRICT, FOREIGN KEY (submitter_id) REFERENCES users (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE case_contact_records (
    id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
    dispute_case_id BIGINT UNSIGNED NOT NULL,
    party_user_id BIGINT UNSIGNED NOT NULL,
    contacted_by BIGINT UNSIGNED NOT NULL,
    method VARCHAR(24) NOT NULL,
    outcome VARCHAR(24) NOT NULL,
    note VARCHAR(2000) NOT NULL,
    contacted_at DATETIME(3) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CHECK(method IN ('IN_APP','PHONE','EMAIL','OTHER')),
    CHECK(outcome IN ('REACHED','NO_RESPONSE','UNREACHABLE')),
    CHECK(CHAR_LENGTH(note)>0),
    KEY idx_contact_case(dispute_case_id,party_user_id),
    FOREIGN KEY (dispute_case_id) REFERENCES dispute_cases (id) ON DELETE RESTRICT ON UPDATE RESTRICT, FOREIGN KEY (party_user_id) REFERENCES users (id) ON DELETE RESTRICT ON UPDATE RESTRICT, FOREIGN KEY (contacted_by) REFERENCES users (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE reservation_resolutions (
    id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
    dispute_case_id BIGINT UNSIGNED NOT NULL,
    resolution_round INT UNSIGNED NOT NULL,
    outcome VARCHAR(20) NOT NULL,
    reason TEXT NOT NULL,
    decided_by BIGINT UNSIGNED NOT NULL,
    decided_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    extended_case_id BIGINT UNSIGNED GENERATED ALWAYS AS (CASE WHEN outcome='EXTEND' THEN dispute_case_id ELSE NULL END) STORED,
    UNIQUE KEY uk_resolution_round(dispute_case_id,resolution_round),
    UNIQUE KEY uk_resolution_extension(extended_case_id),
    CHECK(outcome IN ('MAINTAIN','TERMINATE','EXTEND')),
    CHECK(resolution_round>0 AND CHAR_LENGTH(reason)>0),
    FOREIGN KEY (dispute_case_id) REFERENCES dispute_cases (id) ON DELETE RESTRICT ON UPDATE RESTRICT, FOREIGN KEY (decided_by) REFERENCES users (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE business_calendar_releases (
    id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
    calendar_year SMALLINT UNSIGNED NOT NULL UNIQUE,
    source_url VARCHAR(1000) NOT NULL,
    source_title VARCHAR(200) NOT NULL,
    source_sha256 CHAR(64) NOT NULL,
    coverage_start DATE NOT NULL,
    coverage_end DATE NOT NULL,
    imported_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CHECK(coverage_end>=coverage_start AND YEAR(coverage_start)=calendar_year AND YEAR(coverage_end)=calendar_year),
    CHECK(CHAR_LENGTH(source_sha256)=64)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE business_calendar_dates (
    calendar_date DATE NOT NULL PRIMARY KEY,
    calendar_release_id BIGINT UNSIGNED NOT NULL,
    is_workday TINYINT(1) NOT NULL,
    day_type VARCHAR(20) NOT NULL,
    description VARCHAR(200) NULL,
    CHECK(is_workday IN (0,1)), CHECK(day_type IN ('WEEKDAY','WEEKEND','HOLIDAY','MAKEUP')),
    FOREIGN KEY (calendar_release_id) REFERENCES business_calendar_releases (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE governance_windows (
    id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
    owner_type VARCHAR(40) NOT NULL,
    owner_id BIGINT UNSIGNED NOT NULL,
    subject_user_id BIGINT UNSIGNED NOT NULL,
    phase VARCHAR(40) NOT NULL,
    start_notification_id BIGINT UNSIGNED NULL,
    started_at DATETIME(3) NOT NULL,
    original_deadline_at DATETIME(3) NOT NULL,
    deadline_at DATETIME(3) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    extension_count TINYINT UNSIGNED NOT NULL DEFAULT 0,
    calendar_release_id BIGINT UNSIGNED NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_governance_window(owner_type,owner_id,subject_user_id,phase),
    KEY idx_governance_window_due(status,deadline_at),
    CHECK(owner_type IN ('DISPUTE_CASE','CASE_DECISION','APPEAL','REEXAMINATION','ACCOUNT_ASSOCIATION_CASE','ACCOUNT_ASSOCIATION_APPEAL','ACCOUNT_ASSOCIATION_REEXAMINATION')),
    CHECK(phase IN ('EVIDENCE','APPEAL_WINDOW','APPEAL_REVIEW','REEXAM_ACCEPT','REEXAM_REVIEW','COUNTERPARTY_REPLY','APPLICANT_REPLY','ASSOCIATION_REVIEW')),
    CHECK(status IN ('PENDING','COMPLETED','CANCELLED','OVERDUE')),
    CHECK(extension_count<=1 AND deadline_at>=original_deadline_at AND original_deadline_at>started_at),
    CHECK(phase NOT IN ('EVIDENCE','APPEAL_WINDOW','COUNTERPARTY_REPLY','APPLICANT_REPLY') OR start_notification_id IS NOT NULL),
    FOREIGN KEY(start_notification_id) REFERENCES notifications(successful_notification_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    FOREIGN KEY (subject_user_id) REFERENCES users (id) ON DELETE RESTRICT ON UPDATE RESTRICT, FOREIGN KEY (calendar_release_id) REFERENCES business_calendar_releases (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE governance_window_events (
    id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
    window_id BIGINT UNSIGNED NOT NULL,
    action VARCHAR(24) NOT NULL,
    old_deadline_at DATETIME(3) NOT NULL,
    new_deadline_at DATETIME(3) NOT NULL,
    reason VARCHAR(2000) NOT NULL,
    actor_id BIGINT UNSIGNED NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CHECK(action IN ('EXTEND','COMPLETE','CANCEL')),
    CHECK(new_deadline_at>=old_deadline_at AND CHAR_LENGTH(reason)>0),
    FOREIGN KEY (window_id) REFERENCES governance_windows (id) ON DELETE RESTRICT ON UPDATE RESTRICT, FOREIGN KEY (actor_id) REFERENCES users (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE governance_outcomes (
    id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
    owner_type VARCHAR(40) NOT NULL,
    owner_id BIGINT UNSIGNED NOT NULL,
    outcome VARCHAR(24) NOT NULL,
    original_decision_id BIGINT UNSIGNED NULL,
    result_decision_id BIGINT UNSIGNED NULL,
    reason TEXT NOT NULL,
    decided_by BIGINT UNSIGNED NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_governance_outcome(owner_type,owner_id),
    CHECK(owner_type IN ('APPEAL','REEXAMINATION','ACCOUNT_ASSOCIATION_APPEAL','ACCOUNT_ASSOCIATION_REEXAMINATION')),
    CHECK(outcome IN ('UPHOLD','MODIFY','REVOKE')),
    CHECK(CHAR_LENGTH(reason)>0),
    FOREIGN KEY (original_decision_id) REFERENCES case_decisions (id) ON DELETE RESTRICT ON UPDATE RESTRICT, FOREIGN KEY (result_decision_id) REFERENCES case_decisions (id) ON DELETE RESTRICT ON UPDATE RESTRICT, FOREIGN KEY (decided_by) REFERENCES users (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE exchange_proposals (
    id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
    proposer_id BIGINT UNSIGNED NOT NULL,
    counterparty_id BIGINT UNSIGNED NOT NULL,
    offered_product_id BIGINT UNSIGNED NOT NULL,
    target_product_id BIGINT UNSIGNED NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'OFFERED',
    offer_message VARCHAR(2000) NOT NULL,
    expires_at DATETIME(3) NOT NULL,
    expected_offered_updated_at DATETIME(3) NOT NULL,
    expected_target_updated_at DATETIME(3) NOT NULL,
    first_reservation_id BIGINT UNSIGNED NULL UNIQUE,
    second_reservation_id BIGINT UNSIGNED NULL UNIQUE,
    idempotency_key VARCHAR(64) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_exchange_replay(proposer_id,idempotency_key),
    KEY idx_exchange_target(target_product_id,status),
    KEY idx_exchange_proposer(proposer_id,created_at),
    CHECK(proposer_id<>counterparty_id AND offered_product_id<>target_product_id),
    CHECK(first_reservation_id IS NULL OR first_reservation_id<>second_reservation_id),
    CHECK(status IN ('OFFERED','REJECTED','WITHDRAWN','EXPIRED','ACCEPTED','CANCEL_PENDING','PLATFORM_REVIEW','CANCELLED','COMPLETED','FORCE_TERMINATED')),
    CHECK((status IN ('OFFERED','REJECTED','WITHDRAWN','EXPIRED') AND first_reservation_id IS NULL AND second_reservation_id IS NULL) OR (status IN ('ACCEPTED','CANCEL_PENDING','PLATFORM_REVIEW','CANCELLED','COMPLETED','FORCE_TERMINATED') AND first_reservation_id IS NOT NULL AND second_reservation_id IS NOT NULL)),
    FOREIGN KEY (proposer_id) REFERENCES users (id) ON DELETE RESTRICT ON UPDATE RESTRICT, FOREIGN KEY (counterparty_id) REFERENCES users (id) ON DELETE RESTRICT ON UPDATE RESTRICT, FOREIGN KEY (offered_product_id) REFERENCES products (id) ON DELETE RESTRICT ON UPDATE RESTRICT, FOREIGN KEY (target_product_id) REFERENCES products (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    FOREIGN KEY (first_reservation_id) REFERENCES reservations (id) ON DELETE RESTRICT ON UPDATE RESTRICT, FOREIGN KEY (second_reservation_id) REFERENCES reservations (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE exchange_snapshots (
    id BIGINT UNSIGNED NOT NULL COMMENT '预约快照 ID，由应用层生成',
    side VARCHAR(8) NOT NULL CHECK(side IN ('OFFERED','TARGET')),
    proposal_id BIGINT UNSIGNED NOT NULL COMMENT '预约 ID；一条预约仅一份创建时快照',
    product_id BIGINT UNSIGNED NOT NULL COMMENT '原商品 ID',
    seller_id BIGINT UNSIGNED NOT NULL COMMENT '快照中的卖家 ID',
    category_name VARCHAR(100) NOT NULL COMMENT '快照中的分类名称',
    title VARCHAR(200) NOT NULL COMMENT '快照中的商品名称',
    description TEXT NOT NULL COMMENT '快照中的商品描述',
    price DECIMAL(10,2) NOT NULL COMMENT '快照中的价格',
    condition_code VARCHAR(20) NOT NULL COMMENT '快照中的成色',
    defects TEXT NULL COMMENT '快照中的瑕疵说明',
    usage_description TEXT NULL COMMENT '快照中的使用情况',
    repair_history TEXT NULL COMMENT '快照中的维修记录',
    province_code CHAR(6) NOT NULL COMMENT '快照中的省级代码',
    city_code CHAR(6) NOT NULL COMMENT '快照中的市级代码',
    district_code CHAR(6) NOT NULL COMMENT '快照中的区县代码',
    location_text VARCHAR(255) NOT NULL COMMENT '快照中的地区文本',
    captured_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '快照时间（UTC）',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '记录创建时间（UTC）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_exchange_snapshots_reservation (proposal_id, side),
    KEY idx_exchange_snapshots_product (product_id),
    CONSTRAINT fk_exchange_snapshots_reservation
        FOREIGN KEY (proposal_id) REFERENCES exchange_proposals (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_exchange_snapshots_product
        FOREIGN KEY (product_id) REFERENCES products (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_exchange_snapshots_seller
        FOREIGN KEY (seller_id) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_exchange_snapshots_price
        CHECK (price >= 0),
    CONSTRAINT chk_exchange_snapshots_condition
        CHECK (condition_code IN ('NEW', 'LIKE_NEW', 'GOOD', 'FAIR', 'POOR')),
    CONSTRAINT chk_exchange_snapshots_id_positive
        CHECK (id > 0)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='预约创建时的商品快照；后续商品修改不得改变历史快照';

CREATE TABLE exchange_snapshot_images (
    id BIGINT UNSIGNED NOT NULL COMMENT '快照图片 ID，由应用层生成',
    snapshot_id BIGINT UNSIGNED NOT NULL COMMENT '预约快照 ID',
    storage_provider VARCHAR(32) NOT NULL DEFAULT 'OBJECT_STORAGE' COMMENT '存储提供方标识',
    bucket_name VARCHAR(128) NULL COMMENT '对象存储桶名称',
    object_key VARCHAR(512) NOT NULL COMMENT '对象存储 key，不保存公开 URL',
    mime_type VARCHAR(127) NOT NULL COMMENT 'MIME 类型',
    file_size_bytes BIGINT UNSIGNED NOT NULL COMMENT '文件大小（字节）',
    width_px INT UNSIGNED NULL COMMENT '图片宽度（像素）',
    height_px INT UNSIGNED NULL COMMENT '图片高度（像素）',
    sort_order INT UNSIGNED NOT NULL DEFAULT 0 COMMENT '展示顺序',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间（UTC）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_exchange_snapshot_images_sort (snapshot_id, sort_order),
    UNIQUE KEY uk_exchange_snapshot_images_object (snapshot_id, object_key),
    KEY idx_exchange_snapshot_images_snapshot (snapshot_id, sort_order),
    CONSTRAINT fk_exchange_snapshot_images_snapshot
        FOREIGN KEY (snapshot_id) REFERENCES exchange_snapshots (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_exchange_snapshot_images_file_size
        CHECK (file_size_bytes > 0),
    CONSTRAINT chk_exchange_snapshot_images_dimensions
        CHECK ((width_px IS NULL AND height_px IS NULL)
            OR (width_px IS NOT NULL AND height_px IS NOT NULL
                AND width_px > 0 AND height_px > 0)),
    CONSTRAINT chk_exchange_snapshot_images_id_positive
        CHECK (id > 0)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='预约快照图片；与商品后续修改隔离';

ALTER TABLE notifications DROP CHECK chk_notifications_business_type, ADD CONSTRAINT chk_notifications_business_type CHECK (business_type IN ('USER',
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
            'SYSTEM', 'EXCHANGE', 'REEXAMINATION', 'ACCOUNT_ASSOCIATION_REEXAMINATION'));

ALTER TABLE scheduled_tasks DROP CHECK chk_scheduled_tasks_business_type, ADD CONSTRAINT chk_scheduled_tasks_business_type CHECK (business_type IN ('USER',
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
            'SYSTEM', 'EXCHANGE', 'REEXAMINATION', 'ACCOUNT_ASSOCIATION_REEXAMINATION'));

ALTER TABLE audit_logs DROP CHECK chk_audit_logs_business_type, ADD CONSTRAINT chk_audit_logs_business_type CHECK (business_type IN ('USER',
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
            'SYSTEM', 'EXCHANGE', 'REEXAMINATION', 'ACCOUNT_ASSOCIATION_REEXAMINATION'));

ALTER TABLE reexaminations ADD COLUMN evidence_discovered_at DATETIME(3) NULL, ADD COLUMN discovery_explanation VARCHAR(2000) NULL;

ALTER TABLE account_association_reexaminations ADD COLUMN evidence_discovered_at DATETIME(3) NULL, ADD COLUMN discovery_explanation VARCHAR(2000) NULL;
