-- =============================================================================
-- NeighborTrade 数据库迁移 V3
-- 主题：交易预约、预约快照、交易约定、取消申请
--
-- 并发核心：
--   reservations.active_product_id 是 STORED 生成列。
--   仅当状态属于 PENDING / ACCEPTED / CANCEL_PENDING / PLATFORM_REVIEW 时，
--   它等于 product_id；终态时为 NULL。
--   active_product_id 上的 UNIQUE 索引利用 MySQL“多个 NULL 可共存”的特性，
--   既保留历史预约，又保证同一商品最多一条有效占用预约。
--
-- 注意：唯一索引只是最后一道保护。创建预约的应用事务仍必须先锁定商品行，
-- 校验商品审核/上架状态、买卖双方关系和已有预约。
-- =============================================================================

SET NAMES utf8mb4 COLLATE utf8mb4_0900_ai_ci;

CREATE TABLE reservations (
    id BIGINT UNSIGNED NOT NULL COMMENT '预约 ID，由应用层生成',
    product_id BIGINT UNSIGNED NOT NULL COMMENT '商品 ID',
    buyer_id BIGINT UNSIGNED NOT NULL COMMENT '买家用户 ID',
    seller_id BIGINT UNSIGNED NOT NULL COMMENT '卖家用户 ID（预约创建时的商品发布者快照）',
    status VARCHAR(32) NOT NULL DEFAULT 'PENDING' COMMENT '预约状态',
    request_message VARCHAR(1000) NULL COMMENT '买家预约留言',
    response_message VARCHAR(1000) NULL COMMENT '卖家响应留言',
    respond_by_at DATETIME(3) NOT NULL COMMENT '卖家响应截止时间；创建时按服务器时间 +24 小时',
    responded_at DATETIME(3) NULL COMMENT '卖家首次响应时间（UTC）',
    accepted_at DATETIME(3) NULL COMMENT '卖家接受时间（UTC）',
    closed_at DATETIME(3) NULL COMMENT '进入终态的时间（UTC）',
    close_reason VARCHAR(1000) NULL COMMENT '终态说明',
    active_product_id BIGINT UNSIGNED
        GENERATED ALWAYS AS (
            CASE
                WHEN status IN ('PENDING', 'ACCEPTED', 'CANCEL_PENDING', 'PLATFORM_REVIEW')
                    THEN product_id
                ELSE NULL
            END
        ) STORED
        COMMENT '生成列：有效占用时等于 product_id，终态为 NULL',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间（UTC）',
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
        ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间（UTC）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_reservations_active_product (active_product_id),
    KEY idx_reservations_product_status (product_id, status),
    KEY idx_reservations_buyer_created (buyer_id, created_at),
    KEY idx_reservations_seller_created (seller_id, created_at),
    KEY idx_reservations_status_respond_by (status, respond_by_at),
    KEY idx_reservations_status_closed (status, closed_at),
    CONSTRAINT fk_reservations_product
        FOREIGN KEY (product_id) REFERENCES products (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_reservations_buyer
        FOREIGN KEY (buyer_id) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_reservations_seller
        FOREIGN KEY (seller_id) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_reservations_buyer_not_seller
        CHECK (buyer_id <> seller_id),
    CONSTRAINT chk_reservations_status
        CHECK (status IN (
            'PENDING',
            'ACCEPTED',
            'CANCEL_PENDING',
            'PLATFORM_REVIEW',
            'REJECTED',
            'EXPIRED',
            'CANCELLED',
            'COMPLETED',
            'FORCE_TERMINATED'
        )),
    CONSTRAINT chk_reservations_closed_consistency
        CHECK (
            (status IN ('PENDING', 'ACCEPTED', 'CANCEL_PENDING', 'PLATFORM_REVIEW')
                AND closed_at IS NULL)
            OR
            (status IN ('REJECTED', 'EXPIRED', 'CANCELLED', 'COMPLETED', 'FORCE_TERMINATED')
                AND closed_at IS NOT NULL)
        ),
    CONSTRAINT chk_reservations_respond_deadline
        CHECK (respond_by_at >= created_at),
    CONSTRAINT chk_reservations_id_positive
        CHECK (id > 0)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='交易预约；有效占用唯一性由 active_product_id 唯一索引保证';

CREATE TABLE reservation_snapshots (
    id BIGINT UNSIGNED NOT NULL COMMENT '预约快照 ID，由应用层生成',
    reservation_id BIGINT UNSIGNED NOT NULL COMMENT '预约 ID；一条预约仅一份创建时快照',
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
    UNIQUE KEY uk_reservation_snapshots_reservation (reservation_id),
    KEY idx_reservation_snapshots_product (product_id),
    CONSTRAINT fk_reservation_snapshots_reservation
        FOREIGN KEY (reservation_id) REFERENCES reservations (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_reservation_snapshots_product
        FOREIGN KEY (product_id) REFERENCES products (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_reservation_snapshots_seller
        FOREIGN KEY (seller_id) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_reservation_snapshots_price
        CHECK (price >= 0),
    CONSTRAINT chk_reservation_snapshots_condition
        CHECK (condition_code IN ('NEW', 'LIKE_NEW', 'GOOD', 'FAIR', 'POOR')),
    CONSTRAINT chk_reservation_snapshots_id_positive
        CHECK (id > 0)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='预约创建时的商品快照；后续商品修改不得改变历史快照';

CREATE TABLE reservation_snapshot_images (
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
    UNIQUE KEY uk_reservation_snapshot_images_sort (snapshot_id, sort_order),
    UNIQUE KEY uk_reservation_snapshot_images_object (snapshot_id, object_key),
    KEY idx_reservation_snapshot_images_snapshot (snapshot_id, sort_order),
    CONSTRAINT fk_reservation_snapshot_images_snapshot
        FOREIGN KEY (snapshot_id) REFERENCES reservation_snapshots (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_reservation_snapshot_images_file_size
        CHECK (file_size_bytes > 0),
    CONSTRAINT chk_reservation_snapshot_images_dimensions
        CHECK ((width_px IS NULL AND height_px IS NULL)
            OR (width_px IS NOT NULL AND height_px IS NOT NULL
                AND width_px > 0 AND height_px > 0)),
    CONSTRAINT chk_reservation_snapshot_images_id_positive
        CHECK (id > 0)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='预约快照图片；与商品后续修改隔离';

CREATE TABLE trade_arrangements (
    id BIGINT UNSIGNED NOT NULL COMMENT '交易约定版本 ID，由应用层生成',
    reservation_id BIGINT UNSIGNED NOT NULL COMMENT '预约 ID',
    version_no INT UNSIGNED NOT NULL COMMENT '版本号，从 1 递增；同一预约内唯一',
    status VARCHAR(24) NOT NULL DEFAULT 'DRAFT' COMMENT '版本状态',
    trade_method VARCHAR(20) NOT NULL COMMENT '交易方式',
    handover_at DATETIME(3) NULL COMMENT '约定交接时间（UTC）',
    handover_location VARCHAR(255) NULL COMMENT '线下交接地点',
    shipping_address VARCHAR(500) NULL COMMENT '邮寄地址；属于敏感信息，读取需鉴权',
    contact_note VARCHAR(255) NULL COMMENT '交接联系方式说明',
    important_terms TEXT NULL COMMENT '直接影响履约的重要事项',
    notes TEXT NULL COMMENT '普通备注；非关键内容',
    is_key_change TINYINT(1) NOT NULL DEFAULT 1 COMMENT '本版本是否修改重要事项，需要双方重新确认',
    created_by BIGINT UNSIGNED NOT NULL COMMENT '创建该版本的用户 ID',
    buyer_confirmed_at DATETIME(3) NULL COMMENT '买家确认重要事项的时间',
    seller_confirmed_at DATETIME(3) NULL COMMENT '卖家确认重要事项的时间',
    confirmed_at DATETIME(3) NULL COMMENT '版本生效时间；普通备注版本可为写入时间',
    superseded_at DATETIME(3) NULL COMMENT '被新版本替代的时间',
    rejection_reason VARCHAR(1000) NULL COMMENT '版本被拒绝时的原因',
    confirmed_reservation_id BIGINT UNSIGNED
        GENERATED ALWAYS AS (
            CASE WHEN status = 'CONFIRMED' THEN reservation_id ELSE NULL END
        ) STORED
        COMMENT '生成列：保证同一预约同一时刻只有一个已确认版本',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间（UTC）',
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
        ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间（UTC）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_trade_arrangements_version (reservation_id, version_no),
    UNIQUE KEY uk_trade_arrangements_confirmed (confirmed_reservation_id),
    KEY idx_trade_arrangements_reservation_status (reservation_id, status),
    KEY idx_trade_arrangements_created_by (created_by),
    CONSTRAINT fk_trade_arrangements_reservation
        FOREIGN KEY (reservation_id) REFERENCES reservations (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_trade_arrangements_created_by
        FOREIGN KEY (created_by) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_trade_arrangements_version
        CHECK (version_no >= 1),
    CONSTRAINT chk_trade_arrangements_status
        CHECK (status IN ('DRAFT', 'PENDING_CONFIRMATION', 'CONFIRMED', 'SUPERSEDED', 'REJECTED')),
    CONSTRAINT chk_trade_arrangements_method
        CHECK (trade_method IN ('IN_PERSON', 'MAIL', 'OTHER')),
    CONSTRAINT chk_trade_arrangements_key_change
        CHECK (is_key_change IN (0, 1)),
    CONSTRAINT chk_trade_arrangements_confirmed
        CHECK (
            status <> 'CONFIRMED'
            OR (
                confirmed_at IS NOT NULL
                AND (
                    is_key_change = 0
                    OR (buyer_confirmed_at IS NOT NULL AND seller_confirmed_at IS NOT NULL)
                )
            )
        ),
    CONSTRAINT chk_trade_arrangements_superseded
        CHECK (status <> 'SUPERSEDED' OR superseded_at IS NOT NULL),
    CONSTRAINT chk_trade_arrangements_rejected
        CHECK (status <> 'REJECTED' OR rejection_reason IS NOT NULL),
    CONSTRAINT chk_trade_arrangements_handover
        CHECK (
            status IN ('DRAFT', 'REJECTED', 'SUPERSEDED')
            OR (
                (trade_method <> 'IN_PERSON' OR handover_location IS NOT NULL)
                AND (trade_method <> 'MAIL' OR shipping_address IS NOT NULL)
            )
        ),
    CONSTRAINT chk_trade_arrangements_id_positive
        CHECK (id > 0)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='交易约定版本；重要事项变更需双方重新确认，旧确认版本在新版本确认前继续有效';

CREATE TABLE cancellation_requests (
    id BIGINT UNSIGNED NOT NULL COMMENT '取消申请 ID，由应用层生成',
    reservation_id BIGINT UNSIGNED NOT NULL COMMENT '预约 ID',
    requested_by BIGINT UNSIGNED NOT NULL COMMENT '发起取消申请的用户 ID',
    reservation_status_before VARCHAR(32) NOT NULL COMMENT '发起申请前的预约状态，用于拒绝后恢复',
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT '取消申请处理状态',
    request_reason VARCHAR(1000) NOT NULL COMMENT '取消原因，必填',
    notice_notification_id BIGINT UNSIGNED NULL COMMENT '另一方成功收到取消通知的通知 ID；48 小时起算依据，外键在 V6 补充',
    reminded_24h_at DATETIME(3) NULL COMMENT '24 小时提醒成功记录时间',
    reminded_40h_at DATETIME(3) NULL COMMENT '40 小时提醒成功记录时间',
    escalated_at DATETIME(3) NULL COMMENT '48 小时未处理、进入平台审查的时间',
    responded_by BIGINT UNSIGNED NULL COMMENT '确认或拒绝该申请的另一方用户 ID',
    responded_at DATETIME(3) NULL COMMENT '另一方处理时间',
    withdrawn_at DATETIME(3) NULL COMMENT '发起人撤回时间',
    resolution_note VARCHAR(1000) NULL COMMENT '处理结果说明',
    pending_reservation_id BIGINT UNSIGNED
        GENERATED ALWAYS AS (
            CASE WHEN status = 'PENDING' THEN reservation_id ELSE NULL END
        ) STORED
        COMMENT '生成列：同一预约同一时刻最多一条待处理取消申请',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '记录创建时间（UTC）',
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
        ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间（UTC）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_cancellation_requests_pending (pending_reservation_id),
    UNIQUE KEY uk_cancellation_requests_notice (notice_notification_id),
    KEY idx_cancellation_requests_reservation (reservation_id, created_at),
    KEY idx_cancellation_requests_status_notice (status, notice_notification_id),
    KEY idx_cancellation_requests_requested_by (requested_by),
    KEY idx_cancellation_requests_responded_by (responded_by),
    CONSTRAINT fk_cancellation_requests_reservation
        FOREIGN KEY (reservation_id) REFERENCES reservations (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_cancellation_requests_requested_by
        FOREIGN KEY (requested_by) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_cancellation_requests_responded_by
        FOREIGN KEY (responded_by) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_cancellation_requests_status
        CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'WITHDRAWN')),
    CONSTRAINT chk_cancellation_requests_before_status
        CHECK (reservation_status_before IN ('PENDING', 'ACCEPTED')),
    CONSTRAINT chk_cancellation_requests_response
        CHECK (
            (status = 'PENDING'
                AND responded_by IS NULL AND responded_at IS NULL AND withdrawn_at IS NULL)
            OR
            (status IN ('APPROVED', 'REJECTED')
                AND responded_by IS NOT NULL AND responded_at IS NOT NULL AND withdrawn_at IS NULL)
            OR
            (status = 'WITHDRAWN'
                AND responded_by IS NULL AND responded_at IS NULL AND withdrawn_at IS NOT NULL)
        ),
    CONSTRAINT chk_cancellation_requests_distinct_responder
        CHECK (responded_by IS NULL OR responded_by <> requested_by),
    CONSTRAINT chk_cancellation_requests_id_positive
        CHECK (id > 0)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='双方协商取消申请；48 小时内未达成一致不得自动视为同意';