-- Product V13. UTC timestamps and CNY amounts. Historical listings opt out.
ALTER TABLE products
 ADD trade_version BIGINT NOT NULL DEFAULT 1,
 ADD negotiable BOOLEAN NOT NULL DEFAULT FALSE,
 ADD bundle_offer BOOLEAN NOT NULL DEFAULT FALSE,
 ADD min_offer DECIMAL(10,2),
 ADD offer_note VARCHAR(240),
 ADD CHECK(trade_version>0),
 ADD CHECK((negotiable=0 AND min_offer IS NULL AND bundle_offer=0) OR
 (negotiable=1 AND intent_type='SALE' AND price>0 AND (min_offer IS NULL OR min_offer>0 AND min_offer<=price)));

CREATE TABLE listing_prices (
 product_id BIGINT UNSIGNED NOT NULL,
 revision BIGINT NOT NULL,
 price DECIMAL(10,2) NOT NULL CHECK(price>=0),
 published DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 PRIMARY KEY(product_id,revision),
 FOREIGN KEY(product_id) REFERENCES products(id)
) ENGINE=InnoDB;

CREATE TABLE demands (
 id BIGINT UNSIGNED PRIMARY KEY,
 owner_id BIGINT UNSIGNED NOT NULL,
 kind VARCHAR(8) NOT NULL CHECK(kind IN ('BUY','SWAP')),
 state VARCHAR(20) NOT NULL CHECK(state IN ('DRAFT','PENDING_REVIEW','REJECTED','PUBLISHED','PAUSED','FULFILLED','EXPIRED','CLOSED')),
 revision INT NOT NULL DEFAULT 1,
 title VARCHAR(100) NOT NULL,
 category_id BIGINT UNSIGNED NOT NULL,
 details VARCHAR(1200) NOT NULL,
 brand VARCHAR(50), model_name VARCHAR(80), quality VARCHAR(30),
 province VARCHAR(30), city VARCHAR(30), area_name VARCHAR(40),
 delivery VARCHAR(12) NOT NULL CHECK(delivery IN ('ANY','MEET','MAIL')),
 budget_min DECIMAL(10,2),budget_max DECIMAL(10,2),
 quantity INT NOT NULL CHECK(quantity BETWEEN 1 AND 99),
 offered_id BIGINT UNSIGNED, offered_version BIGINT,
 expires DATETIME(3) NOT NULL,
 published DATETIME(3), created DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 reason VARCHAR(300),
 photo MEDIUMBLOB, mime VARCHAR(30),
 CHECK((kind='BUY' AND offered_id IS NULL AND budget_max IS NOT NULL AND budget_max>0 AND
  (budget_min IS NULL OR budget_min BETWEEN 0 AND budget_max)) OR
  (kind='SWAP' AND offered_id IS NOT NULL AND offered_version IS NOT NULL AND quantity=1 AND budget_max IS NULL AND budget_min IS NULL)),
 FOREIGN KEY(owner_id) REFERENCES users(id), FOREIGN KEY(category_id) REFERENCES categories(id),
 FOREIGN KEY(offered_id) REFERENCES products(id),
 INDEX ix_demand_list(state,kind,published,id), INDEX ix_demand_due(state,expires),
 INDEX ix_match(state,category_id,city,budget_max), INDEX ix_post(owner_id,created)
) ENGINE=InnoDB;

CREATE TABLE demand_history (
 id BIGINT UNSIGNED PRIMARY KEY,demand_id BIGINT UNSIGNED NOT NULL,
 actor BIGINT UNSIGNED, action VARCHAR(30) NOT NULL, note VARCHAR(300),
 happened DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 FOREIGN KEY(demand_id) REFERENCES demands(id), FOREIGN KEY(actor) REFERENCES users(id)
) ENGINE=InnoDB;

CREATE TABLE demand_replies (
 id BIGINT UNSIGNED PRIMARY KEY,demand_id BIGINT UNSIGNED NOT NULL,
 revision INT NOT NULL,responder BIGINT UNSIGNED NOT NULL,
 product_id BIGINT UNSIGNED NOT NULL, product_version BIGINT NOT NULL,
 note VARCHAR(300), state VARCHAR(16) NOT NULL CHECK(state IN ('SENT','REJECTED','WITHDRAWN','LINKED','INVALIDATED')),
 trade_id BIGINT UNSIGNED UNIQUE, proposal_id BIGINT UNSIGNED UNIQUE,
 created DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 UNIQUE(demand_id,revision,product_id), INDEX ix_mine(responder,created),
 FOREIGN KEY(demand_id) REFERENCES demands(id), FOREIGN KEY(responder) REFERENCES users(id),
 FOREIGN KEY(product_id) REFERENCES products(id), FOREIGN KEY(trade_id) REFERENCES reservations(id),
 FOREIGN KEY(proposal_id) REFERENCES exchange_proposals(id)
) ENGINE=InnoDB;

