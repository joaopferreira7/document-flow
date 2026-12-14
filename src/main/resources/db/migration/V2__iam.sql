-- Acesso: organizações, usuários, membros, convites e refresh tokens.
-- app_user e organization são globais; as demais tabelas pertencem a uma organização.

CREATE TABLE organization (
    id          uuid PRIMARY KEY,
    name        varchar(120) NOT NULL,
    status      varchar(20)  NOT NULL CHECK (status IN ('ACTIVE', 'SUSPENDED')),
    created_at  timestamptz  NOT NULL,
    updated_at  timestamptz  NOT NULL
);

CREATE TABLE app_user (
    id                  uuid PRIMARY KEY,
    email               varchar(254) NOT NULL,
    password_hash       varchar(255) NOT NULL,
    full_name           varchar(120) NOT NULL,
    status              varchar(20)  NOT NULL CHECK (status IN ('ACTIVE', 'DISABLED')),
    failed_login_count  integer      NOT NULL DEFAULT 0,
    locked_until        timestamptz,
    created_at          timestamptz  NOT NULL,
    updated_at          timestamptz  NOT NULL
);
CREATE UNIQUE INDEX app_user_email_uk ON app_user (lower(email));

CREATE TABLE membership (
    id               uuid PRIMARY KEY,
    organization_id  uuid        NOT NULL REFERENCES organization (id),
    user_id          uuid        NOT NULL REFERENCES app_user (id),
    role             varchar(20) NOT NULL CHECK (role IN ('OWNER', 'ADMIN', 'ANALYST', 'VIEWER')),
    status           varchar(20) NOT NULL CHECK (status IN ('ACTIVE', 'DISABLED')),
    version          bigint      NOT NULL,
    created_at       timestamptz NOT NULL,
    updated_at       timestamptz NOT NULL,
    UNIQUE (organization_id, id),
    UNIQUE (organization_id, user_id)
);
CREATE INDEX membership_user_idx ON membership (user_id);

CREATE TABLE invitation (
    id               uuid PRIMARY KEY,
    organization_id  uuid         NOT NULL REFERENCES organization (id),
    email            varchar(254) NOT NULL,
    role             varchar(20)  NOT NULL CHECK (role IN ('OWNER', 'ADMIN', 'ANALYST', 'VIEWER')),
    token_hash       varchar(64)  NOT NULL UNIQUE,
    expires_at       timestamptz  NOT NULL,
    accepted_at      timestamptz,
    invited_by       uuid         NOT NULL REFERENCES app_user (id),
    created_at       timestamptz  NOT NULL,
    updated_at       timestamptz  NOT NULL,
    UNIQUE (organization_id, id)
);

-- O refresh token só existe para quem é membro da organização (FK composta).
CREATE TABLE refresh_token (
    id               uuid PRIMARY KEY,
    organization_id  uuid        NOT NULL,
    user_id          uuid        NOT NULL,
    family_id        uuid        NOT NULL,
    token_hash       varchar(64) NOT NULL UNIQUE,
    expires_at       timestamptz NOT NULL,
    revoked_at       timestamptz,
    replaced_by_id   uuid,
    created_at       timestamptz NOT NULL,
    updated_at       timestamptz NOT NULL,
    UNIQUE (organization_id, id),
    FOREIGN KEY (organization_id, user_id) REFERENCES membership (organization_id, user_id),
    FOREIGN KEY (organization_id, replaced_by_id) REFERENCES refresh_token (organization_id, id)
);
CREATE INDEX refresh_token_family_idx ON refresh_token (family_id);
CREATE INDEX refresh_token_user_idx ON refresh_token (organization_id, user_id);
