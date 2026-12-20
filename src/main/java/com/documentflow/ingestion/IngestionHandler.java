package com.documentflow.ingestion;

import com.documentflow.document.DanfeLookup;
import com.documentflow.document.DocumentIssue;
import com.documentflow.document.DocumentProcessing;
import com.documentflow.document.DocumentProcessing.Extraction;
import com.documentflow.document.DocumentType;
import com.documentflow.ingestion.parser.DocumentParser;
import com.documentflow.ingestion.parser.Issues;
import com.documentflow.ingestion.parser.ParseResult;
import com.documentflow.processing.Job;
import com.documentflow.processing.JobHandler;
import com.documentflow.processing.JobType;
import com.documentflow.processing.PermanentJobFailure;
import com.documentflow.records.InvoiceRecords;
import com.documentflow.records.PaymentRecords;
import com.documentflow.records.PurchaseOrderRecords;
import com.documentflow.records.RecordsImported;
import com.documentflow.registry.CompanyService;
import com.documentflow.registry.CompanyView;
import com.documentflow.registry.SupplierService;
import com.documentflow.shared.taxid.AccessKey;
import com.documentflow.shared.taxid.Cnpj;
import com.documentflow.shared.taxid.TaxId;
import com.documentflow.shared.tenant.TenantContext;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * Importa um documento: confere que o arquivo guardado é o que foi enviado, lê o conteúdo e grava os
 * registros. Do PDF só sai a chave de acesso, que liga o DANFE à nota.
 */
@Component
class IngestionHandler implements JobHandler {

    private final DocumentProcessing documents;
    private final DanfeLookup danfes;
    private final CompanyService companies;
    private final SupplierService suppliers;
    private final InvoiceRecords invoices;
    private final PurchaseOrderRecords purchaseOrders;
    private final PaymentRecords payments;
    private final ApplicationEventPublisher events;
    private final Map<DocumentType, DocumentParser> parsers;

    IngestionHandler(DocumentProcessing documents, DanfeLookup danfes, CompanyService companies,
            SupplierService suppliers,
            InvoiceRecords invoices, PurchaseOrderRecords purchaseOrders, PaymentRecords payments,
            ApplicationEventPublisher events, List<DocumentParser> parsers) {
        this.documents = documents;
        this.danfes = danfes;
        this.companies = companies;
        this.suppliers = suppliers;
        this.invoices = invoices;
        this.purchaseOrders = purchaseOrders;
        this.payments = payments;
        this.events = events;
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
        return switch (parser.parse(new ByteArrayInputStream(content))) {
            case ParseResult.Rejected rejected -> throw new InvalidDocument(rejected.issues());
            case ParseResult.Invoice invoice -> saveInvoice(documentId, invoice, parser.version());
            case ParseResult.Cancellation cancellation -> saveCancellation(documentId, cancellation, parser.version());
            case ParseResult.PurchaseOrders orders -> savePurchaseOrders(documentId, file, orders, parser.version());
            case ParseResult.Payments payments -> savePayments(documentId, file, payments, parser.version());
            case ParseResult.Danfe danfe -> saveDanfe(documentId, danfe, parser.version());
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
            AccessKey accessKey = invoice.content().accessKey();
            documents.processed(documentId, new Extraction(companyId, accessKey, version));
            // o DANFE que chegou antes ganha a empresa: a da nota gravada, que é a do primeiro arquivo
            invoices.companyOf(accessKey).ifPresent(owner -> danfes.documentsOf(accessKey)
                    .forEach(danfe -> documents.assignCompany(danfe, owner)));
            imported(documentId);
        };
    }

    private Runnable saveDanfe(UUID documentId, ParseResult.Danfe danfe, String version) {
        return () -> {
            UUID companyId = invoices.companyOf(danfe.accessKey()).orElse(null);
            documents.processed(documentId, new Extraction(companyId, danfe.accessKey(), version));
            imported(documentId);
        };
    }

    private Runnable saveCancellation(UUID documentId, ParseResult.Cancellation cancellation, String version) {
        return () -> {
            UUID companyId = invoices.cancel(documentId, cancellation.accessKey(), cancellation.cancelledAt(),
                    cancellation.protocol()).orElse(null);
            documents.processed(documentId, new Extraction(companyId, cancellation.accessKey(), version));
            imported(documentId);
        };
    }

