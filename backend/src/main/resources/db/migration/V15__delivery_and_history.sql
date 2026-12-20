-- NULL on pre-upgrade listings and agreements means unconfirmed.
ALTER TABLE products ADD delivery_mode VARCHAR(8),
 ADD CHECK(delivery_mode IN ('ANY','MEET','MAIL'));
ALTER TABLE reservations ADD delivery_mode VARCHAR(8),
 ADD delivery_unknown BOOLEAN NOT NULL DEFAULT TRUE,
 ADD CHECK(delivery_mode IN ('ANY','MEET','MAIL'));
ALTER TABLE exchange_proposals ADD offered_revision BIGINT, ADD target_revision BIGINT;
CREATE INDEX ix_listing_history ON listing_prices(product_id,published,revision);
CREATE INDEX ix_reply_history ON demand_replies(demand_id,created,id);
CREATE INDEX ix_reply_person ON demand_replies(demand_id,responder,created,id);
