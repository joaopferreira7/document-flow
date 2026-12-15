-- Fila de processamento. Esta tabela é a fonte da verdade; o RabbitMQ só avisa que há trabalho.
CREATE TABLE processing_job (
    id                  uuid PRIMARY KEY,
    organization_id     uuid         NOT NULL REFERENCES organization (id),
    job_type            varchar(20)  NOT NULL CHECK (job_type IN ('INGESTION', 'RECONCILIATION')),
    company_id          uuid,
    document_id         uuid,
    status              varchar(20)  NOT NULL CHECK (status IN ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED', 'DEAD')),
    attempts            integer      NOT NULL DEFAULT 0,
    max_attempts        integer      NOT NULL,
    next_attempt_at     timestamptz  NOT NULL,
    dispatched_at       timestamptz,
    locked_at           timestamptz,
    locked_by           varchar(100),
    last_error_code     varchar(60),
    last_error_message  varchar(500),
    correlation_id      varchar(64),
    finished_at         timestamptz,
    created_at          timestamptz  NOT NULL,
    updated_at          timestamptz  NOT NULL,
    UNIQUE (organization_id, id),
    FOREIGN KEY (organization_id, document_id) REFERENCES document (organization_id, id),
    FOREIGN KEY (organization_id, company_id) REFERENCES company (organization_id, id)
);
-- um documento tem no máximo um job de ingestão em andamento
CREATE UNIQUE INDEX processing_job_active_ingestion_uk ON processing_job (document_id)
    WHERE job_type = 'INGESTION' AND status IN ('PENDING', 'RUNNING');
-- relay e recuperação atravessam organizações
CREATE INDEX processing_job_due_idx ON processing_job (next_attempt_at) WHERE status = 'PENDING';
CREATE INDEX processing_job_running_idx ON processing_job (locked_at) WHERE status = 'RUNNING';
CREATE INDEX processing_job_document_idx ON processing_job (organization_id, document_id);
CREATE INDEX processing_job_company_idx ON processing_job (organization_id, company_id);

-- documentos enviados antes da fila existir
INSERT INTO processing_job (id, organization_id, job_type, document_id, status, attempts, max_attempts,
                            next_attempt_at, created_at, updated_at)
SELECT gen_random_uuid(), organization_id, 'INGESTION', id, 'PENDING', 0, 5, now(), now(), now()
FROM document
WHERE status = 'QUEUED';

-- a limpeza de órfãos procura o documento pela chave do arquivo
CREATE UNIQUE INDEX document_storage_key_uk ON document (storage_key);

-- o histórico é mostrado na ordem de gravação: duas mudanças rápidas podem ter o mesmo horário
ALTER TABLE document_status_history ADD COLUMN seq bigint GENERATED ALWAYS AS IDENTITY;
