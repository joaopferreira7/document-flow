-- Mesmo arranjo do docker/postgres/init: um dono do esquema para o Flyway
-- e um usuário de aplicação sem permissão de alterar estrutura.
CREATE ROLE documentflow_migrator LOGIN PASSWORD 'migrator';
CREATE ROLE documentflow_app LOGIN PASSWORD 'app';
ALTER DATABASE test OWNER TO documentflow_migrator;
