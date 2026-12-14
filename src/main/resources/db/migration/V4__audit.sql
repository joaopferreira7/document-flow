-- Trilha de auditoria: somente inserção.
-- organization_id e actor_user_id podem ser nulos (ex.: login com e-mail que não existe).
CREATE TABLE audit_log (
    id               uuid PRIMARY KEY,
    organization_id  uuid REFERENCES organization (id),
    actor_user_id    uuid REFERENCES app_user (id),
    action           varchar(60) NOT NULL,
    entity_type      varchar(60),
    entity_id        uuid,
    metadata         jsonb       NOT NULL DEFAULT '{}'::jsonb,
    ip_address       varchar(45),
    occurred_at      timestamptz NOT NULL
);
CREATE INDEX audit_log_org_time_idx ON audit_log (organization_id, occurred_at DESC);

REVOKE UPDATE, DELETE ON audit_log FROM ${app_role};
