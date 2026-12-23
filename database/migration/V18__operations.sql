-- Operational records. Times are UTC; no backfill of historical activity.
INSERT INTO roles(id,role_code,role_name,is_system) VALUES(17,'OPERATOR','运营人员',1);

CREATE TABLE ops_catalog (
 singleton TINYINT PRIMARY KEY CHECK(singleton=1), revision INT NOT NULL
) ENGINE=InnoDB;
INSERT INTO ops_catalog VALUES(1,1);

CREATE TABLE ops_content (
 id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
 kind ENUM('NOTICE','FEATURE','EVENT') NOT NULL,
 title VARCHAR(80) NOT NULL, body VARCHAR(1000) NOT NULL,
 audience ENUM('ALL','USER','OPERATOR','AUDITOR','ADMIN') NOT NULL,
 space_id BIGINT UNSIGNED, spot_id BIGINT UNSIGNED, product_id BIGINT UNSIGNED,
 starts DATETIME(3) NOT NULL, ends DATETIME(3) NOT NULL,
 weight INT NOT NULL, capacity INT NOT NULL,
 state ENUM('DRAFT','LIVE','WITHDRAWN') NOT NULL DEFAULT 'DRAFT',
 revision INT NOT NULL DEFAULT 1, author BIGINT UNSIGNED NOT NULL,
 FOREIGN KEY(author) REFERENCES users(id), FOREIGN KEY(space_id) REFERENCES local_spaces(id),
 FOREIGN KEY(spot_id) REFERENCES public_spots(id), FOREIGN KEY(product_id) REFERENCES products(id),
 CHECK(ends>starts), CHECK(weight BETWEEN 0 AND 999),
 CHECK(kind<>'EVENT' OR (capacity BETWEEN 1 AND 10000 AND space_id IS NOT NULL AND spot_id IS NOT NULL)),
 INDEX ix_feed(state,kind,ends,starts), INDEX ix_owner(author,id)
) ENGINE=InnoDB;

CREATE TABLE ops_participation (
 content_id BIGINT UNSIGNED NOT NULL, user_id BIGINT UNSIGNED NOT NULL,
 state ENUM('READ','JOINED','LEFT') NOT NULL, revision INT NOT NULL DEFAULT 1,
 changed DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
 PRIMARY KEY(content_id,user_id), INDEX ix_seats(content_id,state),
 FOREIGN KEY(content_id) REFERENCES ops_content(id), FOREIGN KEY(user_id) REFERENCES users(id)
) ENGINE=InnoDB;

CREATE TABLE ops_reports (
 id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY, reporter BIGINT UNSIGNED NOT NULL,
 subject BIGINT UNSIGNED NOT NULL, product_id BIGINT UNSIGNED,
 object_id BIGINT UNSIGNED GENERATED ALWAYS AS (IFNULL(product_id,0)) STORED,
 reason VARCHAR(500) NOT NULL, assigned BIGINT UNSIGNED, previous_owner BIGINT UNSIGNED,
 state ENUM('OPEN','CLAIMED','CLOSED','APPEAL') NOT NULL DEFAULT 'OPEN',
 decision VARCHAR(500), appeal VARCHAR(500), final_note VARCHAR(500),
 created DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3), resolved DATETIME(3),
 revision INT NOT NULL DEFAULT 1,
 UNIQUE KEY uq_report(reporter,subject,object_id), CHECK(reporter<>subject),
 FOREIGN KEY(reporter) REFERENCES users(id), FOREIGN KEY(subject) REFERENCES users(id),
 FOREIGN KEY(product_id) REFERENCES products(id), FOREIGN KEY(assigned) REFERENCES users(id),
 FOREIGN KEY(previous_owner) REFERENCES users(id), INDEX ix_inbox(state,id), INDEX ix_report_time(created)
) ENGINE=InnoDB;

CREATE TABLE ops_commands (
 actor BIGINT UNSIGNED NOT NULL, request_id CHAR(36) NOT NULL, fingerprint CHAR(64) NOT NULL,
 action_code VARCHAR(32) NOT NULL, target BIGINT UNSIGNED NOT NULL, summary VARCHAR(255) NOT NULL,
 result_id BIGINT UNSIGNED NOT NULL, happened DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 PRIMARY KEY(actor,request_id), INDEX ix_trace(action_code,target,happened),
 FOREIGN KEY(actor) REFERENCES users(id)
) ENGINE=InnoDB;

CREATE TABLE ops_downloads (
 ticket CHAR(36) PRIMARY KEY, actor BIGINT UNSIGNED NOT NULL, expires DATETIME(3) NOT NULL,
 scope_text VARCHAR(240) NOT NULL, format_code ENUM('csv','xlsx') NOT NULL, payload MEDIUMBLOB NOT NULL,
 FOREIGN KEY(actor) REFERENCES users(id), INDEX ix_expiry(expires)
) ENGINE=InnoDB;
