-- Apaga tudo de uma organização (LGPD, direito de exclusão). Roda como administrador do banco:
--   scripts/delete-organization.sh <id da organização>
-- Uma tabela nova com organization_id precisa entrar aqui; OrganizationErasureIT falha se faltar.
-- A ordem segue as chaves estrangeiras.
CREATE TEMPORARY TABLE erased_user ON COMMIT DROP AS
    SELECT user_id AS id FROM membership WHERE organization_id = :'org';

DELETE FROM finding_event WHERE organization_id = :'org';
DELETE FROM finding WHERE organization_id = :'org';
DELETE FROM reconciliation_run WHERE organization_id = :'org';
DELETE FROM rule_setting WHERE organization_id = :'org';
DELETE FROM payment_link WHERE organization_id = :'org';
DELETE FROM invoice_item_link WHERE organization_id = :'org';
DELETE FROM invoice_order_link WHERE organization_id = :'org';
DELETE FROM payment WHERE organization_id = :'org';
DELETE FROM purchase_order_item WHERE organization_id = :'org';
DELETE FROM purchase_order WHERE organization_id = :'org';
DELETE FROM item_code_mapping WHERE organization_id = :'org';
DELETE FROM invoice_installment WHERE organization_id = :'org';
DELETE FROM invoice_item WHERE organization_id = :'org';
DELETE FROM invoice_cancellation WHERE organization_id = :'org';
DELETE FROM invoice_source WHERE organization_id = :'org';
DELETE FROM invoice WHERE organization_id = :'org';
DELETE FROM business_partner WHERE organization_id = :'org';
DELETE FROM document_issue WHERE organization_id = :'org';
DELETE FROM processing_job WHERE organization_id = :'org';
DELETE FROM document_status_history WHERE organization_id = :'org';
DELETE FROM document WHERE organization_id = :'org';
DELETE FROM audit_log WHERE organization_id = :'org';
DELETE FROM company WHERE organization_id = :'org';
DELETE FROM refresh_token WHERE organization_id = :'org';
DELETE FROM invitation WHERE organization_id = :'org';
DELETE FROM membership WHERE organization_id = :'org';
DELETE FROM organization WHERE id = :'org';

-- contas que só existiam nesta organização, com o que ficou na auditoria sem organização
DELETE FROM audit_log WHERE actor_user_id IN (SELECT id FROM erased_user
    WHERE id NOT IN (SELECT user_id FROM membership));
DELETE FROM app_user WHERE id IN (SELECT id FROM erased_user) AND id NOT IN (SELECT user_id FROM membership);
