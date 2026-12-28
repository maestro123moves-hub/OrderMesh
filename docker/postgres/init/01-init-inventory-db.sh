#!/usr/bin/env bash
set -euo pipefail

# Runs ONLY on first initialization of an empty PostgreSQL data volume.
# Provisions a dedicated non-superuser role and logical database for Inventory Service.
# Uses psql variable interpolation + format('%I' / '%L') to avoid unsafe string concatenation.

: "${INVENTORY_DB_NAME:?INVENTORY_DB_NAME must be set}"
: "${INVENTORY_DB_USER:?INVENTORY_DB_USER must be set}"
: "${INVENTORY_DB_PASSWORD:?INVENTORY_DB_PASSWORD must be set}"

psql -v ON_ERROR_STOP=1 \
     --username "${POSTGRES_USER}" \
     --dbname "postgres" \
     -v db_name="${INVENTORY_DB_NAME}" \
     -v db_user="${INVENTORY_DB_USER}" \
     -v db_password="${INVENTORY_DB_PASSWORD}" <<'EOSQL'
SELECT format(
    'CREATE ROLE %I WITH LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION PASSWORD %L',
    :'db_user',
    :'db_password'
)
WHERE NOT EXISTS (
    SELECT 1 FROM pg_catalog.pg_roles WHERE rolname = :'db_user'
)\gexec

SELECT format(
    'CREATE DATABASE %I OWNER %I',
    :'db_name',
    :'db_user'
)
WHERE NOT EXISTS (
    SELECT 1 FROM pg_catalog.pg_database WHERE datname = :'db_name'
)\gexec

SELECT format('REVOKE ALL ON DATABASE %I FROM PUBLIC', :'db_name')\gexec
SELECT format('GRANT CONNECT, CREATE, TEMPORARY ON DATABASE %I TO %I', :'db_name', :'db_user')\gexec
EOSQL

psql -v ON_ERROR_STOP=1 \
     --username "${POSTGRES_USER}" \
     --dbname "${INVENTORY_DB_NAME}" \
     -v db_user="${INVENTORY_DB_USER}" <<'EOSQL'
SELECT format('CREATE SCHEMA IF NOT EXISTS inventory AUTHORIZATION %I', :'db_user')\gexec
REVOKE ALL ON SCHEMA public FROM PUBLIC;
EOSQL
