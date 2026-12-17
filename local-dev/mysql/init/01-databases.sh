#!/bin/bash
# Runs once, the first time the MySQL volume is created.
# One database and one user per service. Each user can only see its own database,
# which is how "no service reads another service's data" is enforced on one server.
set -euo pipefail

for svc in identity profile record review engagement moderation search notification; do
  mysql -uroot -p"${MYSQL_ROOT_PASSWORD}" <<SQL
CREATE DATABASE IF NOT EXISTS ${svc}_db CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER IF NOT EXISTS '${svc}_svc'@'%' IDENTIFIED BY '${SERVICE_DB_PASSWORD}';
GRANT ALL PRIVILEGES ON ${svc}_db.* TO '${svc}_svc'@'%';
SQL
done
echo "Created 8 service databases and users."
