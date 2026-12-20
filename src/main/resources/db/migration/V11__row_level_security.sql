-- Row-Level Security: o banco recusa linhas de outra organização mesmo que a consulta não filtre.
-- A aplicação informa a organização em cada conexão (app.organization_id). Sem a marca, nada passa.
-- Sem FORCE de propósito: o dono das tabelas, usado nas migrações, não é filtrado.

CREATE FUNCTION app_organization_id() RETURNS uuid
    LANGUAGE sql STABLE
    AS $$ SELECT NULLIF(current_setting('app.organization_id', true), '')::uuid $$;

-- TenantContext.SYSTEM: fluxos que precisam atravessar organizações (login, fila, rotinas diárias)
CREATE FUNCTION app_is_system() RETURNS boolean
    LANGUAGE sql STABLE
    AS $$ SELECT app_organization_id() IS NOT DISTINCT FROM 'ffffffff-ffff-ffff-ffff-ffffffffffff'::uuid $$;

DO $$
DECLARE
    tenant_table text;
BEGIN
    FOREACH tenant_table IN ARRAY ARRAY[
        'membership', 'invitation', 'refresh_token', 'company',
        'document', 'document_status_history', 'processing_job', 'document_issue',
        'business_partner', 'invoice', 'invoice_source', 'invoice_cancellation', 'invoice_item',
        'invoice_installment', 'item_code_mapping', 'purchase_order', 'purchase_order_item', 'payment',
        'invoice_order_link', 'invoice_item_link', 'payment_link',
        'rule_setting', 'reconciliation_run', 'finding', 'finding_event']
    LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', tenant_table);
        -- as chamadas dentro de SELECT são avaliadas uma vez por consulta, e não por linha
        EXECUTE format('CREATE POLICY tenant_isolation ON %I
            USING (organization_id = (SELECT app_organization_id()) OR (SELECT app_is_system()))', tenant_table);
    END LOOP;
END $$;

-- a própria organização é identificada pelo id
ALTER TABLE organization ENABLE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON organization
    USING (id = (SELECT app_organization_id()) OR (SELECT app_is_system()));

-- a auditoria também registra o que acontece sem organização, como um login com e-mail desconhecido
ALTER TABLE audit_log ENABLE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON audit_log
    USING (organization_id = (SELECT app_organization_id()) OR (SELECT app_is_system()))
    WITH CHECK (organization_id IS NULL
        OR organization_id = (SELECT app_organization_id()) OR (SELECT app_is_system()));
