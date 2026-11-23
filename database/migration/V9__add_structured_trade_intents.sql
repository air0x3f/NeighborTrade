-- Approved structured trade intents only. V1-V8 and existing field widths stay unchanged.
ALTER TABLE products
    ADD COLUMN intent_type VARCHAR(16) NOT NULL DEFAULT 'SALE' COMMENT 'SALE/GIFT/EXCHANGE',
    ADD COLUMN exchange_terms VARCHAR(2000) NULL COMMENT 'Seller exchange conditions captured with product facts';
UPDATE products SET intent_type='GIFT' WHERE price=0;
ALTER TABLE products ADD CONSTRAINT chk_products_trade_intent CHECK (
    intent_type IN ('SALE','GIFT','EXCHANGE')
    AND (intent_type<>'GIFT' OR price=0)
    AND (intent_type<>'EXCHANGE' OR (exchange_terms IS NOT NULL AND CHAR_LENGTH(TRIM(exchange_terms))>0))
);
ALTER TABLE reservation_snapshots
    ADD COLUMN intent_type VARCHAR(16) NOT NULL DEFAULT 'SALE' COMMENT 'SALE/GIFT/EXCHANGE',
    ADD COLUMN exchange_terms VARCHAR(2000) NULL COMMENT 'Seller exchange conditions captured with product facts';
UPDATE reservation_snapshots SET intent_type='GIFT' WHERE price=0;
ALTER TABLE reservation_snapshots ADD CONSTRAINT chk_reservation_snapshots_trade_intent CHECK (
    intent_type IN ('SALE','GIFT','EXCHANGE')
    AND (intent_type<>'GIFT' OR price=0)
    AND (intent_type<>'EXCHANGE' OR (exchange_terms IS NOT NULL AND CHAR_LENGTH(TRIM(exchange_terms))>0))
);
ALTER TABLE exchange_snapshots
    ADD COLUMN intent_type VARCHAR(16) NOT NULL DEFAULT 'SALE' COMMENT 'SALE/GIFT/EXCHANGE',
    ADD COLUMN exchange_terms VARCHAR(2000) NULL COMMENT 'Seller exchange conditions captured with product facts';
UPDATE exchange_snapshots SET intent_type='GIFT' WHERE price=0;
ALTER TABLE exchange_snapshots ADD CONSTRAINT chk_exchange_snapshots_trade_intent CHECK (
    intent_type IN ('SALE','GIFT','EXCHANGE')
    AND (intent_type<>'GIFT' OR price=0)
    AND (intent_type<>'EXCHANGE' OR (exchange_terms IS NOT NULL AND CHAR_LENGTH(TRIM(exchange_terms))>0))
);
