-- O que a leitura da NF-e grava: fornecedores, notas, cancelamentos e os problemas que fizeram
-- um documento ser rejeitado.

-- preenchidas quando o conteúdo é lido; documentos anteriores a esta migração ficam sem elas
ALTER TABLE document
    ADD COLUMN related_access_key varchar(44),
    ADD COLUMN extractor_version  varchar(20);

-- Um novo processamento começa sem os problemas do anterior.
CREATE TABLE document_issue (
    id               uuid PRIMARY KEY,
    organization_id  uuid         NOT NULL,
    document_id      uuid         NOT NULL,
    seq              integer      NOT NULL,
    code             varchar(40)  NOT NULL,
    field            varchar(100),
    line_number      integer,
    message          varchar(300) NOT NULL,
    created_at       timestamptz  NOT NULL,
    updated_at       timestamptz  NOT NULL,
    UNIQUE (organization_id, id),
    UNIQUE (organization_id, document_id, seq),
    FOREIGN KEY (organization_id, document_id) REFERENCES document (organization_id, id)
);

-- Fornecedores. Nascem na importação; o nome é o da nota emitida mais recentemente (name_as_of).
CREATE TABLE business_partner (
    id               uuid PRIMARY KEY,
    organization_id  uuid         NOT NULL REFERENCES organization (id),
    tax_id           varchar(14)  NOT NULL,
    tax_id_type      varchar(4)   NOT NULL,
    legal_name       varchar(150) NOT NULL,
    name_as_of       timestamptz  NOT NULL,
    created_at       timestamptz  NOT NULL,
    updated_at       timestamptz  NOT NULL,
    UNIQUE (organization_id, id),
    UNIQUE (organization_id, tax_id),
    CHECK ((tax_id_type = 'CNPJ' AND tax_id ~ '^[0-9A-Z]{12}[0-9]{2}$')
        OR (tax_id_type = 'CPF' AND tax_id ~ '^[0-9]{11}$'))
);

-- Uma nota por chave de acesso. Os dados são os do documento de origem (source_document_id);
-- outros arquivos com a mesma chave só aparecem em invoice_source.
CREATE TABLE invoice (
    id                      uuid PRIMARY KEY,
    organization_id         uuid          NOT NULL REFERENCES organization (id),
    company_id              uuid          NOT NULL,
    business_partner_id     uuid          NOT NULL,
    source_document_id      uuid          NOT NULL,
    access_key              varchar(44)   NOT NULL CHECK (access_key ~ '^[0-9]{6}[0-9A-Z]{12}[0-9]{26}$'),
    series                  integer       NOT NULL CHECK (series BETWEEN 0 AND 999),
    number                  integer       NOT NULL CHECK (number BETWEEN 1 AND 999999999),
    issued_at               timestamptz   NOT NULL,
    products_amount         numeric(15,2) NOT NULL CHECK (products_amount >= 0),
    total_amount            numeric(15,2) NOT NULL CHECK (total_amount >= 0),
    order_reference         varchar(60),
    authorization_protocol  varchar(17)   NOT NULL,
    status                  varchar(20)   NOT NULL CHECK (status IN ('ACTIVE', 'CANCELLED')),
    created_at              timestamptz   NOT NULL,
    updated_at              timestamptz   NOT NULL,
    UNIQUE (organization_id, id),
    UNIQUE (organization_id, access_key),
    FOREIGN KEY (organization_id, company_id) REFERENCES company (organization_id, id),
    FOREIGN KEY (organization_id, business_partner_id) REFERENCES business_partner (organization_id, id),
    FOREIGN KEY (organization_id, source_document_id) REFERENCES document (organization_id, id)
);
-- a listagem padrão; sem ele, cada página lê as notas de todas as organizações
CREATE INDEX invoice_issued_idx ON invoice (organization_id, issued_at DESC, id DESC);
CREATE INDEX invoice_company_partner_issued_idx
    ON invoice (organization_id, company_id, business_partner_id, issued_at);
