-- V12 application. All chat timestamps are UTC. Attachments share the message transaction.
CREATE TABLE chat_threads (
 id BIGINT UNSIGNED PRIMARY KEY,
 a BIGINT UNSIGNED NOT NULL, b BIGINT UNSIGNED NOT NULL,
 last_seq BIGINT NOT NULL DEFAULT 0,
 bumped DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 UNIQUE KEY uq_pair(a,b), CHECK(a<b), CHECK(last_seq>=0),
 FOREIGN KEY(a) REFERENCES users(id), FOREIGN KEY(b) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE chat_members (
 thread_id BIGINT UNSIGNED NOT NULL, user_id BIGINT UNSIGNED NOT NULL,
 read_seq BIGINT NOT NULL DEFAULT 0, delivered BIGINT NOT NULL DEFAULT 0,
 pinned BOOLEAN NOT NULL DEFAULT FALSE, muted BOOLEAN NOT NULL DEFAULT FALSE,
 hidden BOOLEAN NOT NULL DEFAULT FALSE,
 PRIMARY KEY(thread_id,user_id), KEY ix_inbox(user_id,hidden,pinned,thread_id),
 CHECK(read_seq>=0 AND delivered>=read_seq),
 FOREIGN KEY(thread_id) REFERENCES chat_threads(id), FOREIGN KEY(user_id) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE chat_messages (
 id BIGINT UNSIGNED PRIMARY KEY, thread_id BIGINT UNSIGNED NOT NULL,
 seq BIGINT NOT NULL, author BIGINT UNSIGNED NULL,
 client_key VARCHAR(80) CHARACTER SET ascii COLLATE ascii_bin NOT NULL, fingerprint CHAR(64) NOT NULL,
 kind VARCHAR(12) NOT NULL, body VARCHAR(2000), quote_seq BIGINT,
 product_id BIGINT UNSIGNED, trade_id BIGINT UNSIGNED, card JSON,
 sent DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3), recalled DATETIME(3),
 UNIQUE KEY uq_seq(thread_id,seq), UNIQUE KEY uq_request(thread_id,client_key),
 KEY ix_search(thread_id,kind,sent), KEY ix_sender(author,sent), KEY ix_case(thread_id,trade_id,product_id),
 CHECK(seq>0 AND (quote_seq IS NULL OR quote_seq<seq)),
 CHECK((kind='SYSTEM' AND author IS NULL) OR (kind IN ('TEXT','PRODUCT','IMAGE') AND author IS NOT NULL)),
 CHECK(kind<>'TEXT' OR (body IS NOT NULL AND CHAR_LENGTH(TRIM(body))>0)),
 CHECK(kind<>'PRODUCT' OR (product_id IS NOT NULL AND card IS NOT NULL)),
 FOREIGN KEY(thread_id) REFERENCES chat_threads(id),
 FOREIGN KEY(thread_id,author) REFERENCES chat_members(thread_id,user_id),
 FOREIGN KEY(thread_id,quote_seq) REFERENCES chat_messages(thread_id,seq),
 FOREIGN KEY(product_id) REFERENCES products(id), FOREIGN KEY(trade_id) REFERENCES reservations(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE chat_media (
 message_id BIGINT UNSIGNED PRIMARY KEY, thumb MEDIUMBLOB NOT NULL, original MEDIUMBLOB NOT NULL, sha CHAR(64) NOT NULL,
 CHECK(OCTET_LENGTH(original)>0), FOREIGN KEY(message_id) REFERENCES chat_messages(id)
) ENGINE=InnoDB;

CREATE TABLE chat_settings (
 user_id BIGINT UNSIGNED PRIMARY KEY, audience VARCHAR(12) NOT NULL, images BOOLEAN NOT NULL,
 alerts BOOLEAN NOT NULL, preview BOOLEAN NOT NULL, sound BOOLEAN NOT NULL, receipts BOOLEAN NOT NULL,
 phrases JSON NOT NULL, version INT NOT NULL,
 CHECK(audience IN ('ALL','FOLLOWING','MUTUAL','TRADE')), CHECK(JSON_LENGTH(phrases)<=20),
 FOREIGN KEY(user_id) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE chat_blocks (
 owner BIGINT UNSIGNED NOT NULL, peer BIGINT UNSIGNED NOT NULL, since DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 PRIMARY KEY(owner,peer), CHECK(owner<>peer), FOREIGN KEY(owner) REFERENCES users(id), FOREIGN KEY(peer) REFERENCES users(id)
) ENGINE=InnoDB;

CREATE TABLE chat_events (
 id BIGINT UNSIGNED PRIMARY KEY, recipient BIGINT UNSIGNED NOT NULL,
 event_type VARCHAR(32) NOT NULL, thread_id BIGINT UNSIGNED, seq BIGINT,
 created DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 KEY ix_pending(created,id), FOREIGN KEY(recipient) REFERENCES users(id)
) ENGINE=InnoDB;

CREATE TABLE chat_reports (
 id BIGINT UNSIGNED PRIMARY KEY, thread_id BIGINT UNSIGNED NOT NULL,
 reporter BIGINT UNSIGNED NOT NULL, accused BIGINT UNSIGNED NOT NULL,
 category VARCHAR(20) NOT NULL, reason VARCHAR(800) NOT NULL, dedupe CHAR(64) NOT NULL UNIQUE,
 state VARCHAR(16) NOT NULL DEFAULT 'PENDING', assigned BIGINT UNSIGNED,
 decision VARCHAR(800), version INT NOT NULL DEFAULT 0,
 created DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 KEY ix_queue(state,created,id), KEY ix_my_cases(reporter,created),
 CHECK(state IN ('PENDING','PROCESSING','RESOLVED','DISMISSED','DUPLICATE','MORE')),
 CHECK(reporter<>accused AND (assigned IS NULL OR assigned NOT IN(reporter,accused))),
 FOREIGN KEY(thread_id,reporter) REFERENCES chat_members(thread_id,user_id),
 FOREIGN KEY(thread_id,accused) REFERENCES chat_members(thread_id,user_id),
 FOREIGN KEY(assigned) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE chat_records (
 id BIGINT UNSIGNED PRIMARY KEY, message_id BIGINT UNSIGNED NOT NULL, report_id BIGINT UNSIGNED,
 evidence_id BIGINT UNSIGNED, snapshot TEXT NOT NULL, digest CHAR(64) NOT NULL,
 UNIQUE KEY uq_report_record(report_id,message_id), UNIQUE KEY uq_evidence_record(evidence_id,message_id),
 CHECK((report_id IS NULL) <> (evidence_id IS NULL)),
 FOREIGN KEY(message_id) REFERENCES chat_messages(id), FOREIGN KEY(report_id) REFERENCES chat_reports(id),
 FOREIGN KEY(evidence_id) REFERENCES evidences(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE chat_audit (
 id BIGINT UNSIGNED PRIMARY KEY, actor BIGINT UNSIGNED NOT NULL,
 purpose VARCHAR(32) NOT NULL, report_id BIGINT UNSIGNED, evidence_id BIGINT UNSIGNED,
 created DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 CHECK((report_id IS NULL) <> (evidence_id IS NULL)),
 FOREIGN KEY(actor) REFERENCES users(id), FOREIGN KEY(report_id) REFERENCES chat_reports(id),
 FOREIGN KEY(evidence_id) REFERENCES evidences(id)
) ENGINE=InnoDB;
