package com.documentflow.ingestion.parser.csv;

import com.documentflow.document.DocumentType;
import java.util.List;

/**
 * As colunas de cada modelo (docs/DATABASE.md, seção 6). A leitura e o download usam esta lista, então
 * o modelo baixado é sempre o que o sistema aceita.
 */
public enum CsvTemplate {

    PURCHASE_ORDERS(DocumentType.PURCHASE_ORDER_CSV, "pedidos.csv", "company_cnpj", "order_number", "supplier_cnpj",
            "supplier_name", "issue_date", "expected_delivery_date", "line_number", "item_code", "gtin",
            "description", "unit", "quantity", "unit_price"),

    PAYMENTS(DocumentType.PAYMENT_CSV, "pagamentos.csv", "company_cnpj", "external_reference", "supplier_cnpj",
            "payment_date", "amount", "invoice_access_key", "invoice_number");

    private final DocumentType type;
    private final String filename;
    private final List<String> columns;

    CsvTemplate(DocumentType type, String filename, String... columns) {
        this.type = type;
        this.filename = filename;
        this.columns = List.of(columns);
    }

    public DocumentType type() {
        return type;
    }

    public String filename() {
        return filename;
    }

    public List<String> columns() {
        return columns;
    }
}