    private Runnable savePurchaseOrders(UUID documentId, DocumentProcessing.StoredFile file,
            ParseResult.PurchaseOrders parsed, String version) {
        Map<Cnpj, UUID> companyIds = companiesOfCsv(
                parsed.orders().stream().flatMap(o -> o.lines().stream().map(line -> Map.entry(o.company(), line))));
        return () -> {
            Map<TaxId, UUID> supplierIds = ensureSuppliers(parsed.orders().stream()
                    .map(o -> Map.entry(o.supplier(), Optional.of(o.supplierName()))));
            purchaseOrders.record(documentId, file.uploadedAt(), file.uploadedBy(), parsed.orders().stream()
                    .map(o -> new PurchaseOrderRecords.Incoming(companyIds.get(o.company()),
                            supplierIds.get(o.supplier()), o.content()))
                    .toList());
            csvProcessed(documentId, companyIds.values(), version);
        };
    }

    private Runnable savePayments(UUID documentId, DocumentProcessing.StoredFile file, ParseResult.Payments parsed,
            String version) {
        Map<Cnpj, UUID> companyIds = companiesOfCsv(
                parsed.payments().stream().map(p -> Map.entry(p.company(), p.line())));
        return () -> {
            Map<TaxId, UUID> supplierIds = ensureSuppliers(parsed.payments().stream()
                    .map(p -> Map.entry(p.supplier(), Optional.<String>empty())));
            payments.record(documentId, file.uploadedAt(), file.uploadedBy(), parsed.payments().stream()
                    .map(p -> new PaymentRecords.Incoming(companyIds.get(p.company()), supplierIds.get(p.supplier()),
                            p.content()))
                    .toList());
            csvProcessed(documentId, companyIds.values(), version);
        };
    }

    /**
     * As empresas citadas num CSV. Cada linha de empresa não cadastrada ou desativada vira um problema, e
     * o arquivo é rejeitado inteiro (RF-023).
     */
    private Map<Cnpj, UUID> companiesOfCsv(Stream<Map.Entry<Cnpj, Integer>> lines) {
        Map<Cnpj, Optional<CompanyView>> found = new HashMap<>();
        Issues issues = new Issues();
        Map<Cnpj, UUID> ids = new HashMap<>();
        lines.sorted(Map.Entry.comparingByValue()).forEach(entry -> {
            CompanyView company = found.computeIfAbsent(entry.getKey(), companies::findByTaxId).orElse(null);
            if (company == null) {
                issues.add("COMPANY_NOT_REGISTERED", "company_cnpj", entry.getValue(), "O CNPJ "
                        + entry.getKey().formatted() + " não está entre as empresas cadastradas. Cadastre a empresa"
                        + " e reprocesse o documento.");
            } else if (!company.active()) {
                issues.add("COMPANY_INACTIVE", "company_cnpj", entry.getValue(), "O CNPJ "
                        + entry.getKey().formatted() + " é de uma empresa desativada. Reative a empresa e"
                        + " reprocesse o documento.");
            } else {
                ids.put(entry.getKey(), company.id());
            }
        });
        if (!issues.isEmpty()) {
            throw new InvalidDocument(issues.rejected().issues());
        }
        return ids;
    }

    /**
     * Antes de gravar qualquer pedido ou pagamento, e sempre na mesma ordem: assim duas importações ao
     * mesmo tempo não se travam ao criar os mesmos fornecedores.
     */
    private Map<TaxId, UUID> ensureSuppliers(Stream<Map.Entry<TaxId, Optional<String>>> cited) {
        Map<TaxId, Optional<String>> names = new TreeMap<>(Comparator.comparing(TaxId::value));
        cited.forEach(entry -> names.putIfAbsent(entry.getKey(), entry.getValue()));
        Map<TaxId, UUID> ids = new HashMap<>();
        names.forEach((taxId, name) -> ids.put(taxId, suppliers.ensureFromCsv(taxId, name.orElse(null))));
        return ids;
    }

    private void csvProcessed(UUID documentId, Collection<UUID> companyIds, String version) {
        // um arquivo de várias empresas não é de nenhuma delas na listagem
        UUID companyId = companyIds.size() == 1 ? companyIds.iterator().next() : null;
        documents.processed(documentId, new Extraction(companyId, null, version));
        imported(documentId);
    }

    private void imported(UUID documentId) {
        events.publishEvent(new RecordsImported(TenantContext.current(), documentId));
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
