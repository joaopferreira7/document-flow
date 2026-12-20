-- Conferência: configuração das regras, execuções, divergências e o histórico delas.

-- vDesc: o desconto do item entra na comparação de preço. Nulo nas notas lidas antes desta migração.
ALTER TABLE invoice_item ADD COLUMN discount_amount numeric(15,2) CHECK (discount_amount >= 0);

-- Só o que a organização mudou; sem linha, vale o padrão do catálogo.
CREATE TABLE rule_setting (
    id               uuid PRIMARY KEY,
    organization_id  uuid        NOT NULL REFERENCES organization (id),
    rule_code        varchar(40) NOT NULL,
    enabled          boolean     NOT NULL,
    severity         varchar(10) NOT NULL CHECK (severity IN ('CRITICAL', 'HIGH', 'MEDIUM', 'LOW')),
    parameters       jsonb       NOT NULL,
    version          bigint      NOT NULL,
    created_at       timestamptz NOT NULL,
    updated_at       timestamptz NOT NULL,
    UNIQUE (organization_id, id),
    UNIQUE (organization_id, rule_code)
);

CREATE TABLE reconciliation_run (
    id                 uuid PRIMARY KEY,
    organization_id    uuid        NOT NULL REFERENCES organization (id),
    trigger            varchar(20) NOT NULL CHECK (trigger IN ('IMPORT', 'CHANGE', 'ON_DEMAND', 'SCHEDULED')),
    status             varchar(10) NOT NULL CHECK (status IN ('PENDING', 'SUCCEEDED', 'FAILED')),
    requested_by       uuid REFERENCES app_user (id),
    requested_at       timestamptz NOT NULL,
    finished_at        timestamptz,
    settings_snapshot  jsonb,
    opened_count       integer     NOT NULL,
    reopened_count     integer     NOT NULL,
    resolved_count     integer     NOT NULL,
    created_at         timestamptz NOT NULL,
    updated_at         timestamptz NOT NULL,
    UNIQUE (organization_id, id)
);
-- pedidos de conferência se juntam: há no máximo uma esperando por organização
CREATE UNIQUE INDEX reconciliation_run_pending_uk ON reconciliation_run (organization_id) WHERE status = 'PENDING';
CREATE INDEX reconciliation_run_time_idx ON reconciliation_run (organization_id, requested_at DESC, id DESC);

CREATE TABLE finding (
    id                 uuid PRIMARY KEY,
    organization_id    uuid         NOT NULL,
    company_id         uuid,
    rule_code          varchar(40)  NOT NULL,
    severity           varchar(10)  NOT NULL CHECK (severity IN ('CRITICAL', 'HIGH', 'MEDIUM', 'LOW')),
    status             varchar(15)  NOT NULL CHECK (status IN ('OPEN', 'ACKNOWLEDGED', 'DISMISSED', 'RESOLVED')),
    fingerprint        varchar(64)  NOT NULL,
    values_hash        varchar(64)  NOT NULL,
    invoice_id         uuid,
    purchase_order_id  uuid,
    payment_id         uuid,
    document_id        uuid,
    expected_value     varchar(200) NOT NULL,
    actual_value       varchar(200) NOT NULL,
    details            jsonb        NOT NULL,
    first_run_id       uuid         NOT NULL,
    last_run_id        uuid         NOT NULL,
    resolved_at        timestamptz,
    version            bigint       NOT NULL,
    created_at         timestamptz  NOT NULL,
    updated_at         timestamptz  NOT NULL,
    UNIQUE (organization_id, id),
    UNIQUE (organization_id, fingerprint),
    FOREIGN KEY (organization_id, company_id) REFERENCES company (organization_id, id),
    FOREIGN KEY (organization_id, invoice_id) REFERENCES invoice (organization_id, id),
    FOREIGN KEY (organization_id, purchase_order_id) REFERENCES purchase_order (organization_id, id),
    FOREIGN KEY (organization_id, payment_id) REFERENCES payment (organization_id, id),
    FOREIGN KEY (organization_id, document_id) REFERENCES document (organization_id, id),
    FOREIGN KEY (organization_id, first_run_id) REFERENCES reconciliation_run (organization_id, id),
    FOREIGN KEY (organization_id, last_run_id) REFERENCES reconciliation_run (organization_id, id)
);
CREATE INDEX finding_status_idx ON finding (organization_id, status, severity);
CREATE INDEX finding_company_idx ON finding (organization_id, company_id);
CREATE INDEX finding_invoice_idx ON finding (organization_id, invoice_id);
CREATE INDEX finding_order_idx ON finding (organization_id, purchase_order_id);
CREATE INDEX finding_payment_idx ON finding (organization_id, payment_id);
CREATE INDEX finding_document_idx ON finding (organization_id, document_id);
CREATE INDEX finding_first_run_idx ON finding (organization_id, first_run_id);
CREATE INDEX finding_last_run_idx ON finding (organization_id, last_run_id);

-- Histórico: somente inserção.
CREATE TABLE finding_event (
    id               uuid PRIMARY KEY,
    organization_id  uuid         NOT NULL,
    finding_id       uuid         NOT NULL,
    seq              bigint       GENERATED ALWAYS AS IDENTITY,
    action           varchar(20)  NOT NULL CHECK (action IN
                     ('OPENED', 'UPDATED', 'REOPENED', 'RESOLVED', 'ACKNOWLEDGED', 'DISMISSED')),
    actor_user_id    uuid REFERENCES app_user (id),
    comment          varchar(500),
    occurred_at      timestamptz  NOT NULL,
    created_at       timestamptz  NOT NULL,
    updated_at       timestamptz  NOT NULL,
    UNIQUE (organization_id, id),
    FOREIGN KEY (organization_id, finding_id) REFERENCES finding (organization_id, id)
);
CREATE INDEX finding_event_finding_idx ON finding_event (organization_id, finding_id);

REVOKE UPDATE, DELETE ON finding_event FROM ${app_role};
