package com.documentflow.reconciliation;

import static com.documentflow.support.CsvFiles.orderLine;
import static com.documentflow.support.CsvFiles.orders;
import static com.documentflow.support.CsvFiles.paymentLine;
import static com.documentflow.support.CsvFiles.payments;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.documentflow.reconciliation.application.DailyConference;
import com.documentflow.support.ApiIntegrationTest;
import com.documentflow.support.MutableClock;
import com.documentflow.support.NfeXml;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.ResultActions;

/** A conferência do arquivo à API, com dados sintéticos e divergências plantadas. */
@Import(MutableClock.Configuration.class)
class ReconciliationIT extends ApiIntegrationTest {

    private static final String BRANCH = "12345678000276";
    private static final String OTHER_SUPPLIER = "45997418000153";
    private static final String SECOND_COMPANY = "45997418000153";

    @Autowired
    private MutableClock clock;
    @Autowired
    private DailyConference dailyConference;

    private Session owner;

    @BeforeEach
    void start() throws Exception {
        clock.reset();
        owner = register("Conferência");
    }

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    /**
     * Critério de pronto da fase: cada regra tem pelo menos uma divergência plantada, todas são achadas e
     * nada além delas, com registros corretos misturados.
     */
    @Test
    void everyPlantedDivergenceIsFoundAndNothingElse() throws Exception {
        mvc.perform(as(owner, json(post("/api/v1/companies"),
                        "{\"taxId\": \"%s\", \"legalName\": \"Segunda Empresa Ltda\"}".formatted(SECOND_COMPANY))))
                .andExpect(status().isCreated());
        LocalDate today = today();

        List<String> orderLines = new ArrayList<>();
        for (String order : List.of("PC-101", "PC-102", "PC-103", "PC-104", "PC-106", "PC-112-OUTRO", "PC-115",
                "PC-116", "PC-117", "PC-119")) {
            orderLines.addAll(standardOrder(order));
        }
        // duas notas com o mesmo número atendem este pedido
        orderLines.add(orderLine("PC-105", 1, "A-1", "20", "5,50"));
        orderLines.add(orderLine("PC-105", 2, "A-2", "4", "22,50"));
        // fornecedor de outra raiz, filial do mesmo fornecedor e pedido de outra empresa
        standardOrder("PC-201").forEach(line -> orderLines.add(line.replace(NfeXml.SUPPLIER, OTHER_SUPPLIER)));
        standardOrder("PC-202").forEach(line -> orderLines.add(line.replace(NfeXml.SUPPLIER, BRANCH)));
        standardOrder("PC-203").forEach(line -> orderLines.add(line.replace(CNPJ, SECOND_COMPANY)));
        // preço menor no pedido, quantidade menor, pedido sem o segundo item e unidade diferente
        orderLines.add(orderLine("PC-107", 1, "A-1", "10", "5,00"));
        orderLines.add(orderLine("PC-107", 2, "A-2", "2", "22,50"));
        orderLines.add(orderLine("PC-109", 1, "A-1", "8", "5,50"));
        orderLines.add(orderLine("PC-109", 2, "A-2", "2", "22,50"));
        orderLines.add(orderLine("PC-110", 1, "A-1", "10", "5,50"));
        orderLines.add(orderLine("PC-111", 1, "A-1", "10", "5,50"));
        orderLines.add(orderLine("PC-111", 2, "A-2", "2", "22,50").replace(";UN;", ";CX;"));
        // entrega prevista que já passou, que ainda não chegou e sem data
        standardOrder("PC-114").forEach(line -> orderLines.add(expected(line, today.minusDays(5))));
        standardOrder("PC-150").forEach(line -> orderLines.add(expected(line, today.plusDays(30))));
        orderLines.addAll(standardOrder("PC-151"));
        importOrders(orders(orderLines.toArray(String[]::new)));

        // corretas: paga em duas vezes, a vencer e com desconto que fecha com o preço do pedido
        NfeXml paid = invoice(101, "PC-101").installments(
                NfeXml.installment("001", "2026-10-10", "60.00"), NfeXml.installment("002", "2026-11-10", "40.00"));
        NfeXml due = invoice(102, "PC-102")
                .installments(NfeXml.installment("001", today.plusDays(30).toString(), "100.00"));
        NfeXml discounted = invoice(103, "PC-103").items("105.00",
                item(1, "10.0000", "6.0000000000", "60.00", "PC-103")
                        .replace("<indTot>", "<vDesc>5.00</vDesc><indTot>"),
                item(2, "2.0000", "22.5000000000", "45.00", "PC-103"));
        NfeXml resent = invoice(104, "PC-104");
        NfeXml reusedFirst = invoice(105, "PC-105");
        NfeXml reusedAgain = invoice(105, "PC-105").issuedAt("2026-10-12T10:00:00-03:00");
        NfeXml paidTwice = invoice(106, "PC-106");
        NfeXml priced = invoice(107, "PC-107");
        NfeXml quantity = invoice(109, "PC-109");
        NfeXml extraItem = invoice(110, "PC-110");
        NfeXml unit = invoice(111, "PC-111");
        NfeXml unknownOrder = invoice(112, "PC-999");
        String noOrder = invoice(113, "PC-113").xml()
                .replaceAll("<compra>.*</compra>", "")
                .replaceAll("<xPed>PC-113</xPed><nItemPed>\\d</nItemPed>", "");
        NfeXml unpaid = invoice(115, "PC-115")
                .installments(NfeXml.installment("001", "2026-10-10", "100.00"));
        NfeXml overpaid = invoice(116, "PC-116");
        NfeXml underpaid = invoice(117, "PC-117").installments(
                NfeXml.installment("001", "2026-10-10", "60.00"), NfeXml.installment("002", "2026-11-10", "40.00"));
        NfeXml cancelled = invoice(119, "PC-119");
        NfeXml otherSupplier = invoice(201, "PC-201");
        NfeXml branch = invoice(202, "PC-202");
        NfeXml otherCompany = invoice(203, "PC-203");
        for (NfeXml nfe : List.of(paid, due, discounted, resent, reusedFirst, reusedAgain, paidTwice, priced,
                quantity, extraItem, unit, unknownOrder, unpaid, overpaid, underpaid, cancelled, otherSupplier,
                branch, otherCompany)) {
            uploadAndProcess(owner, nfe.bytes());
        }
        uploadAndProcess(owner, noOrder.getBytes(StandardCharsets.UTF_8));
        // a mesma chave outra vez: um arquivo igual em conteúdo e um com outro valor
        uploadAndProcess(owner, resent.comment("de novo").bytes());
        uploadAndProcess(owner, resent.comment("outro valor").total("99.00").bytes());

        importPayments(payments(
                paymentLine("PAG-101A", "60,00", paid.key(), null),
                paymentLine("PAG-101B", "40,00", paid.key(), null),
                paymentLine("PAG-106A", "50,00", paidTwice.key(), null),
                paymentLine("PAG-106B", "50,00", paidTwice.key(), null),
                paymentLine("PAG-116", "120,00", overpaid.key(), null),
                paymentLine("PAG-117", "70,00", underpaid.key(), null),
                paymentLine("PAG-118", "33,00", null, 999_999),
                paymentLine("PAG-119", "100,00", cancelled.key(), null)));
        uploadAndProcess(owner, NfeXml.cancellation(cancelled.key()).getBytes(StandardCharsets.UTF_8));

        // o pedido da outra empresa só se liga à mão
        mvc.perform(as(owner, json(post("/api/v1/links/invoice-orders"),
                        "{\"invoiceId\": \"%s\", \"purchaseOrderId\": \"%s\"}".formatted(invoiceId(203),
                                orderId("PC-203")))))
                .andExpect(status().isOk());
        // sem GTIN nem código em comum, os itens de um pedido de outra empresa também se ligam à mão
        for (int i = 0; i < 2; i++) {
            String invoiceItem = read("/api/v1/invoices/" + invoiceId(203), "$.items[" + i + "].id");
            String orderItem = read("/api/v1/purchase-orders/" + orderId("PC-203"), "$.items[" + i + "].id");
            mvc.perform(as(owner, json(post("/api/v1/links/invoice-items"),
                            "{\"invoiceItemId\": \"%s\", \"purchaseOrderItemId\": \"%s\"}"
                                    .formatted(invoiceItem, orderItem))))
                    .andExpect(status().isOk());
        }
        confer(owner);

        assertThat(openFindings()).containsExactlyInAnyOrder(
                "SUPPLIER_TAX_ID_MISMATCH CRITICAL NF201 PC-201",
                "SUPPLIER_TAX_ID_MISMATCH LOW NF202 PC-202",
                "COMPANY_MISMATCH HIGH NF203 PC-203",
                "INVOICE_DUPLICATE_SUBMISSION LOW NF104",
                "INVOICE_DUPLICATE_SUBMISSION CRITICAL NF104",
                "INVOICE_NUMBER_REUSED HIGH NF105",
                "PAYMENT_DUPLICATE CRITICAL NF106 PAG-106A",
                "UNIT_PRICE_MISMATCH HIGH NF107 PC-107",
                "ORDER_TOTAL_EXCEEDED HIGH PC-107",
                "QUANTITY_EXCEEDED HIGH PC-109",
                "ORDER_TOTAL_EXCEEDED HIGH PC-109",
                "ITEM_NOT_IN_ORDER MEDIUM NF110",
                "ORDER_TOTAL_EXCEEDED HIGH PC-110",
                "UNIT_MISMATCH MEDIUM NF111 PC-111",
                "ORDER_REFERENCE_NOT_FOUND HIGH NF112",
                "INVOICE_WITHOUT_ORDER MEDIUM NF113",
                "ORDER_NOT_INVOICED LOW PC-114",
                "INSTALLMENT_UNPAID MEDIUM NF115",
                "PAYMENT_AMOUNT_MISMATCH CRITICAL NF116",
                "PAYMENT_AMOUNT_MISMATCH MEDIUM NF117",
                "PAYMENT_WITHOUT_INVOICE HIGH PAG-118",
                "CANCELLED_INVOICE_PAID CRITICAL NF119");

        // conferir de novo não repete nem reabre nada
        requestRun();
        confer(owner);
        mvc.perform(as(owner, get("/api/v1/reconciliation-runs?size=1")))
                .andExpect(jsonPath("$.content[0].trigger").value("ON_DEMAND"))
                .andExpect(jsonPath("$.content[0].status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.content[0].openedCount").value(0))
                .andExpect(jsonPath("$.content[0].reopenedCount").value(0))
                .andExpect(jsonPath("$.content[0].resolvedCount").value(0));
    }

