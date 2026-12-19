package com.documentflow.ingestion.parser;

import com.documentflow.document.DocumentIssue;
import com.documentflow.records.InvoiceContent;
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
}
