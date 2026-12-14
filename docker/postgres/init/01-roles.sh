#!/bin/sh
# Roda uma vez, quando o volume do banco é criado.
# O usuário de migração vira dono do banco; o da aplicação só recebe permissões nas migrações (V1).

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" \
  -v migrator="$DB_MIGRATION_USER" -v migrator_pw="$DB_MIGRATION_PASSWORD" \
  -v app="$DB_APP_USER" -v app_pw="$DB_APP_PASSWORD" -v db="$POSTGRES_DB" <<'EOSQL'
CREATE ROLE :"migrator" LOGIN PASSWORD :'migrator_pw';
CREATE ROLE :"app" LOGIN PASSWORD :'app_pw';
ALTER DATABASE :"db" OWNER TO :"migrator";
EOSQL
