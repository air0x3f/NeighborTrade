#!/bin/bash
set -euo pipefail
app_password="$(tr -d '\r\n' < /run/secrets/app_password)"
migrator_password="$(tr -d '\r\n' < /run/secrets/migrator_password)"
for secret in "$app_password" "$migrator_password"; do
    [[ "$secret" =~ ^[0-9a-f]{64}$ ]] || { echo 'Use generated deployment secrets' >&2; exit 1; }
done
export MYSQL_PWD="$(tr -d '\r\n' < /run/secrets/mysql_root_password)"
mysql --protocol=socket --user=root --default-character-set=utf8mb4 <<SQL
CREATE USER IF NOT EXISTS 'neighbortrade_app'@'%' IDENTIFIED BY '${app_password}';
CREATE USER IF NOT EXISTS 'neighbortrade_migrator'@'%' IDENTIFIED BY '${migrator_password}';
GRANT SELECT,INSERT,UPDATE,DELETE,CREATE,ALTER,DROP,INDEX,REFERENCES,TRIGGER ON neighbortrade_dev.* TO 'neighbortrade_migrator'@'%';
SQL
unset MYSQL_PWD app_password migrator_password secret
