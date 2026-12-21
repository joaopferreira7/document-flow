package com.documentflow.document.application;

/** O antivírus está ligado mas não respondeu: o arquivo não entra sem ser conferido. */
class AntivirusUnavailableException extends RuntimeException {

    AntivirusUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
