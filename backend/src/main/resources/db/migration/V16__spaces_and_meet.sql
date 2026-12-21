CREATE TABLE local_spaces (
 id BIGINT UNSIGNED PRIMARY KEY, name VARCHAR(80) NOT NULL, kind ENUM('SCHOOL','CAMPUS','ESTATE') NOT NULL,
 area VARCHAR(80) NOT NULL, description VARCHAR(500) NOT NULL, lat DECIMAL(9,6) NOT NULL, lng DECIMAL(9,6) NOT NULL,
 active BOOLEAN NOT NULL, revision INT NOT NULL DEFAULT 1, INDEX ix_space_bounds(active,lat,lng),
 CHECK(lat BETWEEN -90 AND 90 AND lng BETWEEN -180 AND 180)
);
CREATE TABLE space_members (
 space_id BIGINT UNSIGNED NOT NULL, user_id BIGINT UNSIGNED NOT NULL,
 state ENUM('PENDING','JOINED','REJECTED','LEFT') NOT NULL,
 verification ENUM('NONE','PENDING','APPROVED','REJECTED') NOT NULL DEFAULT 'NONE',
 evidence VARCHAR(120), preferred BOOLEAN NOT NULL DEFAULT FALSE, revision INT NOT NULL DEFAULT 1,
 PRIMARY KEY(space_id,user_id), KEY ix_member(user_id,state,preferred),
 FOREIGN KEY(space_id) REFERENCES local_spaces(id), FOREIGN KEY(user_id) REFERENCES users(id)
);
CREATE TABLE public_spots (
 id BIGINT UNSIGNED PRIMARY KEY, space_id BIGINT UNSIGNED NOT NULL, name VARCHAR(80) NOT NULL,
 location VARCHAR(120) NOT NULL, opens TIME NOT NULL, closes TIME NOT NULL, accessibility VARCHAR(160) NOT NULL,
 active BOOLEAN NOT NULL, closed_until DATETIME(3), revision INT NOT NULL DEFAULT 1,
 FOREIGN KEY(space_id) REFERENCES local_spaces(id), CHECK(opens<closes)
);
ALTER TABLE products ADD space_id BIGINT UNSIGNED, ADD members_only BOOLEAN NOT NULL DEFAULT FALSE,
 ADD graduation_until DATETIME(3), ADD INDEX ix_area_listing(space_id,listing_status,published_at,id),
 ADD FOREIGN KEY(space_id) REFERENCES local_spaces(id), ADD CHECK(space_id IS NOT NULL OR (members_only=0 AND graduation_until IS NULL));
ALTER TABLE trade_arrangements ADD spot_id BIGINT UNSIGNED, ADD FOREIGN KEY(spot_id) REFERENCES public_spots(id);
CREATE TABLE meet_proofs (
 reservation_id BIGINT UNSIGNED NOT NULL, presenter BIGINT UNSIGNED NOT NULL, verifier BIGINT UNSIGNED NOT NULL,
 arrangement_id BIGINT UNSIGNED NOT NULL, challenge CHAR(36) NOT NULL UNIQUE, digest BINARY(32),
 issued DATETIME(3) NOT NULL, expires DATETIME(3) NOT NULL, attempts INT NOT NULL DEFAULT 0,
 consumed DATETIME(3), PRIMARY KEY(reservation_id,presenter),
 FOREIGN KEY(reservation_id) REFERENCES reservations(id), FOREIGN KEY(arrangement_id) REFERENCES trade_arrangements(id),
 FOREIGN KEY(presenter) REFERENCES users(id), FOREIGN KEY(verifier) REFERENCES users(id),
 CHECK(presenter<>verifier AND expires>issued)
);
CREATE TABLE space_actions (
 id BIGINT UNSIGNED PRIMARY KEY, actor BIGINT UNSIGNED NOT NULL, target BIGINT UNSIGNED NOT NULL,
 action VARCHAR(40) NOT NULL, happened DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
 FOREIGN KEY(actor) REFERENCES users(id), INDEX ix_space_action(target,happened)
);
