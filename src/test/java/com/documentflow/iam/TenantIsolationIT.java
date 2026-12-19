package com.documentflow.iam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.documentflow.registry.domain.Company;
import com.documentflow.registry.persistence.CompanyRepository;
import com.documentflow.shared.taxid.Cnpj;
import com.documentflow.shared.tenant.TenantContext;
import com.documentflow.support.ApiIntegrationTest;
import com.documentflow.support.NfeXml;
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
