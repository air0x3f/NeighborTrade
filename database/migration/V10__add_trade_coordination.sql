CREATE TABLE reservation_waitlist (
    id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
    product_id BIGINT UNSIGNED NOT NULL,
    buyer_id BIGINT UNSIGNED NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'WAITING',
    joined_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    offered_until DATETIME(3) NULL,
    reservation_id BIGINT UNSIGNED NULL,
    active_buyer_id BIGINT UNSIGNED GENERATED ALWAYS AS (CASE WHEN status IN ('WAITING','OFFERED') THEN buyer_id END) STORED,
    offered_product_id BIGINT UNSIGNED GENERATED ALWAYS AS (CASE WHEN status='OFFERED' THEN product_id END) STORED,
    UNIQUE KEY uk_waitlist_active_buyer (product_id,active_buyer_id),
    UNIQUE KEY uk_waitlist_offer (offered_product_id),
    UNIQUE KEY uk_waitlist_reservation (reservation_id),
    KEY idx_waitlist_fifo (product_id,status,joined_at,id),
    KEY idx_waitlist_buyer (buyer_id,joined_at,id),
    KEY idx_waitlist_expiry (status,offered_until,product_id),
    FOREIGN KEY (product_id) REFERENCES products(id),
    FOREIGN KEY (buyer_id) REFERENCES users(id),
    FOREIGN KEY (reservation_id) REFERENCES reservations(id),
    CHECK (status IN ('WAITING','OFFERED','CLAIMED','EXPIRED','WITHDRAWN','CLOSED')),
    CHECK (status <> 'OFFERED' OR offered_until IS NOT NULL),
    CHECK ((status='CLAIMED') = (reservation_id IS NOT NULL))
) ENGINE=InnoDB;

ALTER TABLE trade_arrangements
    ADD COLUMN handover_end_at DATETIME(3) NULL,
    ADD CONSTRAINT chk_handover_interval CHECK (handover_end_at IS NULL OR (trade_method='IN_PERSON' AND handover_at IS NOT NULL AND handover_end_at > handover_at)),
    ADD INDEX idx_handover_schedule (status,trade_method,handover_at,handover_end_at);

CREATE TABLE trade_handover_events (
    id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
    arrangement_id BIGINT UNSIGNED NOT NULL,
    actor_id BIGINT UNSIGNED NOT NULL,
    event_type VARCHAR(16) NOT NULL,
    report_id BIGINT UNSIGNED NULL,
    outcome VARCHAR(24) NULL,
    notes VARCHAR(1000) NULL,
    recorded_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    participant_marker BIGINT UNSIGNED GENERATED ALWAYS AS (CASE WHEN event_type <> 'REVIEW' THEN actor_id END) STORED,
    UNIQUE KEY uk_handover_event (arrangement_id,event_type,participant_marker),
    UNIQUE KEY uk_handover_review (report_id),
    FOREIGN KEY (arrangement_id) REFERENCES trade_arrangements(id),
    FOREIGN KEY (actor_id) REFERENCES users(id),
    FOREIGN KEY (report_id) REFERENCES trade_handover_events(id),
    CHECK (event_type IN ('CHECK_IN','NO_SHOW','REVIEW')),
    CHECK ((event_type='REVIEW') = (report_id IS NOT NULL)),
    CHECK (outcome IS NULL OR outcome IN ('SUPPORTED','NOT_SUPPORTED','INSUFFICIENT'))
) ENGINE=InnoDB;

CREATE TABLE reservation_bundles (
    id BIGINT UNSIGNED NOT NULL PRIMARY KEY COMMENT '主预约 ID',
    buyer_id BIGINT UNSIGNED NOT NULL,
    idempotency_key CHAR(36) NOT NULL,
    UNIQUE KEY uk_bundle_client_request (buyer_id,idempotency_key),
    FOREIGN KEY (id) REFERENCES reservations(id),
    FOREIGN KEY (buyer_id) REFERENCES users(id)
) ENGINE=InnoDB;

CREATE TABLE reservation_bundle_items (
    reservation_id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
    bundle_id BIGINT UNSIGNED NOT NULL,
    KEY idx_bundle_items (bundle_id,reservation_id),
    FOREIGN KEY (reservation_id) REFERENCES reservations(id),
    FOREIGN KEY (bundle_id) REFERENCES reservation_bundles(id)
) ENGINE=InnoDB;

ALTER TABLE dispute_cases ADD COLUMN assignment_version INT UNSIGNED NOT NULL DEFAULT 0;
