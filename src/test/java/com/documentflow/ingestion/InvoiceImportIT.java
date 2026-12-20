package com.documentflow.ingestion;

import static com.documentflow.support.NfeXml.installment;
import static com.documentflow.support.NfeXml.item;
import static com.documentflow.support.NfeXml.replace;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.documentflow.document.DocumentType;
import com.documentflow.ingestion.parser.DocumentParser;
import com.documentflow.ingestion.parser.ParseResult;
import com.documentflow.records.InvoiceContent;
import com.documentflow.records.InvoiceRecords;
import com.documentflow.shared.tenant.TenantContext;
import com.documentflow.support.ApiIntegrationTest;
import com.documentflow.support.MutableClock;
import com.documentflow.support.NfeXml;
import com.jayway.jsonpath.JsonPath;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Do arquivo enviado à nota gravada, sem a fila: rejeições, reenvios, cancelamentos e corridas.
 * O relógio e o espião são os mesmos do {@link PipelineIT}, para os dois dividirem o contexto.
 */
@Import(MutableClock.Configuration.class)
@ExtendWith(OutputCaptureExtension.class)
class InvoiceImportIT extends ApiIntegrationTest {

    private static final Duration WAIT = Duration.ofSeconds(30);

    @Autowired
    private MutableClock clock;
    @Autowired
    private TransactionTemplate tx;
    @Autowired
    private InvoiceRecords records;
    @Autowired
    private List<DocumentParser> parsers;
    @MockitoSpyBean
    private IngestionHandler handler;

    private Session owner;

    @BeforeEach
    void start() throws Exception {
        clock.reset();
        owner = register("Importação");
    }

    @Test
    void aValidInvoiceBecomesARecord() throws Exception {
        NfeXml nfe = new NfeXml();

        String documentId = uploadAndProcess(owner, nfe.bytes());

        document(documentId).andExpect(jsonPath("$.status").value("PROCESSED"))
                .andExpect(jsonPath("$.statusReason").value(nullValue()))
                .andExpect(jsonPath("$.companyId").value(companyIdOf(owner)))
                .andExpect(jsonPath("$.relatedAccessKey").value(nfe.key()));
        assertThat(jdbc.sql("SELECT extractor_version FROM document WHERE id = :id")
                .param("id", UUID.fromString(documentId)).query(String.class).single()).isEqualTo("nfe-2");
        invoice(nfe).andExpect(jsonPath("$.accessKey").value(nfe.key()))
                .andExpect(jsonPath("$.series").value(1))
                .andExpect(jsonPath("$.number").value(1042))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.issuedAt").value("2026-09-10T13:15:00Z"))
                .andExpect(jsonPath("$.productsAmount").value(100.00))
                .andExpect(jsonPath("$.totalAmount").value(100.00))
                .andExpect(jsonPath("$.orderReference").value("PC-1001"))
                .andExpect(jsonPath("$.authorizationProtocol").value("135260000001042"))
                .andExpect(jsonPath("$.companyId").value(companyIdOf(owner)))
                .andExpect(jsonPath("$.supplier.taxIdFormatted").value("12.345.678/0001-95"))
                .andExpect(jsonPath("$.supplier.legalName").value(NfeXml.SUPPLIER_NAME))
                .andExpect(jsonPath("$.documentId").value(documentId))
                .andExpect(jsonPath("$.cancellation").value(nullValue()))
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[1].lineNumber").value(2))
                .andExpect(jsonPath("$.items[1].supplierCode").value("P-2"))
                .andExpect(jsonPath("$.items[1].gtin").value("7890000000017"))
                .andExpect(jsonPath("$.items[1].quantity").value(2))
                .andExpect(jsonPath("$.items[1].unitPrice").value(22.5))
                .andExpect(jsonPath("$.items[1].totalAmount").value(45.00))
                .andExpect(jsonPath("$.items[1].orderLineReference").value(2))
                .andExpect(jsonPath("$.installments", hasSize(2)))
                .andExpect(jsonPath("$.installments[0].number").value("001"))
                .andExpect(jsonPath("$.installments[0].dueDate").value("2026-10-10"))
                .andExpect(jsonPath("$.installments[0].amount").value(60.00));
    }

