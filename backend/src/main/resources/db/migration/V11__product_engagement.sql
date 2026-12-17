-- V11-B. Personal lists and anonymous counters have independent lifetimes.
CREATE TABLE product_favorites (
    user_id BIGINT UNSIGNED NOT NULL,
    product_id BIGINT UNSIGNED NOT NULL,
    created_at DATETIME(3) NOT NULL,
    alert_since DATETIME(3) NULL,
    last_alert_at DATETIME(3) NULL,
    pending_notice BIGINT UNSIGNED NULL,
    PRIMARY KEY (user_id, product_id),
    KEY idx_favorite_feed (user_id, created_at, product_id),
    KEY idx_favorite_product (product_id, user_id, alert_since),
    FOREIGN KEY (user_id) REFERENCES users(id),
    FOREIGN KEY (product_id) REFERENCES products(id),
    CHECK (alert_since IS NULL OR alert_since >= created_at)
) ENGINE=InnoDB;

CREATE TABLE product_footprints (
    user_id BIGINT UNSIGNED NOT NULL,
    product_id BIGINT UNSIGNED NOT NULL,
    viewed_at DATETIME(3) NOT NULL,
    PRIMARY KEY (user_id, product_id),
    KEY idx_footprint_feed (user_id, viewed_at, product_id),
    FOREIGN KEY (user_id) REFERENCES users(id),
    FOREIGN KEY (product_id) REFERENCES products(id)
) ENGINE=InnoDB;

CREATE TABLE browsing_preferences (
    user_id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    updated_at DATETIME(3) NOT NULL,
    FOREIGN KEY (user_id) REFERENCES users(id),
    CHECK (enabled IN (0,1))
) ENGINE=InnoDB;

CREATE TABLE product_view_guards (
    product_id BIGINT UNSIGNED NOT NULL,
    viewer_hash BINARY(32) NOT NULL,
    counted_at DATETIME(3) NOT NULL,
    PRIMARY KEY (product_id, viewer_hash),
    KEY idx_guard_expiry (counted_at),
    FOREIGN KEY (product_id) REFERENCES products(id)
) ENGINE=InnoDB;

CREATE TABLE product_activity_daily (
    product_id BIGINT UNSIGNED NOT NULL,
    activity_day DATE NOT NULL,
    views BIGINT UNSIGNED NOT NULL DEFAULT 0,
    additions BIGINT UNSIGNED NOT NULL DEFAULT 0,
    PRIMARY KEY (product_id, activity_day),
    FOREIGN KEY (product_id) REFERENCES products(id),
    CHECK (views + additions > 0)
) ENGINE=InnoDB;

CREATE TABLE search_history (
    user_id BIGINT UNSIGNED NOT NULL,
    keyword VARCHAR(100) NOT NULL,
    searched_at DATETIME(3) NOT NULL,
    PRIMARY KEY (user_id, keyword),
    KEY idx_search_recency (user_id, searched_at, keyword),
    FOREIGN KEY (user_id) REFERENCES users(id),
    CHECK (CHAR_LENGTH(TRIM(keyword)) > 0)
) ENGINE=InnoDB;

CREATE TABLE search_samples (
    keyword VARCHAR(32) NOT NULL,
    searcher_hash BINARY(32) NOT NULL,
    searched_at DATETIME(3) NOT NULL,
    PRIMARY KEY (keyword, searcher_hash),
    KEY idx_search_window (searched_at, keyword),
    CHECK (CHAR_LENGTH(keyword) BETWEEN 2 AND 32)
) ENGINE=InnoDB;

CREATE TABLE product_price_events (
    id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
    product_id BIGINT UNSIGNED NOT NULL,
    old_price DECIMAL(10,2) NULL,
    new_price DECIMAL(10,2) NOT NULL,
    intent_type VARCHAR(16) NOT NULL,
    effective_at DATETIME(3) NOT NULL,
    processed_user_id BIGINT UNSIGNED NOT NULL DEFAULT 0,
    KEY idx_published_prices (product_id, id),
    FOREIGN KEY (product_id) REFERENCES products(id),
    CHECK (new_price >= 0 AND (old_price IS NULL OR old_price >= 0)),
    CHECK (intent_type IN ('SALE','GIFT','EXCHANGE'))
) ENGINE=InnoDB;

-- Reserve the first range for pre-upgrade baselines. No synthetic activity.
INSERT INTO product_price_events(id,product_id,new_price,intent_type,effective_at)
SELECT ROW_NUMBER() OVER (ORDER BY id), id, price, intent_type, COALESCE(published_at,updated_at)
FROM products WHERE listing_status='LISTED' AND audit_status='APPROVED';
