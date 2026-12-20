package com.documentflow.reconciliation;

import static com.documentflow.support.CsvFiles.orderLine;
import static com.documentflow.support.CsvFiles.orders;
import static com.documentflow.support.CsvFiles.paymentLine;
import static com.documentflow.support.CsvFiles.payments;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.documentflow.support.ApiIntegrationTest;
import com.documentflow.support.CsvFiles;
import com.documentflow.support.NfeXml;
import com.jayway.jsonpath.JsonPath;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Pedidos e pagamentos importados por CSV e os vínculos deles com as notas, do arquivo à API. */
class LinkingIT extends ApiIntegrationTest {

    private Session owner;

    @BeforeEach
    void start() throws Exception {
        owner = register("Vinculação");
    }

    @Test
    void anOrderAlreadyThereIsLinkedWhenTheInvoiceArrives() throws Exception {
        String orderDocument = importOrders(twoLines("PC-1001"));
        NfeXml nfe = new NfeXml();

        uploadAndProcess(owner, nfe.bytes());

        assertThat(orderLinks()).extracting(l -> l.get("matchMethod")).containsExactly("ORDER_REFERENCE");
        assertThat(itemLinks()).extracting(l -> l.get("matchMethod")).containsExactly("ORDER_REFERENCE",
                "ORDER_REFERENCE");
        mvc.perform(as(owner, get("/api/v1/purchase-orders/" + orderId("PC-1001"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.documentId").value(orderDocument))
                .andExpect(jsonPath("$.totalAmount").value(100.00))
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[0].quantity").value(10))
                .andExpect(jsonPath("$.items[0].unitPrice").value(5.5))
                // o nome que veio na nota vale mais que o do CSV
                .andExpect(jsonPath("$.supplier.legalName").value(NfeXml.SUPPLIER_NAME));
    }

    @Test
    void anOrderAndAPaymentThatArriveLaterAreLinkedToTheInvoice() throws Exception {
        NfeXml nfe = new NfeXml();
        uploadAndProcess(owner, nfe.bytes());
        assertThat(orderLinks()).isEmpty();

        importOrders(twoLines("PC-1001"));
        importPayments(paymentLine("PAG-1", "100,00", nfe.key(), null));

        assertThat(orderLinks()).hasSize(1);
        assertThat(itemLinks()).hasSize(2);
        assertThat(paymentLinks()).extracting(l -> l.get("matchMethod"), l -> l.get("allocatedAmount"))
                .containsExactly(tuple("ACCESS_KEY", 100.00));
    }

    @Test
    void theInvoiceThatArrivesAfterThePaymentIsFoundByItsNumber() throws Exception {
        importPayments(paymentLine("PAG-1", "60,00", null, 1042));
        mvc.perform(as(owner, get("/api/v1/payments")))
                .andExpect(jsonPath("$.content[0].supplier.legalName").value("(nome não informado)"));

        uploadAndProcess(owner, new NfeXml().bytes());

        assertThat(paymentLinks()).extracting(l -> l.get("matchMethod")).containsExactly("INVOICE_NUMBER");
        mvc.perform(as(owner, get("/api/v1/payments")))
                .andExpect(jsonPath("$.content[0].amount").value(60.00))
                .andExpect(jsonPath("$.content[0].invoiceNumber").value(1042))
                .andExpect(jsonPath("$.content[0].supplier.legalName").value(NfeXml.SUPPLIER_NAME));
    }

    /** Critério de pronto da fase: reimportar não duplica nada e preserva o que o usuário decidiu. */
    @Test
    void reimportingDuplicatesNothingAndKeepsWhatTheUserDecided() throws Exception {
        String[] lines = {orderLine("PC-1001", 1, "A-1", "10", "5,50"), orderLine("PC-1001", 2, "A-2", "2", "22,50"),
                orderLine("PC-2002", 1, "A-9", "10", "5,50")};
        byte[] orderFile = orders(lines);
        byte[] paymentFile = payments(paymentLine("PAG-1", "100,00", null, 1042));
        NfeXml nfe = new NfeXml();
        String orderDocument = importOrders(orderFile);
        String paymentDocument = importPayments(paymentFile);
        String invoiceDocument = uploadAndProcess(owner, nfe.bytes());
        List<Object> invoiceItemIds = List.of(invoiceItemId(0), invoiceItemId(1));

        // o usuário troca o item 1 de pedido, desfaz o item 2 e aloca só parte do pagamento
        String manualItem = idOf(mvc.perform(as(owner, json(post("/api/v1/links/invoice-items"),
                        "{\"invoiceItemId\": \"%s\", \"purchaseOrderItemId\": \"%s\"}"
                                .formatted(invoiceItemId(0), orderItemId("PC-2002", 0)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.matchMethod").value("MANUAL")));
        unlink("invoice-items", itemLinks().stream()
                .filter(l -> "ORDER_REFERENCE".equals(l.get("matchMethod")))
                .map(l -> (String) l.get("id")).findFirst().orElseThrow());
        mvc.perform(as(owner, json(post("/api/v1/links/payments"),
                        "{\"paymentId\": \"%s\", \"invoiceId\": \"%s\", \"allocatedAmount\": 40}"
                                .formatted(firstIdIn(owner, "/api/v1/payments"), invoiceId()))))
                .andExpect(status().isOk());

        List<String> orderIds = ids("/api/v1/purchase-orders");
        List<Object> orderItemIds = List.of(orderItemId("PC-1001", 0), orderItemId("PC-1001", 1),
                orderItemId("PC-2002", 0));
        List<Map<String, Object>> orderLinks = orderLinks();
        List<Map<String, Object>> itemLinks = itemLinks();
        List<Map<String, Object>> paymentLinks = paymentLinks();
        assertThat(orderLinks).hasSize(2);
        assertThat(itemLinks).extracting(l -> l.get("id")).containsExactly(manualItem);
        assertThat(paymentLinks).extracting(l -> l.get("matchMethod"), l -> l.get("allocatedAmount"))
                .containsExactly(tuple("MANUAL", 40.0));

        // o mesmo documento reprocessado, a nota inclusive
        for (String documentId : List.of(orderDocument, paymentDocument, invoiceDocument)) {
            mvc.perform(as(owner, post("/api/v1/documents/" + documentId + "/reprocess")))
                    .andExpect(status().isAccepted());
            process(documentId);
        }
        // o mesmo conteúdo em outro arquivo (BOM), que não é barrado como duplicado
        importOrders(("\uFEFF" + new String(orderFile, StandardCharsets.UTF_8)).getBytes(StandardCharsets.UTF_8));
        importPayments(("\uFEFF" + new String(paymentFile, StandardCharsets.UTF_8))
                .getBytes(StandardCharsets.UTF_8));
        uploadAndProcess(owner, nfe.comment("de novo").bytes());
        // e um arquivo que muda o preço de um item
        lines[2] = orderLine("PC-2002", 1, "A-9", "10", "6,00");
        importOrders(orders(lines));

        assertThat(ids("/api/v1/purchase-orders")).isEqualTo(orderIds);
        assertThat(List.<Object>of(orderItemId("PC-1001", 0), orderItemId("PC-1001", 1), orderItemId("PC-2002", 0)))
                .isEqualTo(orderItemIds);
        assertThat(ids("/api/v1/payments")).hasSize(1);
        assertThat(ids("/api/v1/invoices")).hasSize(1);
        assertThat(List.<Object>of(invoiceItemId(0), invoiceItemId(1))).isEqualTo(invoiceItemIds);
        assertThat(orderLinks()).isEqualTo(orderLinks);
        assertThat(itemLinks()).isEqualTo(itemLinks);
        assertThat(paymentLinks()).isEqualTo(paymentLinks);
        mvc.perform(as(owner, get("/api/v1/purchase-orders/" + orderId("PC-2002"))))
                .andExpect(jsonPath("$.totalAmount").value(60.00));
        assertThat(jdbc.sql("SELECT count(*) FROM audit_log WHERE organization_id = :org "
                        + "AND action = 'PURCHASE_ORDER_REPLACED'")
                .param("org", UUID.fromString(owner.organizationId())).query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void anOlderFileProcessedLaterDoesNotUndoANewerOne() throws Exception {
        String older = uploadCsv(orders(orderLine("PC-1001", 1, "A-1", "10", "5,50")), "PURCHASE_ORDER_CSV");
        String newer = uploadCsv(orders(orderLine("PC-1001", 1, "A-1", "10", "7,00")), "PURCHASE_ORDER_CSV");

        process(newer);
        process(older);

        mvc.perform(as(owner, get("/api/v1/purchase-orders/" + orderId("PC-1001"))))
                .andExpect(jsonPath("$.totalAmount").value(70.00))
                .andExpect(jsonPath("$.documentId").value(newer));
    }

    /** Se a linha passou a ser de outro produto, o vínculo feito com o antigo não passa para o novo. */
    @Test
    void aLineThatBecomesAnotherProductLosesItsLinks() throws Exception {
        importOrders(orders(orderLine("PC-2002", 1, "A-1", "10", "5,50")));
        uploadAndProcess(owner, new NfeXml().bytes());
        mvc.perform(as(owner, json(post("/api/v1/links/invoice-items"),
                        "{\"invoiceItemId\": \"%s\", \"purchaseOrderItemId\": \"%s\"}"
                                .formatted(invoiceItemId(0), orderItemId("PC-2002", 0)))))
                .andExpect(status().isOk());

        importOrders(orders(orderLine("PC-2002", 1, "OUTRO", "10", "5,50")));

        assertThat(itemLinks()).isEmpty();
        assertThat(orderLinks()).hasSize(1);
    }

    @Test
    void anUnlinkedOrderStaysUnlinkedUntilTheUserLinksItAgain() throws Exception {
        String orderDocument = importOrders(twoLines("PC-1001"));
        uploadAndProcess(owner, new NfeXml().bytes());

        unlink("invoice-orders", (String) orderLinks().getFirst().get("id"));
        mvc.perform(as(owner, post("/api/v1/documents/" + orderDocument + "/reprocess")))
                .andExpect(status().isAccepted());
        process(orderDocument);

        assertThat(orderLinks()).isEmpty();
        assertThat(itemLinks()).isEmpty();

        mvc.perform(as(owner, json(post("/api/v1/links/invoice-orders"),
                        "{\"invoiceId\": \"%s\", \"purchaseOrderId\": \"%s\"}"
                                .formatted(invoiceId(), orderId("PC-1001")))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.matchMethod").value("MANUAL"));
        assertThat(itemLinks()).hasSize(2);
    }

    @Test
    void theItemCodeMappingLinksAndUnlinksRightAway() throws Exception {
        importOrders(orders(orderLine("PC-1001", 7, "INT-1", "10", "5,50")));
        // sem o número da linha do pedido nos itens, e o GTIN não está no pedido
        String xml = new NfeXml().xml().replaceAll("<xPed>PC-1001</xPed><nItemPed>\\d</nItemPed>", "");
        uploadAndProcess(owner, xml.getBytes(StandardCharsets.UTF_8));
        assertThat(itemLinks()).isEmpty();
        String supplier = firstIdIn(owner, "/api/v1/suppliers");

        String mappingId = idOf(mvc.perform(as(owner, json(put("/api/v1/suppliers/" + supplier + "/item-codes"),
                        "{\"supplierCode\": \" P-1 \", \"internalCode\": \"INT-1\"}")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.supplierCode").value("P-1")));

        assertThat(itemLinks()).extracting(l -> l.get("matchMethod")).containsExactly("SUPPLIER_CODE");

        mvc.perform(as(owner, delete("/api/v1/suppliers/" + supplier + "/item-codes/" + mappingId)))
                .andExpect(status().isNoContent());

        assertThat(itemLinks()).isEmpty();
        mvc.perform(as(owner, get("/api/v1/suppliers/" + supplier + "/item-codes")))
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void aPaymentIsNeverAllocatedBeyondItsAmount() throws Exception {
        NfeXml first = new NfeXml();
        NfeXml second = new NfeXml().number(2000);
        uploadAndProcess(owner, first.bytes());
        uploadAndProcess(owner, second.bytes());
        importPayments(paymentLine("PAG-1", "100,00", first.key(), null));
        String payment = firstIdIn(owner, "/api/v1/payments");
        String automatic = (String) paymentLinks().getFirst().get("invoiceId");
        String other = ids("/api/v1/invoices").stream().filter(id -> !id.equals(automatic)).findFirst().orElseThrow();

        // o vínculo feito à mão tira o palpite do sistema
        linkPayment(payment, other, "\"allocatedAmount\": 30").andExpect(status().isOk());
        assertThat(paymentLinks()).extracting(l -> l.get("invoiceId")).containsExactly(other);

        linkPayment(payment, automatic, "\"allocatedAmount\": 70.01").andExpect(status().isConflict());
        linkPayment(payment, automatic, "\"allocatedAmount\": 0").andExpect(status().isBadRequest());
        linkPayment(payment, automatic, "\"allocatedAmount\": null").andExpect(status().isOk())
                .andExpect(jsonPath("$.allocatedAmount").value(70.00));
        linkPayment(payment, other, "\"allocatedAmount\": 30.01").andExpect(status().isConflict());
        assertThat(paymentLinks()).hasSize(2);
    }

    @Test
    void anInvalidFileIsRejectedWithEveryProblemAndNothingIsSaved() throws Exception {
        String documentId = importOrders(orders(
                orderLine("PC-1", 1, "A-1", "dez", "5,50"),
                orderLine("PC-2", 1, "A-1", "10", "5.50"),
                orderLine("PC-3", 1, "A-1", "10", "5,50")));

        mvc.perform(as(owner, get("/api/v1/documents/" + documentId)))
                .andExpect(jsonPath("$.status").value("REJECTED"));
        String issues = mvc.perform(as(owner, get("/api/v1/documents/" + documentId + "/issues")))
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<Integer>>read(issues, "$.content[*].lineNumber")).containsExactly(2, 3);
        assertThat(issues).doesNotContain("dez").doesNotContain("5.50");
        assertThat(ids("/api/v1/purchase-orders")).isEmpty();
        mvc.perform(as(owner, get("/api/v1/suppliers"))).andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void aFileOfACompanyThatIsNotRegisteredIsRejected() throws Exception {
        String documentId = importPayments(paymentLine("PAG-1", "10,00", null, 1)
                .replace("11222333000181", "45997418000153"));

        mvc.perform(as(owner, get("/api/v1/documents/" + documentId + "/issues")))
                .andExpect(jsonPath("$.content[0].code").value("COMPANY_NOT_REGISTERED"));
        assertThat(ids("/api/v1/payments")).isEmpty();
    }

    @Test
    void theTemplatesAreWhatTheImportExpects() throws Exception {
        mvc.perform(as(owner, get("/api/v1/csv-templates/PURCHASE_ORDER_CSV")))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"pedidos.csv\""))
                .andExpect(content().contentType("text/csv;charset=UTF-8"))
                .andExpect(content().bytes(("\uFEFF" + CsvFiles.ORDER_HEADER + "\r\n")
                        .getBytes(StandardCharsets.UTF_8)));
        mvc.perform(as(owner, get("/api/v1/csv-templates/PAYMENT_CSV")))
                .andExpect(content().bytes(("\uFEFF" + CsvFiles.PAYMENT_HEADER + "\r\n")
                        .getBytes(StandardCharsets.UTF_8)));
        mvc.perform(as(owner, get("/api/v1/csv-templates/NFE"))).andExpect(status().isNotFound());
    }

    /** O job tem 5 minutos; um arquivo grande precisa caber com folga. */
    @Test
    void aFileWithTenThousandLinesIsImportedAndLinkedWellWithinTheJobTimeout() throws Exception {
        String[] lines = new String[10_000];
        for (int i = 0; i < lines.length; i++) {
            lines[i] = orderLine("PC-" + (1001 + i / 5), 1 + i % 5, "A-" + i, "10", "5,50");
        }
        uploadAndProcess(owner, new NfeXml().bytes());
        String documentId = uploadCsv(orders(lines), "PURCHASE_ORDER_CSV");

        long start = System.nanoTime();
        process(documentId);
        Duration took = Duration.ofNanos(System.nanoTime() - start);

        System.out.println("10.000 linhas importadas e vinculadas em " + took.toMillis() + " ms");
        assertThat(took).isLessThan(Duration.ofMinutes(2));
        mvc.perform(as(owner, get("/api/v1/purchase-orders?size=1")))
                .andExpect(jsonPath("$.totalElements").value(2000));
        assertThat(itemLinks()).hasSize(2);
    }

    /** Os arquivos que o README manda enviar precisam continuar funcionando juntos. */
    @Test
    void theExampleFilesOfTheReadmeAreLinked() throws Exception {
        owner = register("Exemplo do README", uniqueEmail("exemplo"), CNPJ_ALPHANUMERIC);
        importOrders(fixture("csv/pedidos.csv"));
        uploadAndProcess(owner, fixture("nfe/nota.xml"));
        importPayments(fixture("csv/pagamentos.csv"));

        assertThat(orderLinks()).hasSize(1);
        assertThat(itemLinks()).hasSize(2);
        assertThat(paymentLinks()).extracting(l -> l.get("matchMethod"))
                .containsExactlyInAnyOrder("ACCESS_KEY", "INVOICE_NUMBER");
        mvc.perform(as(owner, get("/api/v1/findings?status=OPEN"))).andExpect(jsonPath("$.totalElements").value(0));

        // o cancelamento confere sozinho: a nota já estava paga, e o pedido vencido fica sem nota
        uploadAndProcess(owner, fixture("nfe/cancelamento.xml"));

        assertThat(this.<List<String>>read(get("/api/v1/findings?status=OPEN"), "$.content[*].ruleCode"))
                .containsExactlyInAnyOrder("CANCELLED_INVOICE_PAID", "ORDER_NOT_INVOICED");
    }

    private byte[] fixture(String name) throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/fixtures/" + name)) {
            return in.readAllBytes();
        }
    }

    private static byte[] twoLines(String orderNumber) {
        return orders(orderLine(orderNumber, 1, "A-1", "10", "5,50"), orderLine(orderNumber, 2, "A-2", "2", "22,50"));
    }

    private String uploadCsv(byte[] file, String type) throws Exception {
        return idOf(upload(owner, "dados.csv", file, type).andExpect(status().isAccepted()));
    }

    private String importOrders(byte[] file) throws Exception {
        String documentId = uploadCsv(file, "PURCHASE_ORDER_CSV");
        process(documentId);
        return documentId;
    }

    private String importPayments(byte[] file) throws Exception {
        String documentId = uploadCsv(file, "PAYMENT_CSV");
        process(documentId);
        return documentId;
    }

    private String importPayments(String line) throws Exception {
        return importPayments(payments(line));
    }

    private static String idOf(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id");
    }

    private <T> T read(MockHttpServletRequestBuilder request, String path) throws Exception {
        return JsonPath.read(mvc.perform(as(owner, request)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), path);
    }

    private List<String> ids(String url) throws Exception {
        return read(get(url), "$.content[*].id");
    }

    private String invoiceId() throws Exception {
        return firstIdIn(owner, "/api/v1/invoices");
    }

    private String invoiceItemId(int index) throws Exception {
        return read(get("/api/v1/invoices/" + invoiceId()), "$.items[" + index + "].id");
    }

    private String orderId(String orderNumber) throws Exception {
        return firstIdIn(owner, "/api/v1/purchase-orders?orderNumber=" + orderNumber);
    }

    private String orderItemId(String orderNumber, int index) throws Exception {
        return read(get("/api/v1/purchase-orders/" + orderId(orderNumber)), "$.items[" + index + "].id");
    }

    private List<Map<String, Object>> orderLinks() throws Exception {
        return read(get("/api/v1/links/invoice-orders"), "$.content");
    }

    private List<Map<String, Object>> itemLinks() throws Exception {
        return read(get("/api/v1/links/invoice-items"), "$.content");
    }

    private List<Map<String, Object>> paymentLinks() throws Exception {
        return read(get("/api/v1/links/payments"), "$.content");
    }

    private void unlink(String kind, String linkId) throws Exception {
        mvc.perform(as(owner, delete("/api/v1/links/" + kind + "/" + linkId))).andExpect(status().isNoContent());
    }

    private ResultActions linkPayment(String paymentId, String invoiceId, String amount) throws Exception {
        return mvc.perform(as(owner, json(post("/api/v1/links/payments"),
                "{\"paymentId\": \"%s\", \"invoiceId\": \"%s\", %s}".formatted(paymentId, invoiceId, amount))));
    }
}
