package com.documentflow.shared.taxid;

/** Quem emitiu o documento: CNPJ de empresa ou CPF de pessoa física (produtor rural, por exemplo). */
public sealed interface TaxId permits Cnpj, Cpf {

    enum Type {
        CNPJ, CPF
    }

    Type type();

    /** Só os caracteres, sem pontuação. */
    String value();

    String formatted();

    static TaxId of(Type type, String value) {
        return switch (type) {
            case CNPJ -> new Cnpj(value);
            case CPF -> new Cpf(value);
        };
    }
}
