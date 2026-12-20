-- Pedidos e pagamentos importados por CSV, o de-para de itens e os vínculos entre eles e as notas.

CREATE TABLE item_code_mapping (
    id                   uuid PRIMARY KEY,
    organization_id      uuid        NOT NULL,
    business_partner_id  uuid        NOT NULL,
    supplier_code        varchar(60) NOT NULL,
    internal_code        varchar(60) NOT NULL,
    created_at           timestamptz NOT NULL,
    updated_at           timestamptz NOT NULL,
    UNIQUE (organization_id, id),
    UNIQUE (organization_id, business_partner_id, supplier_code),
    FOREIGN KEY (organization_id, business_partner_id) REFERENCES business_partner (organization_id, id)
);

-- Um pedido por empresa e número. source_uploaded_at é quando o arquivo de origem foi enviado: um
-- arquivo mais antigo, reprocessado, não desfaz o que um mais novo gravou.
CREATE TABLE purchase_order (
    id                      uuid PRIMARY KEY,
    organization_id         uuid          NOT NULL,
    company_id              uuid          NOT NULL,
    business_partner_id     uuid          NOT NULL,
    source_document_id      uuid          NOT NULL,
    source_uploaded_at      timestamptz   NOT NULL,
    order_number            varchar(60)   NOT NULL,
    issue_date              date          NOT NULL,
    expected_delivery_date  date,
    total_amount            numeric(15,2) NOT NULL CHECK (total_amount >= 0),
    created_at              timestamptz   NOT NULL,
    updated_at              timestamptz   NOT NULL,
    UNIQUE (organization_id, id),
    UNIQUE (organization_id, company_id, order_number),
    FOREIGN KEY (organization_id, company_id) REFERENCES company (organization_id, id),
    FOREIGN KEY (organization_id, business_partner_id) REFERENCES business_partner (organization_id, id),
    FOREIGN KEY (organization_id, source_document_id) REFERENCES document (organization_id, id)
);
CREATE INDEX purchase_order_issue_idx ON purchase_order (organization_id, issue_date DESC, id DESC);
CREATE INDEX purchase_order_partner_idx ON purchase_order (organization_id, business_partner_id);
CREATE INDEX purchase_order_source_idx ON purchase_order (organization_id, source_document_id);

CREATE TABLE purchase_order_item (
    id                 uuid PRIMARY KEY,
    organization_id    uuid           NOT NULL,
    purchase_order_id  uuid           NOT NULL,
    line_number        integer        NOT NULL CHECK (line_number > 0),
    item_code          varchar(60)    NOT NULL,
    gtin               varchar(14),
    description        varchar(200)   NOT NULL,
    unit               varchar(6)     NOT NULL,
    quantity           numeric(15,4)  NOT NULL CHECK (quantity > 0),
    unit_price         numeric(21,10) NOT NULL CHECK (unit_price >= 0),
    total_amount       numeric(15,2)  NOT NULL CHECK (total_amount >= 0),
    created_at         timestamptz    NOT NULL,
    updated_at         timestamptz    NOT NULL,
    UNIQUE (organization_id, id),
    UNIQUE (organization_id, purchase_order_id, line_number),
    FOREIGN KEY (organization_id, purchase_order_id) REFERENCES purchase_order (organization_id, id)
);

CREATE TABLE payment (
    id                   uuid PRIMARY KEY,
    organization_id      uuid          NOT NULL,
    company_id           uuid          NOT NULL,
    business_partner_id  uuid          NOT NULL,
    source_document_id   uuid          NOT NULL,
    source_uploaded_at   timestamptz   NOT NULL,
    external_reference   varchar(60)   NOT NULL,
    payment_date         date          NOT NULL,
    amount               numeric(15,2) NOT NULL CHECK (amount > 0),
    invoice_access_key   varchar(44)   CHECK (invoice_access_key ~ '^[0-9]{6}[0-9A-Z]{12}[0-9]{26}$'),
    invoice_number       integer       CHECK (invoice_number BETWEEN 1 AND 999999999),
    created_at           timestamptz   NOT NULL,
    updated_at           timestamptz   NOT NULL,
    UNIQUE (organization_id, id),
    UNIQUE (organization_id, company_id, external_reference),
    FOREIGN KEY (organization_id, company_id) REFERENCES company (organization_id, id),
    FOREIGN KEY (organization_id, business_partner_id) REFERENCES business_partner (organization_id, id),
    FOREIGN KEY (organization_id, source_document_id) REFERENCES document (organization_id, id)
);
CREATE INDEX payment_partner_date_amount_idx ON payment (organization_id, business_partner_id, payment_date, amount);
CREATE INDEX payment_date_idx ON payment (organization_id, payment_date DESC, id DESC);
CREATE INDEX payment_source_idx ON payment (organization_id, source_document_id);
CREATE INDEX payment_access_key_idx ON payment (organization_id, invoice_access_key);
CREATE INDEX payment_invoice_number_idx ON payment (organization_id, business_partner_id, invoice_number);