    /** Descartar e reconhecer valem enquanto os valores forem os mesmos; corrigido, encerra sozinha. */
    @Test
    void aDecisionLastsWhileTheValuesAreTheSame() throws Exception {
        importOrder("5,00");
        uploadAndProcess(owner, invoice(107, "PC-107").bytes());
        assertThat(openFindings()).containsExactlyInAnyOrder("UNIT_PRICE_MISMATCH HIGH NF107 PC-107",
                "ORDER_TOTAL_EXCEEDED HIGH PC-107");
        Map<String, Object> price = finding("UNIT_PRICE_MISMATCH");
        Map<String, Object> total = finding("ORDER_TOTAL_EXCEEDED");
        assertThat(price).containsEntry("expectedValue", "5.00").containsEntry("actualValue", "5.50");

        decide(price, "dismiss", null).andExpect(status().isBadRequest());
        decide(price, "dismiss", "   ").andExpect(status().isBadRequest());
        decide(price, "dismiss", "Preço renegociado por telefone").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISMISSED"));
        // quem leu antes da decisão não passa por cima dela
        decide(price, "acknowledge", null).andExpect(status().isConflict());
        decide(total, "acknowledge", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACKNOWLEDGED"));
        decide(finding("ORDER_TOTAL_EXCEEDED"), "acknowledge", null).andExpect(status().isConflict());

        requestRun();
        confer(owner);
        assertThat(statusOf("UNIT_PRICE_MISMATCH")).isEqualTo("DISMISSED");
        assertThat(statusOf("ORDER_TOTAL_EXCEEDED")).isEqualTo("ACKNOWLEDGED");

        // o pedido muda e a diferença passa a ser outra: as duas voltam a pedir atenção
        importOrder("5,20");
        assertThat(statusOf("UNIT_PRICE_MISMATCH")).isEqualTo("OPEN");
        assertThat(statusOf("ORDER_TOTAL_EXCEEDED")).isEqualTo("OPEN");
        assertThat(history(price)).containsExactly("OPENED", "DISMISSED", "REOPENED");

        importOrder("5,50");
        assertThat(openFindings()).isEmpty();
        assertThat(finding("UNIT_PRICE_MISMATCH")).containsEntry("status", "RESOLVED")
                .extractingByKey("resolvedAt").isNotNull();
        decide(finding("UNIT_PRICE_MISMATCH"), "dismiss", "tarde demais").andExpect(status().isConflict());

        // o problema que volta, com os mesmos valores, reabre a mesma divergência; o BOM faz outro arquivo
        importOrders(("\uFEFF" + new String(orderAt("5,20"), StandardCharsets.UTF_8))
                .getBytes(StandardCharsets.UTF_8));
        assertThat(finding("UNIT_PRICE_MISMATCH")).containsEntry("status", "OPEN")
                .containsEntry("id", price.get("id"));
        assertThat(history(price)).containsExactly("OPENED", "DISMISSED", "REOPENED", "RESOLVED", "REOPENED");
        mvc.perform(as(owner, get("/api/v1/findings?ruleCode=UNIT_PRICE_MISMATCH&status=OPEN")))
                .andExpect(jsonPath("$.content", hasSize(1)));
        mvc.perform(as(owner, get("/api/v1/findings?severity=CRITICAL")))
                .andExpect(jsonPath("$.totalElements").value(0));
        assertThat(jdbc.sql("SELECT action FROM audit_log WHERE organization_id = :org AND entity_type = 'finding'")
                .param("org", UUID.fromString(owner.organizationId())).query(String.class).list())
                .containsExactlyInAnyOrder("FINDING_DISMISSED", "FINDING_ACKNOWLEDGED");
    }

    @Test
    void deadlinesAreNoticedByTheDailyConference() throws Exception {
        LocalDate soon = today().plusDays(10);
        List<String> lines = new ArrayList<>(standardOrder("PC-114"));
        lines.replaceAll(line -> expected(line, soon));
        lines.addAll(standardOrder("PC-115"));
        importOrders(orders(lines.toArray(String[]::new)));
        uploadAndProcess(owner, invoice(115, "PC-115")
                .installments(NfeXml.installment("001", soon.toString(), "100.00")).bytes());
        assertThat(openFindings()).isEmpty();

        clock.advance(Duration.ofDays(11));
        dailyConference.run();
        confer(owner);

        assertThat(openFindings()).containsExactlyInAnyOrder("ORDER_NOT_INVOICED LOW PC-114",
                "INSTALLMENT_UNPAID MEDIUM NF115");
    }

    @Test
    void theOrganizationAdjustsItsRules() throws Exception {
        importOrder("5,00");
        uploadAndProcess(owner, invoice(107, "PC-107").bytes());
        mvc.perform(as(owner, get("/api/v1/rules")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(17)))
                .andExpect(jsonPath("$[?(@.code == 'UNIT_PRICE_MISMATCH')].parameters.percent").value(0));

        saveRule("UNIT_PRICE_MISMATCH", "{\"enabled\": true, \"parameters\": {\"percent\": 15}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.parameters.percent").value(15))
                .andExpect(jsonPath("$.severity").value("HIGH"));
        saveRule("ORDER_TOTAL_EXCEEDED", "{\"enabled\": true, \"severity\": \"LOW\"}").andExpect(status().isOk());
        requestRun();
        confer(owner);
        assertThat(openFindings()).containsExactly("ORDER_TOTAL_EXCEEDED LOW PC-107");
        assertThat(statusOf("UNIT_PRICE_MISMATCH")).isEqualTo("RESOLVED");

        saveRule("ORDER_TOTAL_EXCEEDED", "{\"enabled\": false}").andExpect(status().isOk());
        requestRun();
        confer(owner);
        assertThat(openFindings()).isEmpty();

        saveRule("UNIT_PRICE_MISMATCH", "{\"enabled\": true, \"parameters\": {\"graceDays\": 1}}")
                .andExpect(status().isBadRequest());
        saveRule("UNIT_PRICE_MISMATCH", "{\"enabled\": true, \"parameters\": {\"percent\": 101}}")
                .andExpect(status().isBadRequest());
        saveRule("UNIT_PRICE_MISMATCH", "{\"enabled\": true, \"parameters\": {\"amount\": -1}}")
                .andExpect(status().isBadRequest());
        saveRule("UNIT_PRICE_MISMATCH", "{}").andExpect(status().isBadRequest());
        saveRule("NO_SUCH_RULE", "{\"enabled\": true}").andExpect(status().isBadRequest());
        // o que não é informado volta ao padrão
        saveRule("UNIT_PRICE_MISMATCH", "{\"enabled\": true}").andExpect(status().isOk())
                .andExpect(jsonPath("$.parameters.percent").value(0));
    }

