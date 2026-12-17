-- V11-C: new windows are opened by the completion transaction only.
CREATE TABLE community_profiles (
 user_id BIGINT UNSIGNED PRIMARY KEY,
 bio VARCHAR(300) NOT NULL DEFAULT '',
 signature VARCHAR(80) NOT NULL DEFAULT '',
 province VARCHAR(32) NOT NULL DEFAULT '',
 city VARCHAR(32) NOT NULL DEFAULT '',
 area VARCHAR(60) NOT NULL DEFAULT '',
 interests VARCHAR(400) NOT NULL DEFAULT '',
 preference VARCHAR(16) NOT NULL DEFAULT 'ALL',
 show_bio BOOLEAN NOT NULL DEFAULT 0,
 show_city BOOLEAN NOT NULL DEFAULT 0,
 show_signature BOOLEAN NOT NULL DEFAULT 0,
 show_interests BOOLEAN NOT NULL DEFAULT 0,
 show_following_count BOOLEAN NOT NULL DEFAULT 0,
 show_fan_count BOOLEAN NOT NULL DEFAULT 0,
 show_following BOOLEAN NOT NULL DEFAULT 0,
 show_fans BOOLEAN NOT NULL DEFAULT 0,
 notify_fans BOOLEAN NOT NULL DEFAULT 1,
 notify_items BOOLEAN NOT NULL DEFAULT 1,
 anonymous_reviews BOOLEAN NOT NULL DEFAULT 1,
 public_reviews BOOLEAN NOT NULL DEFAULT 0,
 updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
 FOREIGN KEY(user_id) REFERENCES users(id),
 CHECK(preference IN ('ALL','SALE','EXCHANGE','GIFT')),
 CHECK(show_bio IN (0,1) AND show_city IN (0,1) AND show_signature IN (0,1) AND show_interests IN (0,1)
 AND show_following_count IN (0,1) AND show_fan_count IN (0,1) AND show_following IN (0,1) AND show_fans IN (0,1)
 AND notify_fans IN (0,1) AND notify_items IN (0,1) AND anonymous_reviews IN (0,1) AND public_reviews IN (0,1))
) ENGINE=InnoDB;
CREATE TABLE avatar_versions (
 id BIGINT UNSIGNED PRIMARY KEY,
 user_id BIGINT UNSIGNED NOT NULL,
 object_key VARCHAR(160) NOT NULL UNIQUE,
 state VARCHAR(16) NOT NULL,
 reason VARCHAR(300),
 moderator_id BIGINT UNSIGNED,
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 audited_at DATETIME(3),
 cleaned_at DATETIME(3),
 active_slot VARCHAR(16) GENERATED ALWAYS AS (IF(state IN ('PENDING','APPROVED'),state,NULL)) STORED,
 UNIQUE KEY uq_avatar_slot(user_id,active_slot),
 KEY idx_avatar_queue(state,id),
 KEY idx_avatar_history(user_id,id),
 FOREIGN KEY(user_id) REFERENCES users(id),
 FOREIGN KEY(moderator_id) REFERENCES users(id),
 CHECK(state IN ('PENDING','APPROVED','REJECTED','REPLACED','REMOVED')),
 CHECK(state<>'REJECTED' OR (reason IS NOT NULL AND CHAR_LENGTH(TRIM(reason))>0))
) ENGINE=InnoDB;
CREATE TABLE user_follows (
 follower_id BIGINT UNSIGNED NOT NULL,
 target_id BIGINT UNSIGNED NOT NULL,
 followed_at DATETIME(3) NOT NULL,
 active BOOLEAN NOT NULL,
 notify_items BOOLEAN NOT NULL DEFAULT 0,
 last_fan_notice DATETIME(3),
 PRIMARY KEY(follower_id,target_id),
 KEY idx_following_feed(follower_id,active,followed_at,target_id),
 KEY idx_fans_feed(target_id,active,followed_at,follower_id),
 KEY idx_fan_batch(target_id,active,notify_items,follower_id),
 FOREIGN KEY(follower_id) REFERENCES users(id),
 FOREIGN KEY(target_id) REFERENCES users(id),
 CHECK(follower_id<>target_id),
 CHECK(active IN (0,1) AND notify_items IN (0,1) AND (active OR NOT notify_items))
) ENGINE=InnoDB;
CREATE TABLE community_publications (
 product_id BIGINT UNSIGNED PRIMARY KEY,
 seller_id BIGINT UNSIGNED NOT NULL,
 published_at DATETIME(3) NOT NULL,
 processed_user_id BIGINT UNSIGNED NOT NULL DEFAULT 0,
 KEY idx_publication_feed(seller_id,published_at,product_id),
 FOREIGN KEY(product_id) REFERENCES products(id),
 FOREIGN KEY(seller_id) REFERENCES users(id)
) ENGINE=InnoDB;
INSERT INTO community_publications(product_id,seller_id,published_at)
 SELECT p.id,p.seller_id,COALESCE(MIN(e.effective_at),p.published_at)
 FROM products p LEFT JOIN product_price_events e ON e.product_id=p.id
 WHERE p.published_at IS NOT NULL OR e.id IS NOT NULL GROUP BY p.id,p.seller_id,p.published_at;

CREATE TABLE review_windows (
 reservation_id BIGINT UNSIGNED PRIMARY KEY,
 due_at DATETIME(3) NOT NULL,
 unlocked_at DATETIME(3),
 KEY idx_review_due(unlocked_at,due_at),
 FOREIGN KEY(reservation_id) REFERENCES reservations(id) ON DELETE CASCADE
) ENGINE=InnoDB;
CREATE TABLE review_details (
 review_id BIGINT UNSIGNED PRIMARY KEY,
 accuracy TINYINT,
 condition_match TINYINT,
 communication TINYINT,
 punctuality TINYINT,
 fulfillment TINYINT,
 tags VARCHAR(240) NOT NULL DEFAULT '',
 anonymous BOOLEAN NOT NULL,
 public_body BOOLEAN NOT NULL,
 hidden_at DATETIME(3),
 moderator_id BIGINT UNSIGNED,
 reason VARCHAR(300),
 FOREIGN KEY(review_id) REFERENCES reviews(id) ON DELETE CASCADE,
 FOREIGN KEY(moderator_id) REFERENCES users(id),
 CHECK(accuracy BETWEEN 1 AND 5),
 CHECK(condition_match BETWEEN 1 AND 5),
 CHECK(communication BETWEEN 1 AND 5),
 CHECK(punctuality BETWEEN 1 AND 5),
 CHECK(fulfillment BETWEEN 1 AND 5),
 CHECK(anonymous IN (0,1) AND public_body IN (0,1)),
 CHECK(hidden_at IS NULL OR (moderator_id IS NOT NULL AND reason IS NOT NULL AND CHAR_LENGTH(TRIM(reason))>0))
) ENGINE=InnoDB;
CREATE TABLE review_messages (
 review_id BIGINT UNSIGNED NOT NULL,
 kind VARCHAR(10) NOT NULL,
 author_id BIGINT UNSIGNED NOT NULL,
 body VARCHAR(500) NOT NULL,
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 PRIMARY KEY(review_id,kind),
 FOREIGN KEY(review_id) REFERENCES reviews(id) ON DELETE CASCADE,
 FOREIGN KEY(author_id) REFERENCES users(id),
 CHECK(kind IN ('REPLY','ADDENDUM')),
 CHECK(CHAR_LENGTH(TRIM(body)) BETWEEN 1 AND 500)
) ENGINE=InnoDB;
