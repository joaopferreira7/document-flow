package com.documentflow.ingestion;

import com.documentflow.document.DocumentIssue;
import com.documentflow.document.DocumentProcessing;
import com.documentflow.document.DocumentProcessing.Extraction;
import com.documentflow.document.DocumentType;
import com.documentflow.ingestion.parser.DocumentParser;
import com.documentflow.ingestion.parser.ParseResult;
import com.documentflow.processing.Job;
import com.documentflow.processing.JobHandler;
import com.documentflow.processing.JobType;
import com.documentflow.processing.PermanentJobFailure;
import com.documentflow.records.InvoiceRecords;
import com.documentflow.registry.CompanyService;
import com.documentflow.registry.CompanyView;
import com.documentflow.registry.SupplierService;
import com.documentflow.shared.taxid.Cnpj;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Importa um documento: confere que o arquivo guardado é o que foi enviado, lê o conteúdo e grava os
 * registros. CSV e PDF ainda não têm parser: para eles, {@code PROCESSED} quer dizer só "arquivo íntegro".
 */
@Component
class IngestionHandler implements JobHandler {

    private final DocumentProcessing documents;
    private final CompanyService companies;
    private final SupplierService suppliers;
    private final InvoiceRecords invoices;
    private final Map<DocumentType, DocumentParser> parsers;

    IngestionHandler(DocumentProcessing documents, CompanyService companies, SupplierService suppliers,
            InvoiceRecords invoices, List<DocumentParser> parsers) {
        this.documents = documents;
        this.companies = companies;
        this.suppliers = suppliers;
        this.invoices = invoices;
        this.parsers = parsers.stream().collect(Collectors.toMap(DocumentParser::type, Function.identity()));
    }

    @Override
    public JobType type() {
        return JobType.INGESTION;
    }

    @Override
    public void started(Job job) {
        documents.started(job.documentId());
    }

    @Override
    public Runnable run(Job job) throws IOException, NoSuchAlgorithmException {
        UUID documentId = job.documentId();
        DocumentProcessing.StoredFile file = documents.describe(documentId);
        byte[] content = read(file);
        DocumentParser parser = parsers.get(file.type());
        if (parser == null) {
            return () -> documents.processed(documentId);
        }
        return switch (parser.parse(new ByteArrayInputStream(content))) {
            case ParseResult.Rejected rejected -> throw new InvalidDocument(rejected.issues());
            case ParseResult.Invoice invoice -> saveInvoice(documentId, invoice, parser.version());
            case ParseResult.Cancellation cancellation -> saveCancellation(documentId, cancellation, parser.version());
        };
    }

    /**
     * O arquivo inteiro, que tem no máximo 10 MB. Lido de uma vez para separar as culpas: erro aqui é do
     * disco e vale tentar de novo; erro depois daqui é do conteúdo.
     */
    private byte[] read(DocumentProcessing.StoredFile file) throws IOException, NoSuchAlgorithmException {
        byte[] content;
        try (InputStream in = documents.open(file)) {
            content = in.readNBytes(Math.toIntExact(file.sizeBytes() + 1));
        }
        String sha256 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        if (!sha256.equals(file.sha256())) {
            throw new PermanentJobFailure("FILE_CHANGED", "O arquivo guardado não confere com o enviado.");
        }
        return content;
    }

    private Runnable saveInvoice(UUID documentId, ParseResult.Invoice invoice, String version) {
        UUID companyId = activeCompany(invoice.recipient()).id();
        return () -> {
            UUID supplierId = suppliers.ensure(invoice.issuer(), invoice.issuerName(), invoice.content().issuedAt());
            invoices.record(documentId, companyId, supplierId, invoice.content())
                    .ifPresent(cancellationId -> documents.assignCompany(cancellationId, companyId));
            documents.processed(documentId, new Extraction(companyId, invoice.content().accessKey(), version));
        };
    }

    private Runnable saveCancellation(UUID documentId, ParseResult.Cancellation cancellation, String version) {
        return () -> {
            UUID companyId = invoices.cancel(documentId, cancellation.accessKey(), cancellation.cancelledAt(),
                    cancellation.protocol()).orElse(null);
            documents.processed(documentId, new Extraction(companyId, cancellation.accessKey(), version));
        };
    }

    private CompanyView activeCompany(Cnpj taxId) {
        CompanyView company = companies.findByTaxId(taxId).orElseThrow(() -> new InvalidDocument(
                "COMPANY_NOT_REGISTERED", "NFe/infNFe/dest/CNPJ", "A nota é para o CNPJ " + taxId.formatted()
                        + ", que não está entre as empresas cadastradas. Cadastre a empresa e reprocesse o documento."));
        if (!company.active()) {
            throw new InvalidDocument("COMPANY_INACTIVE", "NFe/infNFe/dest/CNPJ", "A nota é para o CNPJ "
                    + taxId.formatted() + ", de uma empresa desativada. Reative a empresa e reprocesse o documento.");
        }
        return company;
    }

    @Override
    public void retrying(Job job, String reason) {
        documents.requeued(job.documentId(), reason);
    }

    @Override
    public void rejected(Job job, PermanentJobFailure failure) {
        List<DocumentIssue> issues = failure instanceof InvalidDocument invalid ? invalid.issues()
                : List.of(new DocumentIssue(failure.code(), null, null, failure.getMessage()));
        documents.rejected(job.documentId(), failure.getMessage(), issues);
    }

    @Override
    public void exhausted(Job job, String reason) {
        documents.failed(job.documentId(), reason);
    }
}
