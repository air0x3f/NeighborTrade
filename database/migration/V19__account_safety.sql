-- Account lifecycle. UTC. No raw tokens, network addresses or device fingerprints.
CREATE TABLE account_sessions (
 jti CHAR(36) PRIMARY KEY, user_id BIGINT UNSIGNED NOT NULL, device VARCHAR(40) NOT NULL,
 issued_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3), expires_at DATETIME(3) NOT NULL,
 verified_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3), revoked_at DATETIME(3),
 INDEX(user_id,issued_at), INDEX(expires_at), FOREIGN KEY(user_id) REFERENCES users(id)
) ENGINE=InnoDB;
CREATE TABLE account_verified_emails (
 user_id BIGINT UNSIGNED PRIMARY KEY, email VARCHAR(254) NOT NULL UNIQUE,
 verified_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3), FOREIGN KEY(user_id) REFERENCES users(id)
) ENGINE=InnoDB;
CREATE TABLE account_challenges (
 digest CHAR(64) PRIMARY KEY, user_id BIGINT UNSIGNED NOT NULL, purpose VARCHAR(12) NOT NULL,
 destination_hash CHAR(64) NOT NULL, created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 expires_at DATETIME(3) NOT NULL, used_at DATETIME(3), attempts INT NOT NULL DEFAULT 0,
 INDEX(user_id,purpose,created_at), INDEX(expires_at), FOREIGN KEY(user_id) REFERENCES users(id),
 CHECK(purpose IN ('VERIFY','RESET'))
) ENGINE=InnoDB;
CREATE TABLE account_privacy (
 user_id BIGINT UNSIGNED PRIMARY KEY, preferences JSON NOT NULL, version BIGINT NOT NULL DEFAULT 1,
 FOREIGN KEY(user_id) REFERENCES users(id)
) ENGINE=InnoDB;
CREATE TABLE account_closures (
 id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY, user_id BIGINT UNSIGNED NOT NULL,
 state VARCHAR(16) NOT NULL, requested_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 due_at DATETIME(3) NOT NULL, finished_at DATETIME(3),
 active_owner BIGINT UNSIGNED GENERATED ALWAYS AS (IF(state IN ('WAITING','BLOCKED'),user_id,NULL)) STORED UNIQUE,
 INDEX(state,due_at), INDEX(user_id,id), FOREIGN KEY(user_id) REFERENCES users(id),
 CHECK(state IN ('WAITING','BLOCKED','WITHDRAWN','CLOSED'))
) ENGINE=InnoDB;
CREATE TABLE account_cleanup_items (
 id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY, closure_id BIGINT UNSIGNED NOT NULL,
 resource_kind VARCHAR(32) NOT NULL, state VARCHAR(16) NOT NULL, attempts INT NOT NULL DEFAULT 0,
 reason VARCHAR(64), retry_at DATETIME(3), lease_until DATETIME(3), finished_at DATETIME(3),
 UNIQUE(closure_id,resource_kind), INDEX(state,retry_at), FOREIGN KEY(closure_id) REFERENCES account_closures(id),
 CHECK(state IN ('PENDING','HELD','DONE','FAILED'))
) ENGINE=InnoDB;
CREATE TABLE account_risk_cases (
 id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY, user_id BIGINT UNSIGNED NOT NULL,
 signal_code VARCHAR(40) NOT NULL, event_key CHAR(64) NOT NULL UNIQUE, state VARCHAR(16) NOT NULL,
 reviewer BIGINT UNSIGNED, created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 expires_at DATETIME(3) NOT NULL, INDEX(state,expires_at), INDEX(user_id,id),
 FOREIGN KEY(user_id) REFERENCES users(id), FOREIGN KEY(reviewer) REFERENCES users(id),
 CHECK(state IN ('OPEN','WARNED','APPEALED','REVERSED','UPHELD'))
) ENGINE=InnoDB;
CREATE TABLE account_risk_reviews (
 case_id BIGINT UNSIGNED NOT NULL, seq INT NOT NULL, actor BIGINT UNSIGNED NOT NULL,
 decision VARCHAR(16) NOT NULL, reason VARCHAR(300) NOT NULL, created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 PRIMARY KEY(case_id,seq), FOREIGN KEY(case_id) REFERENCES account_risk_cases(id), FOREIGN KEY(actor) REFERENCES users(id)
) ENGINE=InnoDB;