    /** O limite do valor é conferido ao vincular à mão; um CSV que reduz o pagamento vem depois. */
    @Test
    void aPaymentReducedAfterBeingAllocatedIsNoticed() throws Exception {
        NfeXml nfe = invoice(101, "PC-101");
        importOrders(orders(standardOrder("PC-101").toArray(String[]::new)));
        uploadAndProcess(owner, nfe.bytes());
        importPayments(payments(paymentLine("PAG-1", "100,00", nfe.key(), null)));
        mvc.perform(as(owner, json(post("/api/v1/links/payments"),
                        "{\"paymentId\": \"%s\", \"invoiceId\": \"%s\", \"allocatedAmount\": 100}"
                                .formatted(firstIdIn(owner, "/api/v1/payments"), invoiceId(101)))))
                .andExpect(status().isOk());
        confer(owner);
        assertThat(openFindings()).isEmpty();

        importPayments(payments(paymentLine("PAG-1", "80,00", nfe.key(), null)));

        assertThat(openFindings()).containsExactlyInAnyOrder("PAYMENT_AMOUNT_MISMATCH CRITICAL PAG-1",
                "PAYMENT_AMOUNT_MISMATCH MEDIUM NF101");
    }

    /** Pedidos ao mesmo tempo se juntam numa conferência, e importações ao mesmo tempo não se atrapalham. */
    @Test
    void simultaneousRequestsAndImportsDoNotDuplicateAnything() throws Exception {
        try (var pool = Executors.newFixedThreadPool(6)) {
            List<Callable<String>> requests = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                requests.add(this::requestRun);
            }
            List<String> runs = new ArrayList<>();
            for (Future<String> run : pool.invokeAll(requests)) {
                runs.add(run.get());
            }
            assertThat(runs).containsOnly(runs.getFirst());
            confer(owner);

            List<String> documents = new ArrayList<>();
            for (int number = 1; number <= 6; number++) {
                documents.add(uploadOk(owner, invoice(number, "PC-999").bytes()));
            }
            List<Callable<Void>> imports = documents.stream().<Callable<Void>>map(id -> () -> {
                process(id);
                return null;
            }).toList();
            for (Future<Void> done : pool.invokeAll(imports)) {
                done.get();
            }
        }
        confer(owner);