CREATE TABLE negotiations (
 id BIGINT UNSIGNED PRIMARY KEY,buyer BIGINT UNSIGNED NOT NULL,seller BIGINT UNSIGNED NOT NULL,
 products_key VARCHAR(110) CHARACTER SET ascii NOT NULL,
 state VARCHAR(16) NOT NULL CHECK(state IN ('ACTIVE','ACCEPTED','REJECTED','WITHDRAWN','EXPIRED','INVALIDATED','CLOSED')),
 active_set VARCHAR(110) GENERATED ALWAYS AS(IF(state='ACTIVE',products_key,NULL)) STORED,
 revision INT NOT NULL DEFAULT 1, turn INT NOT NULL CHECK(turn BETWEEN 1 AND 10),
 original DECIMAL(12,2) NOT NULL,
 latest DECIMAL(12,2) NOT NULL, CHECK(latest>0 AND latest<original),
 recipient BIGINT UNSIGNED NOT NULL,
 expires DATETIME(3) NOT NULL, deadline DATETIME(3) NOT NULL,
 created DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 changed DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 closed_by BIGINT UNSIGNED, reason VARCHAR(240),
 trade_id BIGINT UNSIGNED UNIQUE, reply_id BIGINT UNSIGNED,
 CHECK(buyer<>seller AND recipient IN (buyer,seller)),
 CHECK((state='ACCEPTED')=(trade_id IS NOT NULL)), CHECK(expires<=deadline),
 FOREIGN KEY(buyer) REFERENCES users(id), FOREIGN KEY(seller) REFERENCES users(id),
 FOREIGN KEY(trade_id) REFERENCES reservations(id), FOREIGN KEY(reply_id) REFERENCES demand_replies(id),
 FOREIGN KEY(closed_by) REFERENCES users(id),
 UNIQUE(buyer,active_set), INDEX ix_buyer(buyer,changed,id), INDEX ix_seller(seller,changed,id),
 INDEX ix_pending(recipient,state,expires), INDEX ix_expire(state,expires)
) ENGINE=InnoDB;

CREATE TABLE negotiation_items (
 deal_id BIGINT UNSIGNED NOT NULL,product_id BIGINT UNSIGNED NOT NULL,
 revision BIGINT NOT NULL,title VARCHAR(160) NOT NULL,
 price DECIMAL(10,2) NOT NULL CHECK(price>=0),
 final_price DECIMAL(10,2),trade_leg BIGINT UNSIGNED UNIQUE,
 CHECK(final_price IS NULL OR final_price BETWEEN 0 AND price),
 CHECK((trade_leg IS NULL)=(final_price IS NULL)),
 PRIMARY KEY(deal_id,product_id),INDEX ix_deal_product(product_id,revision),
 FOREIGN KEY(deal_id) REFERENCES negotiations(id), FOREIGN KEY(product_id) REFERENCES products(id),
 FOREIGN KEY(trade_leg) REFERENCES reservations(id)
) ENGINE=InnoDB;

CREATE TABLE offer_rounds (
 deal_id BIGINT UNSIGNED NOT NULL,turn INT NOT NULL CHECK(turn BETWEEN 1 AND 10),
 author BIGINT UNSIGNED NOT NULL, amount DECIMAL(12,2) NOT NULL CHECK(amount>0),
 note VARCHAR(240),sent DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),expires DATETIME(3) NOT NULL,
 state VARCHAR(16) NOT NULL CHECK(state IN ('PENDING','COUNTERED','ACCEPTED','REJECTED','WITHDRAWN','EXPIRED','INVALIDATED','CLOSED')),
 pending BIGINT UNSIGNED GENERATED ALWAYS AS(IF(state='PENDING',deal_id,NULL)) STORED UNIQUE,
 PRIMARY KEY(deal_id,turn),FOREIGN KEY(deal_id) REFERENCES negotiations(id), FOREIGN KEY(author) REFERENCES users(id),
 INDEX ix_author(author,sent)
) ENGINE=InnoDB;

CREATE TABLE offer_commands (
 actor BIGINT UNSIGNED NOT NULL,request_id CHAR(36) NOT NULL, fingerprint CHAR(64) NOT NULL,
 deal_id BIGINT UNSIGNED NOT NULL, revision INT NOT NULL,
 happened DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 PRIMARY KEY(actor,request_id), UNIQUE(deal_id,revision),
 FOREIGN KEY(deal_id) REFERENCES negotiations(id), FOREIGN KEY(actor) REFERENCES users(id)
) ENGINE=InnoDB;

ALTER TABLE chat_messages ADD deal_id BIGINT UNSIGNED, ADD deal_turn INT, ADD demand_id BIGINT UNSIGNED,
 ADD CONSTRAINT fk_message_round FOREIGN KEY(deal_id,deal_turn) REFERENCES offer_rounds(deal_id,turn),
 ADD FOREIGN KEY(demand_id) REFERENCES demands(id),
 ADD CHECK((deal_id IS NULL AND deal_turn IS NULL AND demand_id IS NULL) OR
 (kind='SYSTEM' AND ((demand_id IS NOT NULL AND deal_id IS NULL AND deal_turn IS NULL) OR
 (demand_id IS NULL AND deal_id IS NOT NULL AND deal_turn IS NOT NULL))));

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
            'SYSTEM', 'NEGOTIATION', 'DEMAND', 'EXCHANGE', 'REEXAMINATION', 'ACCOUNT_ASSOCIATION_REEXAMINATION'));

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
            'SYSTEM', 'NEGOTIATION', 'DEMAND', 'EXCHANGE', 'REEXAMINATION', 'ACCOUNT_ASSOCIATION_REEXAMINATION'));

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
            'SYSTEM', 'NEGOTIATION', 'DEMAND', 'EXCHANGE', 'REEXAMINATION', 'ACCOUNT_ASSOCIATION_REEXAMINATION'));
