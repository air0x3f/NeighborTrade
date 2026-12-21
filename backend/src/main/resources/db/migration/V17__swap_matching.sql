CREATE TABLE swap_wishes (
 user_id BIGINT UNSIGNED PRIMARY KEY,
 revision INT NOT NULL,
 enabled BOOLEAN NOT NULL,
 notify_me BOOLEAN NOT NULL,
 next_scan DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 demand_id BIGINT UNSIGNED NULL,
 demand_version INT,
 criteria JSON NOT NULL,
 INDEX ix_wish_due(enabled,notify_me,next_scan,user_id),
 INDEX ix_wish_active(enabled,user_id),
 FOREIGN KEY(user_id) REFERENCES users(id),
 FOREIGN KEY(demand_id) REFERENCES demands(id)
) ENGINE=InnoDB;

CREATE TABLE swap_choices (
 user_id BIGINT UNSIGNED NOT NULL,
 product_id BIGINT UNSIGNED NOT NULL,
 revision BIGINT NOT NULL,
 PRIMARY KEY(user_id,product_id),
 FOREIGN KEY(user_id) REFERENCES swap_wishes(user_id),
 FOREIGN KEY(product_id) REFERENCES products(id)
) ENGINE=InnoDB;

CREATE TABLE swap_feedback (
 user_id BIGINT UNSIGNED NOT NULL,
 fingerprint CHAR(64) NOT NULL,
 decision VARCHAR(10) NOT NULL DEFAULT 'OPEN' CHECK(decision IN ('OPEN','SAVE','IGNORE')),
 reminded BOOLEAN NOT NULL DEFAULT FALSE,
 PRIMARY KEY(user_id,fingerprint),
 FOREIGN KEY(user_id) REFERENCES users(id)
) ENGINE=InnoDB;

ALTER TABLE exchange_proposals
 ADD previous_id BIGINT UNSIGNED NULL UNIQUE,
 ADD chain_id BIGINT UNSIGNED NULL,
 ADD turn INT NOT NULL DEFAULT 1,
 ADD preference VARCHAR(4) NULL CHECK(preference IN ('ANY','MAIL','MEET')),
 ADD duration_hours INT NULL CHECK(duration_hours BETWEEN 1 AND 72),
 ADD INDEX ix_exchange_chain(chain_id,turn),
 ADD FOREIGN KEY(previous_id) REFERENCES exchange_proposals(id);

ALTER TABLE exchange_snapshots
 ADD revision BIGINT NULL,
 ADD promised_mode VARCHAR(4) NULL,
 ADD leg_id BIGINT UNSIGNED NULL UNIQUE,
 ADD FOREIGN KEY(leg_id) REFERENCES reservations(id),
 ADD UNIQUE KEY uk_exchange_item(proposal_id,product_id);
ALTER TABLE exchange_snapshots DROP INDEX uk_exchange_snapshots_reservation;
