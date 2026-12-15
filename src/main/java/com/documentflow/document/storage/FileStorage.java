package com.documentflow.document.storage;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.List;

/**
 * Onde ficam os arquivos originais. Um arquivo gravado nunca é sobrescrito (RF-013).
 * A gravação é em duas etapas para que nada entre no lugar definitivo antes de ser validado.
 */
public interface FileStorage {

    /**
     * Copia o conteúdo para uma área temporária, calculando o SHA-256.
     *
     * @throws FileTooLargeException assim que passar de {@code maxBytes}
     */
    StagedFile stage(InputStream content, long maxBytes) throws IOException;

    /** Move o arquivo temporário para a chave definitiva; falha se a chave já existir. */
    void commit(StagedFile file, String key) throws IOException;

    InputStream open(String key) throws IOException;

    /** Só para desfazer uma gravação cuja transação falhou e para a limpeza de órfãos. */
    void delete(String key) throws IOException;

    /** Chaves gravadas antes do instante. */
    List<String> keysModifiedBefore(Instant limit) throws IOException;

    /** Apaga temporários de envios interrompidos antes do instante. */
    int purgeStaging(Instant limit) throws IOException;
}
