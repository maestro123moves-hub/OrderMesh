-- Testcontainers init script: prepares the inventory schema before Flyway runs
-- (mirrors docker/postgres/init/01-init-inventory-db.sh without superuser runtime access).
CREATE SCHEMA IF NOT EXISTS inventory;
