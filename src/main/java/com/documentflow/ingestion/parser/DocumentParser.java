package com.documentflow.ingestion.parser;

import com.documentflow.document.DocumentType;
import java.io.InputStream;

/** Lê, valida e normaliza o conteúdo de um tipo de documento. Não consulta nem grava nada. */
public interface DocumentParser {

    DocumentType type();

    /** Fica registrada no documento. Mude quando o mesmo arquivo passar a dar outro resultado. */
    String version();

    /**
     * @param content inteiro em memória e já conferido com o hash do envio: se a leitura falhar, a
     *                culpa é do conteúdo, nunca do disco
     */
    ParseResult parse(InputStream content);
}
