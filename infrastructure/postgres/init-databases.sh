#!/bin/bash
# Runs once, when the PostgreSQL volume is created (docker-entrypoint-initdb.d).
# Each application gets its own database and user; neither user can connect to the other database.
# Tables are created by each application's Flyway migrations, not here.
set -euo pipefail

psql -v ON_ERROR_STOP=1 \
     --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" \
     -v bff_password="$BFF_DB_PASSWORD" \
     -v ms_produtos_password="$MS_PRODUTOS_DB_PASSWORD" <<'EOSQL'
CREATE USER checkout_bff WITH PASSWORD :'bff_password';
CREATE DATABASE checkout_bff OWNER checkout_bff;
REVOKE ALL ON DATABASE checkout_bff FROM PUBLIC;

CREATE USER ms_produtos WITH PASSWORD :'ms_produtos_password';
CREATE DATABASE ms_produtos OWNER ms_produtos;
REVOKE ALL ON DATABASE ms_produtos FROM PUBLIC;
EOSQL