-- para achar as notas que citam um pedido que acabou de chegar
CREATE INDEX invoice_order_reference_idx ON invoice (organization_id, order_reference)
    WHERE order_reference IS NOT NULL;
CREATE INDEX invoice_item_order_reference_idx ON invoice_item (organization_id, order_reference)
    WHERE order_reference IS NOT NULL;

-- Vínculos. rejected = desfeito por um usuário: a linha fica para o automático não recriar o par.
CREATE TABLE invoice_order_link (
    id                 uuid PRIMARY KEY,
    organization_id    uuid        NOT NULL,
    invoice_id         uuid        NOT NULL,
    purchase_order_id  uuid        NOT NULL,
    match_method       varchar(20) NOT NULL CHECK (match_method IN ('ORDER_REFERENCE', 'MANUAL')),
    rejected           boolean     NOT NULL,
    decided_by         uuid REFERENCES app_user (id),
    created_at         timestamptz NOT NULL,
    updated_at         timestamptz NOT NULL,
    UNIQUE (organization_id, id),
    UNIQUE (organization_id, invoice_id, purchase_order_id),
    FOREIGN KEY (organization_id, invoice_id) REFERENCES invoice (organization_id, id),
    FOREIGN KEY (organization_id, purchase_order_id) REFERENCES purchase_order (organization_id, id)
);
CREATE INDEX invoice_order_link_order_idx ON invoice_order_link (organization_id, purchase_order_id);

-- O vínculo de um item cai junto com o item: se a linha some do pedido (ou da nota), não há o que vincular.
CREATE TABLE invoice_item_link (
    id                      uuid PRIMARY KEY,
    organization_id         uuid        NOT NULL,
    invoice_id              uuid        NOT NULL,
    invoice_item_id         uuid        NOT NULL,
    purchase_order_id       uuid        NOT NULL,
    purchase_order_item_id  uuid        NOT NULL,
    match_method            varchar(20) NOT NULL CHECK (match_method IN
                            ('ORDER_REFERENCE', 'GTIN', 'SUPPLIER_CODE', 'MANUAL')),
    rejected                boolean     NOT NULL,
    decided_by              uuid REFERENCES app_user (id),
    created_at              timestamptz NOT NULL,
    updated_at              timestamptz NOT NULL,
    UNIQUE (organization_id, id),
    UNIQUE (organization_id, invoice_item_id, purchase_order_item_id),
    FOREIGN KEY (organization_id, invoice_id) REFERENCES invoice (organization_id, id),
    FOREIGN KEY (organization_id, purchase_order_id) REFERENCES purchase_order (organization_id, id),
    FOREIGN KEY (organization_id, invoice_item_id) REFERENCES invoice_item (organization_id, id) ON DELETE CASCADE,
    FOREIGN KEY (organization_id, purchase_order_item_id)
        REFERENCES purchase_order_item (organization_id, id) ON DELETE CASCADE
);
-- um item de nota atende no máximo um item de pedido
CREATE UNIQUE INDEX invoice_item_link_active_uk ON invoice_item_link (organization_id, invoice_item_id)
    WHERE NOT rejected;
CREATE INDEX invoice_item_link_order_item_idx ON invoice_item_link (organization_id, purchase_order_item_id);
CREATE INDEX invoice_item_link_invoice_idx ON invoice_item_link (organization_id, invoice_id);
CREATE INDEX invoice_item_link_order_idx ON invoice_item_link (organization_id, purchase_order_id);

CREATE TABLE payment_link (
    id                uuid PRIMARY KEY,
    organization_id   uuid          NOT NULL,
    payment_id        uuid          NOT NULL,
    invoice_id        uuid          NOT NULL,
    allocated_amount  numeric(15,2) NOT NULL CHECK (allocated_amount > 0),
    match_method      varchar(20)   NOT NULL CHECK (match_method IN ('ACCESS_KEY', 'INVOICE_NUMBER', 'MANUAL')),
    rejected          boolean       NOT NULL,
    decided_by        uuid REFERENCES app_user (id),
    created_at        timestamptz   NOT NULL,
    updated_at        timestamptz   NOT NULL,
    UNIQUE (organization_id, id),
    UNIQUE (organization_id, payment_id, invoice_id),
    FOREIGN KEY (organization_id, payment_id) REFERENCES payment (organization_id, id),
    FOREIGN KEY (organization_id, invoice_id) REFERENCES invoice (organization_id, id)
);
CREATE INDEX payment_link_invoice_idx ON payment_link (organization_id, invoice_id);