        assertThat(openFindings()).containsExactlyInAnyOrder("ORDER_REFERENCE_NOT_FOUND HIGH NF1",
                "ORDER_REFERENCE_NOT_FOUND HIGH NF2", "ORDER_REFERENCE_NOT_FOUND HIGH NF3",
                "ORDER_REFERENCE_NOT_FOUND HIGH NF4", "ORDER_REFERENCE_NOT_FOUND HIGH NF5",
                "ORDER_REFERENCE_NOT_FOUND HIGH NF6");
    }

    /** Sem isto, os pedidos seguintes se juntariam para sempre a uma conferência que não vai acontecer. */
    @Test
    void aConferenceWhoseJobGivesUpDoesNotBlockTheNextOnes() throws Exception {
        String stuck = requestRun();
        // o worker sumiu na última tentativa
        jdbc.sql("UPDATE processing_job SET status = 'RUNNING', attempts = max_attempts,"
                        + " locked_at = now() - interval '1 hour' WHERE organization_id = :org AND status = 'PENDING'")
                .param("org", UUID.fromString(owner.organizationId()))
                .update();

        worker.recoverStuck();

        mvc.perform(as(owner, get("/api/v1/reconciliation-runs")))
                .andExpect(jsonPath("$.content[0].id").value(stuck))
                .andExpect(jsonPath("$.content[0].status").value("FAILED"));
        assertThat(requestRun()).isNotEqualTo(stuck);
    }

    /** Entre importar e vincular, a nota existe sem os vínculos dela: conferir aí inventaria divergências. */
    @Test
    void theConferenceWaitsForWhatIsStillBeingLinked() throws Exception {
        // o que outra organização ainda está vinculando não segura esta
        Session other = register("Outra Conferência");
        ingest(uploadOk(other, invoice(900, "PC-900").bytes()));
        importOrders(orders(standardOrder("PC-102").toArray(String[]::new)));
        String first = uploadOk(owner, invoice(101, "PC-999").bytes());
        String second = uploadOk(owner, invoice(102, "PC-102").bytes());
        ingest(first);
        ingest(second);

        relink(first);
        assertThat(findings()).isEmpty();

        relink(second);
        assertThat(findings()).extracting(f -> f.get("ruleCode")).containsExactly("ORDER_REFERENCE_NOT_FOUND");
    }

    /** Uma vinculação esperando nova tentativa pode demorar uma hora: a conferência não fica parada. */
    @Test
    void aLinkingWaitingForARetryDoesNotHoldTheConference() throws Exception {
        String first = uploadOk(owner, invoice(101, "PC-999").bytes());
        String second = uploadOk(owner, invoice(102, "PC-998").bytes());
        ingest(first);
        ingest(second);
        relink(first);

        // o worker sumiu na primeira tentativa de vincular a segunda nota
        jdbc.sql("UPDATE processing_job SET status = 'RUNNING', attempts = 1,"
                        + " locked_at = now() - interval '1 hour' WHERE document_id = :id AND status = 'PENDING'")
                .param("id", UUID.fromString(second))
                .update();
        worker.recoverStuck();
        confer(owner);

        assertThat(findings()).isNotEmpty();
    }

    @Test
    void theSameRuleSavedAtTheSameTimeIsNotAnError() throws Exception {
        try (var pool = Executors.newFixedThreadPool(6)) {
            List<Callable<Integer>> saves = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                saves.add(() -> saveRule("PAYMENT_DUPLICATE", "{\"enabled\": true}")
                        .andReturn().getResponse().getStatus());
            }
            for (Future<Integer> saved : pool.invokeAll(saves)) {
                assertThat(saved.get()).isEqualTo(200);
            }
        }
    }

    /** Cada pedido tem o seu job: se um desiste e outro ainda espera, a conferência vai acontecer. */
    @Test
    void aJobThatGivesUpLeavesTheConferenceToTheOthers() throws Exception {
        String run = requestRun();
        assertThat(requestRun()).isEqualTo(run);
        jdbc.sql("UPDATE processing_job SET status = 'RUNNING', attempts = max_attempts,"
                        + " locked_at = now() - interval '1 hour' WHERE id = (SELECT id FROM processing_job"
                        + " WHERE organization_id = :org AND status = 'PENDING' ORDER BY created_at LIMIT 1)")
                .param("org", UUID.fromString(owner.organizationId()))
                .update();

        worker.recoverStuck();
        confer(owner);

        mvc.perform(as(owner, get("/api/v1/reconciliation-runs")))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].status").value("SUCCEEDED"));
    }

    private static LocalDate today() {
        return LocalDate.now(ZoneId.of("America/Sao_Paulo"));
    }

    /** Os dois itens da nota de teste, no pedido: 10 a 5,50 e 2 a 22,50. */
    private static List<String> standardOrder(String orderNumber) {
        return List.of(orderLine(orderNumber, 1, "A-1", "10", "5,50"), orderLine(orderNumber, 2, "A-2", "2", "22,50"));
    }

    private static String expected(String orderLine, LocalDate delivery) {
        return orderLine.replace(";01/09/2026;;", ";01/09/2026;%02d/%02d/%d;".formatted(delivery.getDayOfMonth(),
                delivery.getMonthValue(), delivery.getYear()));
    }

    private static String item(int number, String quantity, String unitPrice, String total, String order) {
        return NfeXml.item(number, quantity, unitPrice, total).replace("PC-1001", order);
    }

    /** Uma nota de 100,00 que cita o pedido, sem duplicatas. */
    private static NfeXml invoice(int number, String order) {
        return new NfeXml().number(number).order(order).installments().items("100.00",
                item(1, "10.0000", "5.5000000000", "55.00", order),
                item(2, "2.0000", "22.5000000000", "45.00", order));
    }

    private void importOrder(String price) throws Exception {
        importOrders(orderAt(price));
    }

    /** O pedido PC-107 com o primeiro item a este preço. */
    private static byte[] orderAt(String price) {
        return orders(orderLine("PC-107", 1, "A-1", "10", price), orderLine("PC-107", 2, "A-2", "2", "22,50"));
    }

    private void importOrders(byte[] file) throws Exception {
        importCsv(file, "PURCHASE_ORDER_CSV");
    }

    private void importPayments(byte[] file) throws Exception {
        importCsv(file, "PAYMENT_CSV");
    }

    private void importCsv(byte[] file, String type) throws Exception {
        String body = upload(owner, "dados.csv", file, type).andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        process(JsonPath.read(body, "$.id"));
    }

    private String requestRun() throws Exception {
        String body = mvc.perform(as(owner, post("/api/v1/reconciliation-runs")))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    private ResultActions saveRule(String code, String body) throws Exception {
        return mvc.perform(as(owner, json(put("/api/v1/rules/" + code), body)));
    }

    private ResultActions decide(Map<String, Object> finding, String action, String comment) throws Exception {
        String body = "{\"version\": %s, \"comment\": %s}".formatted(finding.get("version"),
                comment == null ? "null" : "\"" + comment + "\"");
        return mvc.perform(as(owner, json(post("/api/v1/findings/" + finding.get("id") + "/" + action), body)));
    }

    private <T> T read(String url, String path) throws Exception {
        return JsonPath.read(mvc.perform(as(owner, get(url))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), path);
    }

    private List<Map<String, Object>> findings() throws Exception {
        return read("/api/v1/findings?size=100", "$.content");
    }

    private Map<String, Object> finding(String rule) throws Exception {
        List<Map<String, Object>> found = findings().stream()
                .filter(f -> rule.equals(f.get("ruleCode"))).toList();
        assertThat(found).hasSize(1);
        return found.getFirst();
    }

    private String statusOf(String rule) throws Exception {
        return (String) finding(rule).get("status");
    }

    private List<String> history(Map<String, Object> finding) throws Exception {
        return read("/api/v1/findings/" + finding.get("id"), "$.events[*].action");
    }

    /** As divergências não encerradas, como "REGRA GRAVIDADE nota pedido pagamento". */
    private List<String> openFindings() throws Exception {
        Map<String, String> names = names("/api/v1/invoices", "number", "NF");
        names.putAll(names("/api/v1/purchase-orders", "orderNumber", ""));
        names.putAll(names("/api/v1/payments", "externalReference", ""));
        return findings().stream()
                .filter(f -> !"RESOLVED".equals(f.get("status")))
                .map(f -> f.get("ruleCode") + " " + f.get("severity")
                        + Stream.of("invoiceId", "purchaseOrderId", "paymentId")
                                .filter(key -> f.get(key) != null)
                                .map(key -> " " + names.get((String) f.get(key)))
                                .collect(Collectors.joining()))
                .toList();
    }

    private Map<String, String> names(String url, String field, String prefix) throws Exception {
        List<Map<String, Object>> all = read(url + "?size=100", "$.content");
        return all.stream().collect(Collectors.toMap(r -> (String) r.get("id"), r -> prefix + r.get(field)));
    }

    private String invoiceId(int number) throws Exception {
        return names("/api/v1/invoices", "number", "").entrySet().stream()
                .filter(e -> e.getValue().equals(Integer.toString(number)))
                .map(Map.Entry::getKey).findFirst().orElseThrow();
    }

    private String orderId(String orderNumber) throws Exception {
        return firstIdIn(owner, "/api/v1/purchase-orders?orderNumber=" + orderNumber);
    }
}
