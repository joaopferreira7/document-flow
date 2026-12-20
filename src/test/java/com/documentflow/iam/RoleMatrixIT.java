package com.documentflow.iam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.documentflow.support.ApiIntegrationTest;
import com.documentflow.support.CsvFiles;
import com.jayway.jsonpath.JsonPath;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/** Matriz de perfis (REQUIREMENTS, seção 1.1) contra cada endpoint. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RoleMatrixIT extends ApiIntegrationTest {

    private static final Set<String> ALL = Set.of("OWNER", "ADMIN", "ANALYST", "VIEWER");
    private static final Set<String> MANAGERS = Set.of("OWNER", "ADMIN");
    private static final Set<String> OPERATORS = Set.of("OWNER", "ADMIN", "ANALYST");

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping handlerMapping;

    private Map<String, Session> sessions;
    private String companyId;
    private String viewerMembershipId;
    private String documentId;
    private String invoiceId;
    private String supplierId;
    private String invoiceItemId;
    private String orderId;
    private String orderItemId;
    private String paymentId;

    @BeforeAll
    void createOneMemberPerRole() throws Exception {
        Session owner = register("Matriz de Perfis");
        Session admin = addMember(owner, "ADMIN");
        Session analyst = addMember(owner, "ANALYST");
        Session viewer = addMember(owner, "VIEWER");
        sessions = Map.of("OWNER", owner, "ADMIN", admin, "ANALYST", analyst, "VIEWER", viewer);
        companyId = companyIdOf(owner);
        viewerMembershipId = membershipIdOf(owner, viewer.email());
        documentId = uploadAndProcess(owner, nfeXml());
        invoiceId = firstIdIn(owner, "/api/v1/invoices");
        supplierId = firstIdIn(owner, "/api/v1/suppliers");
        csv(owner, CsvFiles.orders(CsvFiles.orderLine("PC-1001", 1, "A-1", "10", "5,50")), "PURCHASE_ORDER_CSV");
        csv(owner, CsvFiles.payments(CsvFiles.paymentLine("PAG-1", "10,00", null, null)), "PAYMENT_CSV");
        orderId = firstIdIn(owner, "/api/v1/purchase-orders");
        paymentId = firstIdIn(owner, "/api/v1/payments");
        invoiceItemId = read("/api/v1/invoices/" + invoiceId, "$.items[0].id");
        orderItemId = read("/api/v1/purchase-orders/" + orderId, "$.items[0].id");
    }

    private void csv(Session session, byte[] file, String type) throws Exception {
        process(JsonPath.read(upload(session, "dados.csv", file, type).andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString(), "$.id"));
    }

    private String read(String url, String path) throws Exception {
        return JsonPath.read(mvc.perform(as(sessions.get("OWNER"), get(url))).andReturn().getResponse()
                .getContentAsString(), path);
    }

    private MockHttpServletRequestBuilder mapping() {
        return json(put("/api/v1/suppliers/" + supplierId + "/item-codes"),
                "{\"supplierCode\": \"P-9\", \"internalCode\": \"A-9\"}");
    }

    private MockHttpServletRequestBuilder link(String kind) {
        String body = switch (kind) {
            case "invoice-orders" -> "{\"invoiceId\": \"%s\", \"purchaseOrderId\": \"%s\"}"
                    .formatted(invoiceId, orderId);
            case "invoice-items" -> "{\"invoiceItemId\": \"%s\", \"purchaseOrderItemId\": \"%s\"}"
                    .formatted(invoiceItemId, orderItemId);
            default -> "{\"paymentId\": \"%s\", \"invoiceId\": \"%s\"}".formatted(paymentId, invoiceId);
        };
        return json(post("/api/v1/links/" + kind), body);
    }

    /** Cria o que o perfil em teste vai tentar apagar, e devolve o id. */
    private String idAsOwner(MockHttpServletRequestBuilder create) {
        try {
            return JsonPath.read(mvc.perform(as(sessions.get("OWNER"), create)).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString(), "$.id");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Uma divergência aberta: a de antes pode ter sido decidida pelo perfil anterior. */
    private Map<String, Object> openFinding() {
        jdbc.sql("UPDATE finding SET status = 'OPEN' WHERE organization_id = :org")
                .param("org", UUID.fromString(sessions.get("OWNER").organizationId()))
                .update();
        return jdbc.sql("SELECT id, version FROM finding WHERE organization_id = :org ORDER BY id LIMIT 1")
                .param("org", UUID.fromString(sessions.get("OWNER").organizationId()))
                .query().singleRow();
    }

    private MockHttpServletRequestBuilder decision(String action) {
        Map<String, Object> finding = openFinding();
        return json(post("/api/v1/findings/" + finding.get("id") + "/" + action),
                "{\"version\": %s, \"comment\": \"conferido\"}".formatted(finding.get("version")));
    }

    Stream<Arguments> matrix() {
        record Endpoint(String name, Set<String> allowed) {
        }
        List<Endpoint> endpoints = List.of(
                new Endpoint("GET /members", ALL),
                new Endpoint("PATCH /members/{id}", MANAGERS),
                new Endpoint("GET /invitations", MANAGERS),
                new Endpoint("POST /invitations", MANAGERS),
                new Endpoint("GET /companies", ALL),
                new Endpoint("GET /companies/{id}", ALL),
                new Endpoint("POST /companies", MANAGERS),
                new Endpoint("PATCH /companies/{id}", MANAGERS),
                new Endpoint("GET /suppliers", ALL),
                new Endpoint("GET /suppliers/{id}", ALL),
                new Endpoint("POST /documents", OPERATORS),
                new Endpoint("GET /documents", ALL),
                new Endpoint("GET /documents/{id}", ALL),
                new Endpoint("GET /documents/{id}/history", ALL),
                new Endpoint("GET /documents/{id}/issues", ALL),
                new Endpoint("GET /documents/{id}/content", ALL),
                new Endpoint("POST /documents/{id}/reprocess", OPERATORS),
                new Endpoint("GET /invoices", ALL),
                new Endpoint("GET /invoices/{id}", ALL),
                new Endpoint("GET /invoices/{id}/sources", ALL),
                new Endpoint("GET /purchase-orders", ALL),
                new Endpoint("GET /purchase-orders/{id}", ALL),
                new Endpoint("GET /payments", ALL),
                new Endpoint("GET /payments/{id}", ALL),
                new Endpoint("GET /csv-templates/{type}", ALL),
                new Endpoint("GET /suppliers/{id}/item-codes", ALL),
                new Endpoint("PUT /suppliers/{id}/item-codes", MANAGERS),
                new Endpoint("DELETE /suppliers/{id}/item-codes/{mappingId}", MANAGERS),
                new Endpoint("GET /links/invoice-orders", ALL),
                new Endpoint("POST /links/invoice-orders", OPERATORS),
                new Endpoint("DELETE /links/invoice-orders/{id}", OPERATORS),
                new Endpoint("GET /links/invoice-items", ALL),
                new Endpoint("POST /links/invoice-items", OPERATORS),
                new Endpoint("DELETE /links/invoice-items/{id}", OPERATORS),
                new Endpoint("GET /links/payments", ALL),
                new Endpoint("POST /links/payments", OPERATORS),
                new Endpoint("DELETE /links/payments/{id}", OPERATORS),
                new Endpoint("GET /findings", ALL),
                new Endpoint("GET /findings/{id}", ALL),
                new Endpoint("POST /findings/{id}/acknowledge", OPERATORS),
                new Endpoint("POST /findings/{id}/dismiss", OPERATORS),
                new Endpoint("GET /rules", ALL),
                new Endpoint("PUT /rules/{code}", MANAGERS),
                new Endpoint("GET /reconciliation-runs", ALL),
                new Endpoint("POST /reconciliation-runs", OPERATORS),
                new Endpoint("GET /reports/summary", ALL),
                new Endpoint("GET /reports/findings.csv", ALL));
        return endpoints.stream().flatMap(e -> ALL.stream().sorted()
                .map(role -> Arguments.of(e.name(), role, e.allowed().contains(role))));
    }

    @ParameterizedTest(name = "{0} como {1}: permitido = {2}")
    @MethodSource("matrix")
    void eachRoleReachesOnlyWhatTheMatrixAllows(String endpoint, String role, boolean allowed) throws Exception {
        Session session = sessions.get(role);
        if (endpoint.equals("POST /documents/{id}/reprocess")) {
            rejectedDocument();
        }
        var result = endpoint.equals("POST /documents")
                ? upload(session, "nota.xml", nfeXml(), null)
                : mvc.perform(as(session, request(endpoint)));
        int statusCode = result.andReturn().getResponse().getStatus();

        if (allowed) {
            assertThat(statusCode).as("%s como %s", endpoint, role).isBetween(200, 299);
        } else {
            assertThat(statusCode).as("%s como %s", endpoint, role).isEqualTo(403);
        }
    }

    /** Um documento que pode ser reprocessado, criado na hora porque o pedido muda o estado dele. */
    private void rejectedDocument() throws Exception {
        documentId = uploadOk(sessions.get("OWNER"), nfeXml());
        UUID id = UUID.fromString(documentId);
        jdbc.sql("UPDATE processing_job SET status = 'FAILED' WHERE document_id = :id").param("id", id).update();
        jdbc.sql("UPDATE document SET status = 'REJECTED' WHERE id = :id").param("id", id).update();
    }

    private MockHttpServletRequestBuilder request(String endpoint) {
        return switch (endpoint) {
            case "GET /members" -> get("/api/v1/members");
            case "PATCH /members/{id}" -> patchJson("/api/v1/members/" + viewerMembershipId, "{\"role\": \"VIEWER\"}");
            case "GET /invitations" -> get("/api/v1/invitations");
            case "POST /invitations" -> json(post("/api/v1/invitations"),
                    "{\"email\": \"%s\", \"role\": \"VIEWER\"}".formatted(uniqueEmail("matriz")));
            case "GET /companies" -> get("/api/v1/companies");
            case "GET /companies/{id}" -> get("/api/v1/companies/" + companyId);
            case "POST /companies" -> json(post("/api/v1/companies"),
                    "{\"taxId\": \"%s\", \"legalName\": \"Filial\"}".formatted(randomCnpj()));
            case "PATCH /companies/{id}" -> patchJson("/api/v1/companies/" + companyId, "{\"tradeName\": \"Matriz\"}");
            case "GET /suppliers" -> get("/api/v1/suppliers");
            case "GET /suppliers/{id}" -> get("/api/v1/suppliers/" + supplierId);
            case "GET /documents" -> get("/api/v1/documents");
            case "GET /documents/{id}" -> get("/api/v1/documents/" + documentId);
            case "GET /documents/{id}/history" -> get("/api/v1/documents/" + documentId + "/history");
            case "GET /documents/{id}/issues" -> get("/api/v1/documents/" + documentId + "/issues");
            case "GET /documents/{id}/content" -> get("/api/v1/documents/" + documentId + "/content");
            case "POST /documents/{id}/reprocess" -> post("/api/v1/documents/" + documentId + "/reprocess");
            case "GET /invoices" -> get("/api/v1/invoices");
            case "GET /invoices/{id}" -> get("/api/v1/invoices/" + invoiceId);
            case "GET /invoices/{id}/sources" -> get("/api/v1/invoices/" + invoiceId + "/sources");
            case "GET /purchase-orders" -> get("/api/v1/purchase-orders");
            case "GET /purchase-orders/{id}" -> get("/api/v1/purchase-orders/" + orderId);
            case "GET /payments" -> get("/api/v1/payments");
            case "GET /payments/{id}" -> get("/api/v1/payments/" + paymentId);
            case "GET /csv-templates/{type}" -> get("/api/v1/csv-templates/PAYMENT_CSV");
            case "GET /suppliers/{id}/item-codes" -> get("/api/v1/suppliers/" + supplierId + "/item-codes");
            case "PUT /suppliers/{id}/item-codes" -> mapping();
            case "DELETE /suppliers/{id}/item-codes/{mappingId}" -> delete("/api/v1/suppliers/" + supplierId
                    + "/item-codes/" + idAsOwner(mapping()));
            case "GET /links/invoice-orders" -> get("/api/v1/links/invoice-orders");
            case "POST /links/invoice-orders" -> link("invoice-orders");
            case "DELETE /links/invoice-orders/{id}" -> delete("/api/v1/links/invoice-orders/"
                    + idAsOwner(link("invoice-orders")));
            case "GET /links/invoice-items" -> get("/api/v1/links/invoice-items");
            case "POST /links/invoice-items" -> link("invoice-items");
            case "DELETE /links/invoice-items/{id}" -> delete("/api/v1/links/invoice-items/"
                    + idAsOwner(link("invoice-items")));
            case "GET /links/payments" -> get("/api/v1/links/payments");
            case "POST /links/payments" -> link("payments");
            case "DELETE /links/payments/{id}" -> delete("/api/v1/links/payments/" + idAsOwner(link("payments")));
            case "GET /findings" -> get("/api/v1/findings");
            case "GET /findings/{id}" -> get("/api/v1/findings/" + openFinding().get("id"));
            case "POST /findings/{id}/acknowledge" -> decision("acknowledge");
            case "POST /findings/{id}/dismiss" -> decision("dismiss");
            case "GET /rules" -> get("/api/v1/rules");
            case "PUT /rules/{code}" -> json(put("/api/v1/rules/PAYMENT_DUPLICATE"), "{\"enabled\": true}");
            case "GET /reconciliation-runs" -> get("/api/v1/reconciliation-runs");
            case "POST /reconciliation-runs" -> post("/api/v1/reconciliation-runs");
            case "GET /reports/summary" -> get("/api/v1/reports/summary");
            case "GET /reports/findings.csv" -> get("/api/v1/reports/findings.csv");
            default -> throw new IllegalArgumentException(endpoint);
        };
    }

    @Test
    void everyEndpointDeclaresWhoCanCallIt() {
        var ours = handlerMapping.getHandlerMethods().entrySet().stream()
                .filter(e -> e.getValue().getBeanType().getPackageName().startsWith("com.documentflow"))
                .toList();
        List<String> missing = ours.stream()
                .filter(e -> !hasPreAuthorize(e.getValue()))
                .map(e -> e.getKey().toString())
                .toList();

        assertThat(ours).hasSizeGreaterThanOrEqualTo(20);
        assertThat(missing).as("endpoints sem @PreAuthorize").isEmpty();
    }

    @Test
    void onlyAnOwnerGrantsOrTouchesTheOwnerRole() throws Exception {
        Session owner = sessions.get("OWNER");
        Session admin = sessions.get("ADMIN");

        mvc.perform(json(as(admin, post("/api/v1/invitations")),
                "{\"email\": \"%s\", \"role\": \"OWNER\"}".formatted(uniqueEmail("dono2"))))
                .andExpect(status().isForbidden());
        String ownerMembership = membershipIdOf(owner, owner.email());
        mvc.perform(as(admin, patchJson("/api/v1/members/" + ownerMembership, "{\"status\": \"DISABLED\"}")))
                .andExpect(status().isForbidden());
        mvc.perform(as(admin, patchJson("/api/v1/members/" + viewerMembershipId, "{\"role\": \"OWNER\"}")))
                .andExpect(status().isForbidden());
    }

    @Test
    void theLastOwnerCannotStepDown() throws Exception {
        Session owner = register("Último Dono");
        String ownMembership = membershipIdOf(owner, owner.email());

        mvc.perform(as(owner, patchJson("/api/v1/members/" + ownMembership, "{\"role\": \"ADMIN\"}")))
                .andExpect(status().isConflict());
        mvc.perform(as(owner, patchJson("/api/v1/members/" + ownMembership, "{\"status\": \"DISABLED\"}")))
                .andExpect(status().isConflict());

        Session secondOwner = addMember(owner, "OWNER");
        mvc.perform(as(owner, patchJson("/api/v1/members/" + ownMembership, "{\"role\": \"ADMIN\"}")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ADMIN"));
        assertThat(secondOwner.role()).isEqualTo("OWNER");
    }

    @Test
    void roleChangeAppliesOnTheNextTokenAndDeactivationEndsTheSession() throws Exception {
        Session owner = register("Mudança de Perfil");
        Session analyst = addMember(owner, "ANALYST");
        String membership = membershipIdOf(owner, analyst.email());

        mvc.perform(as(owner, patchJson("/api/v1/members/" + membership, "{\"role\": \"VIEWER\"}")))
                .andExpect(status().isOk());
        Session refreshed = session(refresh(analyst.refreshToken()).andExpect(status().isOk()), analyst.email());
        assertThat(refreshed.role()).isEqualTo("VIEWER");

        mvc.perform(as(owner, patchJson("/api/v1/members/" + membership, "{\"status\": \"DISABLED\"}")))
                .andExpect(status().isOk());
        refresh(refreshed.refreshToken()).andExpect(status().isUnauthorized());
        login(analyst.email(), PASSWORD).andExpect(status().isForbidden());
    }

    /**
     * O access token vale até 15 minutos depois de uma mudança de perfil. Essa janela não pode servir
     * para desfazer a mudança: quem mexe em membros e convites é conferido no banco, não no token.
     */
    @Test
    void aDeactivatedAdminCannotUseTheOldTokenToRestoreAccess() throws Exception {
        Session owner = register("Token Antigo");
        Session admin = addMember(owner, "ADMIN");
        String adminMembership = membershipIdOf(owner, admin.email());
        mvc.perform(as(owner, patchJson("/api/v1/members/" + adminMembership, "{\"status\": \"DISABLED\"}")))
                .andExpect(status().isOk());

        mvc.perform(as(admin, patchJson("/api/v1/members/" + adminMembership, "{\"status\": \"ACTIVE\"}")))
                .andExpect(status().isForbidden());
        mvc.perform(json(as(admin, post("/api/v1/invitations")),
                        "{\"email\": \"%s\", \"role\": \"ADMIN\"}".formatted(uniqueEmail("comparsa"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void aDemotedOwnerCannotUseTheOldTokenToPromoteThemselvesBack() throws Exception {
        Session first = register("Dono Rebaixado");
        Session second = addMember(first, "OWNER");
        String firstMembership = membershipIdOf(first, first.email());
        mvc.perform(as(second, patchJson("/api/v1/members/" + firstMembership, "{\"role\": \"ANALYST\"}")))
                .andExpect(status().isOk());

        mvc.perform(as(first, patchJson("/api/v1/members/" + firstMembership, "{\"role\": \"OWNER\"}")))
                .andExpect(status().isForbidden());
    }

    @Test
    void publicAuthRoutesIgnoreAStaleBearerHeader() throws Exception {
        Session owner = register("Cabeçalho Velho");

        mvc.perform(json(post("/api/v1/auth/refresh"), "{\"refreshToken\": \"%s\"}".formatted(owner.refreshToken()))
                        .header("Authorization", "Bearer token.vencido.qualquer"))
                .andExpect(status().isOk());
    }

    private static boolean hasPreAuthorize(HandlerMethod handler) {
        Method method = handler.getMethod();
        return AnnotatedElementUtils.hasAnnotation(method, PreAuthorize.class)
                || AnnotatedElementUtils.hasAnnotation(handler.getBeanType(), PreAuthorize.class);
    }

    /** CNPJ válido e diferente a cada chamada, para não esbarrar na unicidade por organização. */
    private static String randomCnpj() {
        String base = String.format("%08d0001", (long) (Math.random() * 100_000_000));
        int d1 = digit(base, new int[] {5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2});
        int d2 = digit(base + d1, new int[] {6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2});
        return base + d1 + d2;
    }

    private static int digit(String value, int[] weights) {
        int sum = 0;
        for (int i = 0; i < weights.length; i++) {
            sum += (value.charAt(i) - 48) * weights[i];
        }
        int rest = sum % 11;
        return rest < 2 ? 0 : 11 - rest;
    }
}
