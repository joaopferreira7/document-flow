package com.documentflow.ingestion.parser.nfe;

/**
 * Um campo que interessa.
 *
 * @param path  nomes dos elementos a partir da raiz, ou do grupo que se repete; atributo leva {@code @}
 * @param label como o usuário o conhece, para as mensagens
 */
record XmlField(String path, String label) {

    /** Como o leiaute da NF-e chama o campo: {@code nNF}, {@code qCom}. */
    String tag() {
        return path.substring(path.lastIndexOf('/') + 1).replace("@", "");
    }
}
