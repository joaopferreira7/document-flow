package com.documentflow.iam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.documentflow.registry.domain.Company;
import com.documentflow.registry.persistence.CompanyRepository;
import com.documentflow.shared.taxid.Cnpj;
import com.documentflow.shared.tenant.TenantContext;
import com.documentflow.support.ApiIntegrationTest;
import com.documentflow.support.CsvFiles;
import com.documentflow.support.NfeXml;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Duas organizações, cada uma com seus dados. Nenhuma chamada da A enxerga ou altera algo da B:
 * recurso alheio responde 404, como se não existisse.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TenantIsolationIT extends ApiIntegrationTest {

    @Autowired
    CompanyRepository companies;
    @Autowired
    TransactionTemplate tx;

    private Session a;
    private Session b;
    private String companyOfB;
    private String memberOfB;

    @BeforeAll
    void twoOrganizations() throws Exception {
        a = register("Organização A");
        b = register("Organização B");
        addMember(b, "ANALYST");
        companyOfB = companyIdOf(b);
        memberOfB = membershipIdOf(b, b.email());
    }

    @Test
    void listsShowOnlyTheCallersOrganization() throws Exception {
        mvc.perform(as(a, get("/api/v1/members")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].email").value(a.email()));
        mvc.perform(as(a, get("/api/v1/companies")))
                .andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(as(a, get("/api/v1/invitations")))
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void readingAnotherOrganizationsCompanyByIdIsNotFound() throws Exception {
        mvc.perform(as(a, get("/api/v1/companies/" + companyOfB))).andExpect(status().isNotFound());
    }

    @Test
    void changingAnotherOrganizationsDataByIdIsNotFound() throws Exception {
        mvc.perform(as(a, patchJson("/api/v1/companies/" + companyOfB, "{\"legalName\": \"Invadida\"}")))
                .andExpect(status().isNotFound());
        mvc.perform(as(a, patchJson("/api/v1/members/" + memberOfB, "{\"status\": \"DISABLED\"}")))
                .andExpect(status().isNotFound());

        mvc.perform(as(b, get("/api/v1/companies/" + companyOfB)))
                .andExpect(jsonPath("$.legalName").value("Organização B Ltda"));
    }

    @Test
    void switchingToAnOrganizationYouDoNotBelongToIsNotFound() throws Exception {
        mvc.perform(json(as(a, post("/api/v1/auth/switch-organization")),
                        "{\"organizationId\": \"%s\"}".formatted(b.organizationId())))
                .andExpect(status().isNotFound());
    }

    @Test
    void sameCnpjMayExistInDifferentOrganizations() throws Exception {
        mvc.perform(as(a, get("/api/v1/companies")))
                .andExpect(jsonPath("$.content[0].taxId").value(CNPJ));
        mvc.perform(as(b, get("/api/v1/companies")))
                .andExpect(jsonPath("$.content[0].taxId").value(CNPJ));
        mvc.perform(json(as(a, post("/api/v1/companies")),
                        "{\"taxId\": \"%s\", \"legalName\": \"Repetida\"}".formatted(CNPJ)))
                .andExpect(status().isConflict());
    }

    @Test
    void anotherOrganizationsDocumentIsNotFoundEverywhere() throws Exception {
        String documentOfB = uploadOk(b, nfeXml());

        for (String path : new String[] {"", "/history", "/content", "/issues"}) {
            mvc.perform(as(a, get("/api/v1/documents/" + documentOfB + path))).andExpect(status().isNotFound());
        }
        mvc.perform(as(a, post("/api/v1/documents/" + documentOfB + "/reprocess"))).andExpect(status().isNotFound());
        mvc.perform(as(a, get("/api/v1/documents"))).andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void anotherOrganizationsInvoicesAndSuppliersAreNotFoundEverywhere() throws Exception {
        uploadAndProcess(b, nfeXml());
        String invoiceOfB = firstIdIn(b, "/api/v1/invoices");
        String supplierOfB = firstIdIn(b, "/api/v1/suppliers");

        for (String path : new String[] {"/invoices/" + invoiceOfB, "/invoices/" + invoiceOfB + "/sources",
                "/suppliers/" + supplierOfB}) {
            mvc.perform(as(a, get("/api/v1" + path))).andExpect(status().isNotFound());
            mvc.perform(as(b, get("/api/v1" + path))).andExpect(status().isOk());
        }
        mvc.perform(as(a, get("/api/v1/invoices"))).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(as(a, get("/api/v1/invoices?supplierId=" + supplierOfB)))
                .andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(as(a, get("/api/v1/suppliers"))).andExpect(jsonPath("$.totalElements").value(0));
    }

    /** O fornecedor é gravado por SQL nativo, que o filtro do Hibernate não alcança. */
    @Test
    void theSameInvoiceAndSupplierBelongToEachOrganizationSeparately() throws Exception {
        Session first = register("Nota Igual A");
        Session second = register("Nota Igual B");
        NfeXml nfe = new NfeXml().issuedAt("2026-01-10T10:00:00-03:00");
        uploadAndProcess(first, nfe.bytes());

        uploadAndProcess(second, nfe.issuer(NfeXml.SUPPLIER, "Outro Nome").bytes());
        uploadAndProcess(second, NfeXml.cancellation(nfe.key()).getBytes(StandardCharsets.UTF_8));

        mvc.perform(as(first, get("/api/v1/invoices"))).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$.content[0].supplier.legalName").value(NfeXml.SUPPLIER_NAME));
        mvc.perform(as(second, get("/api/v1/invoices"))).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].status").value("CANCELLED"))
                .andExpect(jsonPath("$.content[0].supplier.legalName").value("Outro Nome"));
    }

    @Test
    void anotherOrganizationsOrdersPaymentsMappingsAndLinksAreNotFoundEverywhere() throws Exception {
        Session owner = register("Vínculos A");
        Session other = register("Vínculos B");
        NfeXml nfe = new NfeXml();
        process(csv(other, CsvFiles.orders(CsvFiles.orderLine("PC-1001", 1, "A-1", "10", "5,50")),
                "PURCHASE_ORDER_CSV"));
        process(csv(other, CsvFiles.payments(CsvFiles.paymentLine("PAG-1", "100,00", nfe.key(), null)),
                "PAYMENT_CSV"));
        uploadAndProcess(other, nfe.bytes());
        String invoice = firstIdIn(other, "/api/v1/invoices");
        String invoiceItem = read(other, "/api/v1/invoices/" + invoice, "$.items[0].id");
        String order = firstIdIn(other, "/api/v1/purchase-orders");
        String orderItem = read(other, "/api/v1/purchase-orders/" + order, "$.items[0].id");
        String payment = firstIdIn(other, "/api/v1/payments");
        String supplier = firstIdIn(other, "/api/v1/suppliers");
        String mapping = JsonPath.read(mvc.perform(as(other, json(put("/api/v1/suppliers/" + supplier + "/item-codes"),
                        "{\"supplierCode\": \"P-9\", \"internalCode\": \"A-9\"}")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.id");

        for (String path : new String[] {"/purchase-orders/" + order, "/payments/" + payment,
                "/suppliers/" + supplier + "/item-codes"}) {
            mvc.perform(as(owner, get("/api/v1" + path))).andExpect(status().isNotFound());
            mvc.perform(as(other, get("/api/v1" + path))).andExpect(status().isOk());
        }
        for (String path : new String[] {"/purchase-orders", "/payments", "/links/invoice-orders",
                "/links/invoice-items?invoiceId=" + invoice, "/links/payments?paymentId=" + payment}) {
            mvc.perform(as(owner, get("/api/v1" + path))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(0));
        }

        mvc.perform(as(owner, json(put("/api/v1/suppliers/" + supplier + "/item-codes"),
                        "{\"supplierCode\": \"P-9\", \"internalCode\": \"X\"}")))
                .andExpect(status().isNotFound());
        mvc.perform(as(owner, delete("/api/v1/suppliers/" + supplier + "/item-codes/" + mapping)))
                .andExpect(status().isNotFound());
        mvc.perform(as(owner, json(post("/api/v1/links/invoice-orders"),
                        "{\"invoiceId\": \"%s\", \"purchaseOrderId\": \"%s\"}".formatted(invoice, order))))
                .andExpect(status().isNotFound());
        mvc.perform(as(owner, json(post("/api/v1/links/invoice-items"),
                        "{\"invoiceItemId\": \"%s\", \"purchaseOrderItemId\": \"%s\"}"
                                .formatted(invoiceItem, orderItem))))
                .andExpect(status().isNotFound());
        mvc.perform(as(owner, json(post("/api/v1/links/payments"),
                        "{\"paymentId\": \"%s\", \"invoiceId\": \"%s\"}".formatted(payment, invoice))))
                .andExpect(status().isNotFound());
        for (String kind : new String[] {"invoice-orders", "invoice-items", "payments"}) {
            String link = firstIdIn(other, "/api/v1/links/" + kind);
            mvc.perform(as(owner, delete("/api/v1/links/" + kind + "/" + link))).andExpect(status().isNotFound());
            mvc.perform(as(other, get("/api/v1/links/" + kind))).andExpect(jsonPath("$.totalElements").value(1));
        }

        // um registro próprio não se liga a um alheio
        uploadAndProcess(owner, nfe.bytes());
        String ownInvoice = firstIdIn(owner, "/api/v1/invoices");
        mvc.perform(as(owner, json(post("/api/v1/links/invoice-orders"),
                        "{\"invoiceId\": \"%s\", \"purchaseOrderId\": \"%s\"}".formatted(ownInvoice, order))))
                .andExpect(status().isNotFound());
        mvc.perform(as(owner, get("/api/v1/links/invoice-orders")))
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void anotherOrganizationsFindingsRulesAndRunsAreInvisible() throws Exception {
        Session owner = register("Conferência A");
        Session other = register("Conferência B");
        // a nota cita um pedido que a organização não tem
        uploadAndProcess(other, nfeXml());
        String finding = firstIdIn(other, "/api/v1/findings");

        mvc.perform(as(owner, get("/api/v1/findings/" + finding))).andExpect(status().isNotFound());
        for (String action : new String[] {"acknowledge", "dismiss"}) {
            mvc.perform(as(owner, json(post("/api/v1/findings/" + finding + "/" + action),
                            "{\"version\": 0, \"comment\": \"não é meu\"}")))
                    .andExpect(status().isNotFound());
        }
        for (String url : new String[] {"/api/v1/findings", "/api/v1/reconciliation-runs"}) {
            mvc.perform(as(owner, get(url))).andExpect(jsonPath("$.totalElements").value(0));
        }
        mvc.perform(as(other, get("/api/v1/findings/" + finding)))
                .andExpect(jsonPath("$.finding.status").value("OPEN"));

        mvc.perform(as(other, json(put("/api/v1/rules/ORDER_REFERENCE_NOT_FOUND"), "{\"enabled\": false}")))
                .andExpect(status().isOk());
        mvc.perform(as(owner, get("/api/v1/rules")))
                .andExpect(jsonPath("$[?(@.code == 'ORDER_REFERENCE_NOT_FOUND')].enabled").value(true));
    }

    private String csv(Session session, byte[] file, String type) throws Exception {
        return JsonPath.read(upload(session, "dados.csv", file, type).andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString(), "$.id");
    }

    private String read(Session session, String url, String path) throws Exception {
        return JsonPath.read(mvc.perform(as(session, get(url))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), path);
    }

    /** O mesmo arquivo em outra organização não é duplicado: responder 409 vazaria o id alheio. */
    @Test
    void theSameFileMayBeUploadedByTwoOrganizations() throws Exception {
        Session first = register("Arquivo Igual A");
        Session second = register("Arquivo Igual B");
        byte[] content = nfeXml("mesmo-conteudo-nas-duas");

        assertThat(uploadOk(first, content)).isNotEqualTo(uploadOk(second, content));
    }

    /** ARCHITECTURE 9.3: sem organização no contexto, nada é lido e nada é gravado. */
    @Test
    void withoutAnOrganizationInContextNothingIsReadOrWritten() {
        UUID orgB = UUID.fromString(b.organizationId());

        Long visible = tx.execute(s -> companies.count());
        assertThat(visible).isZero();
        Optional<Company> byId = tx.execute(s -> companies.findById(UUID.fromString(companyOfB)));
        assertThat(byId).isEmpty();

        assertThatThrownBy(() -> tx.execute(s ->
                companies.saveAndFlush(new Company(orgB, Cnpj.parse(CNPJ_ALPHANUMERIC), "Sem contexto", null))))
                .hasMessageContaining("tenant");

        // com a organização explícita (como faz um worker), a mesma leitura funciona
        Long inB = TenantContext.callAs(orgB, () -> tx.execute(s -> companies.count()));
        assertThat(inB).isEqualTo(1);
    }
}