    @Test
    void theLargestInvoiceOfTheLayoutIsSaved() throws Exception {
        StringBuilder items = new StringBuilder();
        for (int i = 1; i <= 990; i++) {
            items.append(item(i, "1", "1", "1.00"));
        }
        NfeXml nfe = new NfeXml().items("990.00", items.toString());

        uploadAndProcess(owner, nfe.bytes());

        invoice(nfe).andExpect(jsonPath("$.items", hasSize(990)))
                .andExpect(jsonPath("$.items[989].lineNumber").value(990));
    }

    @Test
    void anInvalidInvoiceIsRejectedWithEveryReasonAndNothingIsSaved() throws Exception {
        String xml = replace(replace(new NfeXml().xml(), "<qCom>10.0000</qCom>", "<qCom>dez</qCom>"),
                "<serie>1</serie>", "");
        xml = replace(xml, "<vNF>100.00</vNF>", "<vNF></vNF>");

        String documentId = uploadAndProcess(owner, xml.getBytes(StandardCharsets.UTF_8));

        document(documentId).andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.statusReason").value(
                        "Falta o campo obrigatório série (serie). Há mais 2 problemas."));
        issues(documentId, "?size=2&page=0").andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.content[0].code").value("MISSING_FIELD"))
                .andExpect(jsonPath("$.content[0].field").value("NFe/infNFe/ide/serie"))
                .andExpect(jsonPath("$.content[0].lineNumber").value(nullValue()))
                .andExpect(jsonPath("$.content[1].code").value("INVALID_FIELD"))
                .andExpect(jsonPath("$.content[1].lineNumber").value(1));
        read("/api/v1/invoices").andExpect(jsonPath("$.totalElements").value(0));
        read("/api/v1/suppliers").andExpect(jsonPath("$.totalElements").value(0));

        reprocess(documentId);
        issues(documentId, "").andExpect(jsonPath("$.totalElements").value(3));
    }

    @Test
    void anXmlWithAnExternalEntityAfterTheUploadCheckIsRejectedToo() throws Exception {
        // o DOCTYPE já é recusado no envio; uma entidade solta só aparece ao ler o arquivo inteiro
        String xml = replace(new NfeXml().xml(), NfeXml.SUPPLIER_NAME, "&x;");

        String documentId = uploadAndProcess(owner, xml.getBytes(StandardCharsets.UTF_8));

        document(documentId).andExpect(jsonPath("$.status").value("REJECTED"));
        issues(documentId, "").andExpect(jsonPath("$.content[0].code").value("MALFORMED_XML"));
    }

    @Test
    void anInvoiceForAnUnknownCompanyWaitsForItsRegistration() throws Exception {
        NfeXml nfe = new NfeXml().recipient(CNPJ_ALPHANUMERIC);
        String documentId = uploadAndProcess(owner, nfe.bytes());
        document(documentId).andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.statusReason").value("A nota é para o CNPJ 12.ABC.345/01DE-35, que não está "
                        + "entre as empresas cadastradas. Cadastre a empresa e reprocesse o documento."));
        issues(documentId, "").andExpect(jsonPath("$.content[0].code").value("COMPANY_NOT_REGISTERED"));

        String company = mvc.perform(json(as(owner, post("/api/v1/companies")),
                        "{\"taxId\": \"%s\", \"legalName\": \"Filial\"}".formatted(CNPJ_ALPHANUMERIC)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        reprocess(documentId);

        document(documentId).andExpect(jsonPath("$.status").value("PROCESSED"))
                .andExpect(jsonPath("$.statusReason").value(nullValue()));
        issues(documentId, "").andExpect(jsonPath("$.totalElements").value(0));
        invoice(nfe).andExpect(jsonPath("$.companyId").value(JsonPath.<String>read(company, "$.id")));
    }

    @Test
    void anInvoiceForAnInactiveCompanyIsRejected() throws Exception {
        mvc.perform(as(owner, patchJson("/api/v1/companies/" + companyIdOf(owner), "{\"active\": false}")))
                .andExpect(status().isOk());

        String documentId = uploadAndProcess(owner, nfeXml());

        document(documentId).andExpect(jsonPath("$.status").value("REJECTED"));
        issues(documentId, "").andExpect(jsonPath("$.content[0].code").value("COMPANY_INACTIVE"));
    }

    @Test
    void aFileWithoutAParserIsOnlyCheckedForIntegrity() throws Exception {
        String body = upload(owner, "nota.pdf", "%PDF-1.4\n%%EOF\n".getBytes(StandardCharsets.UTF_8), null)
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        String documentId = JsonPath.read(body, "$.id");

        process(documentId);

        document(documentId).andExpect(jsonPath("$.status").value("PROCESSED"))
                .andExpect(jsonPath("$.relatedAccessKey").value(nullValue()));
    }

    @Test
    void theFirstVersionOfAnInvoiceWinsAndTheOthersAreCompared() throws Exception {
        NfeXml nfe = new NfeXml();
        String first = uploadAndProcess(owner, nfe.bytes());
        String sameContent = uploadAndProcess(owner, nfe.comment("outro arquivo, mesma nota").bytes());
        String otherTotal = uploadAndProcess(owner, nfe.total("999.99").bytes());
        String otherItem = uploadAndProcess(owner, replace(new NfeXml().xml(), "Produto 2", "Outro produto")
                .getBytes(StandardCharsets.UTF_8));

        read("/api/v1/invoices").andExpect(jsonPath("$.totalElements").value(1));
        invoice(nfe).andExpect(jsonPath("$.totalAmount").value(100.00))
                .andExpect(jsonPath("$.documentId").value(first))
                .andExpect(jsonPath("$.items[1].description").value("Produto 2"));
        read("/api/v1/invoices/" + invoiceId(nfe) + "/sources")
                .andExpect(jsonPath("$.content[*].documentId", contains(first, sameContent, otherTotal, otherItem)))
                .andExpect(jsonPath("$.content[*].origin", contains(true, false, false, false)))
                .andExpect(jsonPath("$.content[*].contentDiffers", contains(false, false, true, true)))
                .andExpect(jsonPath("$.content[*].totalAmount", contains(100.00, 100.00, 999.99, 100.00)));
        for (String documentId : List.of(first, sameContent, otherTotal, otherItem)) {
            document(documentId).andExpect(jsonPath("$.status").value("PROCESSED"));
        }
    }

    /** Notas gravadas antes de o desconto ser lido não podem parecer alteradas quando reenviadas. */
    @Test
    void aResentFileOfAnInvoiceReadBeforeTheDiscountExistedIsNotADifferentVersion() throws Exception {
        NfeXml nfe = new NfeXml();
        uploadAndProcess(owner, nfe.bytes());
        jdbc.sql("UPDATE invoice_item SET discount_amount = NULL WHERE organization_id = :org")
                .param("org", UUID.fromString(owner.organizationId())).update();

        uploadAndProcess(owner, nfe.comment("de novo").bytes());

        mvc.perform(as(owner, get("/api/v1/invoices/" + firstIdIn(owner, "/api/v1/invoices") + "/sources")))
                .andExpect(jsonPath("$.content[*].contentDiffers", contains(false, false)));
    }

    @Test
    void reprocessingKeepsTheSameRowsAndIds() throws Exception {
        NfeXml nfe = new NfeXml();
        String first = uploadAndProcess(owner, nfe.bytes());
        String resent = uploadAndProcess(owner, nfe.total("999.99").bytes());
        String before = body(invoice(nfe));

        reprocess(first);
        reprocess(resent);

        assertThat(body(invoice(nfe))).isEqualTo(before);
        read("/api/v1/invoices/" + invoiceId(nfe) + "/sources")
                .andExpect(jsonPath("$.content[*].contentDiffers", contains(false, true)));
        read("/api/v1/invoices").andExpect(jsonPath("$.totalElements").value(1));
        read("/api/v1/suppliers").andExpect(jsonPath("$.totalElements").value(1));
    }

    /** O que aconteceria se uma versão nova do parser lesse outra coisa do mesmo arquivo. */
    @Test
    void aNewReadingOfTheSameDocumentUpdatesTheLinesWithoutRecreatingThem() throws Exception {
        NfeXml nfe = new NfeXml();
        String documentId = uploadAndProcess(owner, nfe.bytes());
        String before = body(invoice(nfe));
        InvoiceContent other = parse(new NfeXml().total("90.00").items("90.00",
                        replace(item(1, "9", "5", "45.00"), "Produto 1", "Novo nome"), item(3, "1", "45", "45.00"))
                .installments(installment("U", "2026-12-01", "90.00")));

        inTransaction(() -> records.record(UUID.fromString(documentId), id(before, "$.companyId"),
                id(before, "$.supplier.id"), other));

        String after = body(invoice(nfe).andExpect(jsonPath("$.totalAmount").value(90.00))
                .andExpect(jsonPath("$.items[*].lineNumber", contains(1, 3)))
                .andExpect(jsonPath("$.items[0].description").value("Novo nome"))
                .andExpect(jsonPath("$.installments", hasSize(1)))
                .andExpect(jsonPath("$.installments[0].number").value("U")));
        assertThat(id(after, "$.id")).isEqualTo(id(before, "$.id"));
        assertThat(id(after, "$.items[0].id")).isEqualTo(id(before, "$.items[0].id"));
    }

    @Test
    void aCancellationAfterTheInvoice() throws Exception {
        NfeXml nfe = new NfeXml();
        uploadAndProcess(owner, nfe.bytes());

        String cancellation = uploadAndProcess(owner, cancellationOf(nfe));

        invoice(nfe).andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.cancellation.cancelledAt").value("2026-09-11T12:00:05Z"))
                .andExpect(jsonPath("$.cancellation.protocol").value("135260000009999"))
                .andExpect(jsonPath("$.cancellation.documentId").value(cancellation));
        document(cancellation).andExpect(jsonPath("$.status").value("PROCESSED"))
                .andExpect(jsonPath("$.companyId").value(companyIdOf(owner)))
                .andExpect(jsonPath("$.relatedAccessKey").value(nfe.key()));
    }

    @Test
    void aCancellationBeforeTheInvoice() throws Exception {
        NfeXml nfe = new NfeXml();
        String cancellation = uploadAndProcess(owner, cancellationOf(nfe));
        document(cancellation).andExpect(jsonPath("$.status").value("PROCESSED"))
                .andExpect(jsonPath("$.companyId").value(nullValue()));

        uploadAndProcess(owner, nfe.bytes());

        invoice(nfe).andExpect(jsonPath("$.status").value("CANCELLED"));
        document(cancellation).andExpect(jsonPath("$.companyId").value(companyIdOf(owner)));
    }

    @Test
    void aSecondCancellationChangesNothingAndReprocessingKeepsTheInvoiceCancelled() throws Exception {
        NfeXml nfe = new NfeXml();
        String invoiceDocument = uploadAndProcess(owner, nfe.bytes());
        String first = uploadAndProcess(owner, cancellationOf(nfe));
        uploadAndProcess(owner, NfeXml.cancellation(nfe.key(), "135260000008888").getBytes(StandardCharsets.UTF_8));

        reprocess(invoiceDocument);
        reprocess(first);

        invoice(nfe).andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.cancellation.documentId").value(first))
                .andExpect(jsonPath("$.cancellation.protocol").value("135260000009999"));
    }

    /** Sem a trava por chave, o cancelamento não veria a nota ainda não confirmada e ela ficaria ativa. */
    @Test
    void aCancellationThatArrivesWhileTheInvoiceIsBeingSaved() throws Exception {
        NfeXml nfe = new NfeXml();
        String invoiceDocument = uploadOk(owner, nfe.bytes());
        String cancellation = uploadOk(owner, cancellationOf(nfe));

        processOneWhileTheOtherIsStillOpen(invoiceDocument, cancellation);

        invoice(nfe).andExpect(jsonPath("$.status").value("CANCELLED"));
        document(cancellation).andExpect(jsonPath("$.status").value("PROCESSED"))
                .andExpect(jsonPath("$.companyId").value(companyIdOf(owner)));
    }

    @Test
    void anInvoiceThatArrivesWhileItsCancellationIsBeingSaved() throws Exception {
        NfeXml nfe = new NfeXml();
        String cancellation = uploadOk(owner, cancellationOf(nfe));
        String invoiceDocument = uploadOk(owner, nfe.bytes());

        processOneWhileTheOtherIsStillOpen(cancellation, invoiceDocument);

        invoice(nfe).andExpect(jsonPath("$.status").value("CANCELLED"));
        document(cancellation).andExpect(jsonPath("$.companyId").value(companyIdOf(owner)));
    }

    /**
     * Na nota avulsa (série 890) a chave leva o CNPJ da SEFAZ, e duas versões podem ter emitentes
     * diferentes. Com o mesmo emitente, só a gravação do fornecedor já faria a segunda esperar, e este
     * teste passaria sem a trava por chave.
     */
    @Test
    void twoVersionsOfTheSameInvoiceAtTheSameTime() throws Exception {
        NfeXml nfe = new NfeXml().series(890).issuerInKey("11444777000161");
        String first = uploadOk(owner, nfe.bytes());
        String second = uploadOk(owner, nfe.issuer(NfeXml.CPF, "Outro emitente").bytes());

        processOneWhileTheOtherIsStillOpen(first, second);

        document(second).andExpect(jsonPath("$.status").value("PROCESSED"));
        invoice(nfe).andExpect(jsonPath("$.documentId").value(first));
        read("/api/v1/invoices/" + invoiceId(nfe) + "/sources")
                .andExpect(jsonPath("$.content[*].contentDiffers", contains(false, true)));
    }

    @Test
    void twoInvoicesOfTheSameNewSupplierAtTheSameTime() throws Exception {
        String first = uploadOk(owner, new NfeXml().number(1).bytes());
        String second = uploadOk(owner, new NfeXml().number(2).bytes());

        processOneWhileTheOtherIsStillOpen(first, second);

        document(second).andExpect(jsonPath("$.status").value("PROCESSED"));
        read("/api/v1/invoices").andExpect(jsonPath("$.totalElements").value(2));
        read("/api/v1/suppliers").andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void theSuppliersNameIsTheOneOnTheMostRecentInvoiceWhateverTheOrderOfArrival() throws Exception {
        uploadAndProcess(owner, invoiceFrom("2026-02-10T10:00:00-03:00", "Nome de Fevereiro", 2));
        uploadAndProcess(owner, invoiceFrom("2026-03-10T10:00:00-03:00", "Nome de Março", 3));
        uploadAndProcess(owner, invoiceFrom("2026-01-10T10:00:00-03:00", "Nome de Janeiro", 1));

        String supplierId = JsonPath.read(body(read("/api/v1/suppliers")
                .andExpect(jsonPath("$.totalElements").value(1))), "$.content[0].id");
        read("/api/v1/suppliers/" + supplierId).andExpect(jsonPath("$.legalName").value("Nome de Março"))
                .andExpect(jsonPath("$.taxIdType").value("CNPJ"));
    }

    @Test
    void invoicesAreFilteredAndSortedByIssueDate() throws Exception {
        NfeXml january = new NfeXml().number(1).issuedAt("2026-01-31T23:30:00-03:00");
        NfeXml february = new NfeXml().number(2).issuedAt("2026-02-10T10:00:00-03:00").issuer(NfeXml.CPF, "Produtor");
        NfeXml march = new NfeXml().number(3).issuedAt("2026-03-10T10:00:00-03:00");
        for (NfeXml nfe : List.of(february, march, january)) {
            uploadAndProcess(owner, nfe.bytes());
        }
        uploadAndProcess(owner, cancellationOf(march));
        String producer = JsonPath.read(body(invoice(february)), "$.supplier.id");

        assertThat(numbers("")).containsExactly(3, 2, 1);
        assertThat(numbers("?size=1&page=1")).containsExactly(2);
        assertThat(numbers("?status=CANCELLED")).containsExactly(3);
        assertThat(numbers("?supplierId=" + producer)).containsExactly(2);
        assertThat(numbers("?companyId=" + companyIdOf(owner))).containsExactly(3, 2, 1);
        assertThat(numbers("?companyId=" + UUID.randomUUID())).isEmpty();
        assertThat(numbers("?number=1")).containsExactly(1);
        assertThat(numbers("?accessKey=" + february.key())).containsExactly(2);
        // 31 de janeiro às 23h30 em Brasília já é fevereiro em Greenwich
        assertThat(numbers("?from=2026-01-31&to=2026-01-31")).containsExactly(1);
        assertThat(numbers("?from=2026-02-01")).containsExactly(3, 2);

        read("/api/v1/invoices?accessKey=123").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Chave de acesso inválida."));
        read("/api/v1/invoices?from=2026-02-01&to=2026-01-01").andExpect(status().isBadRequest());
        read("/api/v1/invoices/" + UUID.randomUUID()).andExpect(status().isNotFound());
    }

    /** RNF-13 e LGPD: a chave de acesso de um produtor rural contém o CPF dele. */
    @Test
    void nothingFromTheDocumentGoesToTheLog(CapturedOutput output) throws Exception {
        NfeXml accepted = new NfeXml().issuer(NfeXml.CPF, "Produtor");
        String rejected = replace(new NfeXml().number(5).issuer(NfeXml.CPF, "Produtor").xml(),
                "<vNF>100.00</vNF>", "<vNF>errado</vNF>");

        uploadAndProcess(owner, accepted.bytes());
        uploadAndProcess(owner, rejected.getBytes(StandardCharsets.UTF_8));

        assertThat(output.getAll()).contains("INVALID_FIELD")
                .doesNotContain(NfeXml.CPF, accepted.key(), "errado", "Produtor");
    }

    /**
     * Processa o primeiro documento e, com a transação dele ainda aberta, começa o segundo. Só segue
     * depois de o banco mostrar que o segundo está esperando o primeiro.
     */
    private void processOneWhileTheOtherIsStillOpen(String first, String second) throws Exception {
        CountDownLatch saved = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        doAnswer(invocation -> {
            Runnable real = (Runnable) invocation.callRealMethod();
            return (Runnable) () -> {
                real.run();
                saved.countDown();
                awaitQuietly(release);
            };
        }).when(handler).run(argThat(job -> job != null && job.documentId().toString().equals(first)));

        CompletableFuture<Void> firstRun = CompletableFuture.runAsync(() -> process(first));
        CompletableFuture<Void> secondRun;
        try {
            assertThat(saved.await(30, TimeUnit.SECONDS)).isTrue();
            secondRun = CompletableFuture.runAsync(() -> process(second));
            await().atMost(WAIT).until(() -> jdbc.sql(
                    "SELECT count(*) FROM pg_stat_activity WHERE datname = current_database() AND wait_event_type = 'Lock'")
                    .query(Long.class).single() == 1);
        } finally {
            release.countDown();
        }
        firstRun.get(30, TimeUnit.SECONDS);
        secondRun.get(30, TimeUnit.SECONDS);
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            latch.await(60, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private void inTransaction(Runnable work) {
        TenantContext.callAs(UUID.fromString(owner.organizationId()), () -> {
            tx.executeWithoutResult(status -> work.run());
            return null;
        });
    }

    private InvoiceContent parse(NfeXml nfe) {
        DocumentParser parser = parsers.stream().filter(p -> p.type() == DocumentType.NFE).findFirst().orElseThrow();
        return ((ParseResult.Invoice) parser.parse(new ByteArrayInputStream(nfe.bytes()))).content();
    }

    private static byte[] invoiceFrom(String issuedAt, String supplierName, int number) {
        return new NfeXml().issuedAt(issuedAt).issuer(NfeXml.SUPPLIER, supplierName).number(number).bytes();
    }

    private static byte[] cancellationOf(NfeXml nfe) {
        return NfeXml.cancellation(nfe.key()).getBytes(StandardCharsets.UTF_8);
    }

    private void reprocess(String documentId) throws Exception {
        mvc.perform(as(owner, post("/api/v1/documents/" + documentId + "/reprocess"))).andExpect(status().isAccepted());
        process(documentId);
    }

    private ResultActions read(String url) throws Exception {
        return mvc.perform(as(owner, get(url)));
    }

    private ResultActions document(String id) throws Exception {
        return read("/api/v1/documents/" + id).andExpect(status().isOk());
    }

    private ResultActions issues(String documentId, String query) throws Exception {
        return read("/api/v1/documents/" + documentId + "/issues" + query).andExpect(status().isOk());
    }

    private String invoiceId(NfeXml nfe) throws Exception {
        return JsonPath.read(body(read("/api/v1/invoices?accessKey=" + nfe.key())
                .andExpect(jsonPath("$.totalElements").value(1))), "$.content[0].id");
    }

    private ResultActions invoice(NfeXml nfe) throws Exception {
        return read("/api/v1/invoices/" + invoiceId(nfe)).andExpect(status().isOk());
    }

    private List<Integer> numbers(String query) throws Exception {
        return JsonPath.read(body(read("/api/v1/invoices" + query).andExpect(status().isOk())),
                "$.content[*].number");
    }

    private static String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private static UUID id(String json, String path) {
        return UUID.fromString(JsonPath.read(json, path));
    }
}