CREATE INDEX invoice_partner_number_idx ON invoice (organization_id, business_partner_id, series, number);
CREATE INDEX invoice_source_document_idx ON invoice (organization_id, source_document_id);

CREATE TABLE invoice_source (
    id               uuid PRIMARY KEY,
    organization_id  uuid          NOT NULL,
    invoice_id       uuid          NOT NULL,
    document_id      uuid          NOT NULL,
    content_differs  boolean       NOT NULL,
    total_amount     numeric(15,2) NOT NULL,
    created_at       timestamptz   NOT NULL,
    updated_at       timestamptz   NOT NULL,
    UNIQUE (organization_id, id),
    UNIQUE (organization_id, invoice_id, document_id),
    FOREIGN KEY (organization_id, invoice_id) REFERENCES invoice (organization_id, id),
    FOREIGN KEY (organization_id, document_id) REFERENCES document (organization_id, id)
);
CREATE INDEX invoice_source_by_document_idx ON invoice_source (organization_id, document_id);

-- Sem chave estrangeira para a nota: o cancelamento pode chegar antes dela.
CREATE TABLE invoice_cancellation (
    id               uuid PRIMARY KEY,
    organization_id  uuid        NOT NULL,
    access_key       varchar(44) NOT NULL CHECK (access_key ~ '^[0-9]{6}[0-9A-Z]{12}[0-9]{26}$'),
    document_id      uuid        NOT NULL,
    cancelled_at     timestamptz NOT NULL,
    protocol         varchar(17) NOT NULL,
    created_at       timestamptz NOT NULL,
    updated_at       timestamptz NOT NULL,
    UNIQUE (organization_id, id),
    UNIQUE (organization_id, access_key),
    FOREIGN KEY (organization_id, document_id) REFERENCES document (organization_id, id)
);
CREATE INDEX invoice_cancellation_document_idx ON invoice_cancellation (organization_id, document_id);

CREATE TABLE invoice_item (
    id                    uuid PRIMARY KEY,
    organization_id       uuid           NOT NULL,
    invoice_id            uuid           NOT NULL,
    line_number           integer        NOT NULL CHECK (line_number > 0),
    supplier_code         varchar(60)    NOT NULL,
    gtin                  varchar(14),
    description           varchar(120)   NOT NULL,
    ncm                   varchar(8)     NOT NULL,
    cfop                  varchar(4)     NOT NULL,
    unit                  varchar(6)     NOT NULL,
    quantity              numeric(15,4)  NOT NULL CHECK (quantity >= 0),
    unit_price            numeric(21,10) NOT NULL CHECK (unit_price >= 0),
    total_amount          numeric(15,2)  NOT NULL CHECK (total_amount >= 0),
    -- falso para brinde (indTot = 0) e para serviço (ISSQN): a soma dos demais é invoice.products_amount
    in_products_total     boolean        NOT NULL,
    order_reference       varchar(15),
    order_line_reference  integer,
    created_at            timestamptz    NOT NULL,
    updated_at            timestamptz    NOT NULL,
    UNIQUE (organization_id, id),
    UNIQUE (organization_id, invoice_id, line_number),
    FOREIGN KEY (organization_id, invoice_id) REFERENCES invoice (organization_id, id)
);

-- A parcela é identificada pela posição no XML: o número (nDup) e o vencimento são opcionais na NF-e.
CREATE TABLE invoice_installment (
    id               uuid PRIMARY KEY,
    organization_id  uuid          NOT NULL,
    invoice_id       uuid          NOT NULL,
    seq              integer       NOT NULL CHECK (seq > 0),
    number           varchar(60),
    due_date         date,
    amount           numeric(15,2) NOT NULL CHECK (amount >= 0),
    created_at       timestamptz   NOT NULL,
    updated_at       timestamptz   NOT NULL,
    UNIQUE (organization_id, id),
    UNIQUE (organization_id, invoice_id, seq),
    FOREIGN KEY (organization_id, invoice_id) REFERENCES invoice (organization_id, id)
);
