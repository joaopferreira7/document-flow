-- Empresas (CNPJs próprios) de cada organização.
-- O CNPJ fica como texto: desde julho de 2026 ele pode ter letras nas 12 primeiras posições.
CREATE TABLE company (
    id               uuid PRIMARY KEY,
    organization_id  uuid         NOT NULL REFERENCES organization (id),
    tax_id           varchar(14)  NOT NULL CHECK (tax_id ~ '^[0-9A-Z]{12}[0-9]{2}$'),
    legal_name       varchar(150) NOT NULL,
    trade_name       varchar(150),
    active           boolean      NOT NULL,
    version          bigint       NOT NULL,
    created_at       timestamptz  NOT NULL,
    updated_at       timestamptz  NOT NULL,
    UNIQUE (organization_id, id),
    UNIQUE (organization_id, tax_id)
);
