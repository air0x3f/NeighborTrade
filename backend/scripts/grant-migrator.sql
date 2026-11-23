-- Flyway migration account: DDL + DML on the target schema.
-- Create the user first; this file intentionally does not GRANT to a missing user.
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, DROP, INDEX, REFERENCES
    ON neighbortrade_dev.* TO 'neighbortrade_migrator'@'127.0.0.1';