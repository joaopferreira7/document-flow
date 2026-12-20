-- O DANFE e o XML da mesma nota se encontram pela chave de acesso: a cada XML importado procura-se o PDF
-- dela, e a listagem de documentos filtra por chave.
CREATE INDEX document_access_key_idx ON document (organization_id, related_access_key)
    WHERE related_access_key IS NOT NULL;
