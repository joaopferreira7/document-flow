package com.documentflow.document.domain;

public enum DocumentType {
    NFE, NFE_CANCELLATION, PURCHASE_ORDER_CSV, PAYMENT_CSV, DANFE_PDF;

    public boolean isCsv() {
        return this == PURCHASE_ORDER_CSV || this == PAYMENT_CSV;
    }
}
