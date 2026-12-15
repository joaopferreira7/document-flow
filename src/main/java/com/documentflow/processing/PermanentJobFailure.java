package com.documentflow.processing;

/**
 * Falha que repetir não resolve (arquivo inválido, por exemplo). A mensagem é mostrada ao usuário:
 * não coloque nela detalhe interno nem conteúdo do documento.
 */
public class PermanentJobFailure extends RuntimeException {

    private final String code;

    public PermanentJobFailure(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
