-- Documentos enviados e o histórico de estados. O job de processamento chega na Fase 3.
CREATE TABLE document (
    id                 uuid PRIMARY KEY,
    organization_id    uuid         NOT NULL REFERENCES organization (id),
    company_id         uuid,
    uploaded_by        uuid         NOT NULL,
    type               varchar(30)  NOT NULL CHECK (type IN
                       ('NFE', 'NFE_CANCELLATION', 'PURCHASE_ORDER_CSV', 'PAYMENT_CSV', 'DANFE_PDF')),
    status             varchar(20)  NOT NULL CHECK (status IN
                       ('QUEUED', 'PROCESSING', 'PROCESSED', 'REJECTED', 'FAILED')),
    status_reason      varchar(500),
    original_filename  varchar(255) NOT NULL,
    content_type       varchar(100) NOT NULL,
    size_bytes         bigint       NOT NULL CHECK (size_bytes > 0),
    sha256             varchar(64)  NOT NULL,
    storage_key        varchar(100) NOT NULL,
    version            bigint       NOT NULL,
    created_at         timestamptz  NOT NULL,
    updated_at         timestamptz  NOT NULL,
    UNIQUE (organization_id, id),
    UNIQUE (organization_id, sha256),
    FOREIGN KEY (organization_id, company_id) REFERENCES company (organization_id, id),
    FOREIGN KEY (organization_id, uploaded_by) REFERENCES membership (organization_id, user_id)
);
CREATE INDEX document_org_status_idx ON document (organization_id, status, created_at DESC);
CREATE INDEX document_org_created_idx ON document (organization_id, created_at DESC);
CREATE INDEX document_company_idx ON document (organization_id, company_id);
CREATE INDEX document_uploaded_by_idx ON document (organization_id, uploaded_by);

CREATE TABLE document_status_history (
    id               uuid PRIMARY KEY,
    organization_id  uuid        NOT NULL,
    document_id      uuid        NOT NULL,
    from_status      varchar(20),
    to_status        varchar(20) NOT NULL,
    reason           varchar(500),
    actor_user_id    uuid REFERENCES app_user (id),
    occurred_at      timestamptz NOT NULL,
    created_at       timestamptz NOT NULL,
    updated_at       timestamptz NOT NULL,
    UNIQUE (organization_id, id),
    FOREIGN KEY (organization_id, document_id) REFERENCES document (organization_id, id)
);
CREATE INDEX document_status_history_doc_idx ON document_status_history (organization_id, document_id, occurred_at);

-- O histórico é somente inserção, como a auditoria.
REVOKE UPDATE, DELETE ON document_status_history FROM ${app_role};
