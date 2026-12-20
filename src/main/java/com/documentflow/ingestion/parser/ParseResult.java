package com.documentflow.ingestion.parser;

import com.documentflow.document.DocumentIssue;
import com.documentflow.records.InvoiceContent;
import com.documentflow.records.PaymentContent;
import com.documentflow.records.PurchaseOrderContent;
import com.documentflow.shared.taxid.AccessKey;
import com.documentflow.shared.taxid.Cnpj;
import com.documentflow.shared.taxid.TaxId;
import java.time.Instant;
import java.util.List;

/** Os dados normalizados de um documento, ou tudo que há de errado com ele. */
public sealed interface ParseResult {

    record Rejected(List<DocumentIssue> issues) implements ParseResult {
    }

    record Invoice(TaxId issuer, String issuerName, Cnpj recipient, InvoiceContent content) implements ParseResult {
    }

    record Cancellation(AccessKey accessKey, Instant cancelledAt, String protocol) implements ParseResult {
    }

    /** O PDF não traz os dados da nota, só a chave que a identifica. */
    record Danfe(AccessKey accessKey) implements ParseResult {
    }

    record PurchaseOrders(List<CsvOrder> orders) implements ParseResult {
    }

    record Payments(List<CsvPayment> payments) implements ParseResult {
    }

    /**
     * Um pedido do CSV.
     *
     * @param lines linhas do arquivo que o formam, para apontar um problema que só se descobre depois
     */
    record CsvOrder(Cnpj company, TaxId supplier, String supplierName, PurchaseOrderContent content,
            List<Integer> lines) {
    }

    record CsvPayment(Cnpj company, TaxId supplier, PaymentContent content, int line) {
    }
}
