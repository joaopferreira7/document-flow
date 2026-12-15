package com.documentflow.iam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.documentflow.support.ApiIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class AuthFlowIT extends ApiIntegrationTest {

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void registerCreatesOrganizationOwnerAndFirstCompanyThenLoginWorks() throws Exception {
        String email = uniqueEmail("cadastro");
        Session registered = register("Comercial Alfa", email, CNPJ_ALPHANUMERIC);

        assertThat(registered.role()).isEqualTo("OWNER");
        mvc.perform(as(registered, get("/api/v1/companies")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].taxId").value(CNPJ_ALPHANUMERIC))
                .andExpect(jsonPath("$.content[0].taxIdFormatted").value("12.ABC.345/01DE-35"));

        Session loggedIn = loginOk(email.toUpperCase());
        assertThat(loggedIn.organizationId()).isEqualTo(registered.organizationId());
        assertThat(audit(registered.userId(), "ORGANIZATION_REGISTERED")).isEqualTo(1);
        assertThat(audit(registered.userId(), "LOGIN_SUCCEEDED")).isEqualTo(1);
    }

    @Test
    void registerRejectsInvalidCnpjAndDuplicateEmail() throws Exception {
        mvc.perform(json(post("/api/v1/auth/register"), """
                        {"organizationName": "X", "fullName": "Y", "email": "%s", "password": "%s",
                         "company": {"taxId": "11.222.333/0001-82", "legalName": "X Ltda"}}
                        """.formatted(uniqueEmail("cnpj"), PASSWORD)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("company.taxId"));

        String email = uniqueEmail("duplicado");
        register("Primeira", email, CNPJ);
        mvc.perform(json(post("/api/v1/auth/register"), """
                        {"organizationName": "Segunda", "fullName": "Y", "email": "%s", "password": "%s",
                         "company": {"taxId": "%s", "legalName": "Segunda Ltda"}}
                        """.formatted(email, PASSWORD, CNPJ)))
                .andExpect(status().isConflict());
    }

    @Test
    void concurrentRegistrationsWithTheSameEmailNeverAnswer500() throws Exception {
        String email = uniqueEmail("corrida");
        String body = """
                {"organizationName": "Corrida", "fullName": "Y", "email": "%s", "password": "%s",
                 "company": {"taxId": "%s", "legalName": "Corrida Ltda"}}
                """.formatted(email, PASSWORD, CNPJ);
        java.util.List<Integer> statuses = new java.util.ArrayList<>();
        try (var executor = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
            var calls = java.util.stream.Stream.generate(() -> executor.submit(() ->
                    mvc.perform(json(post("/api/v1/auth/register"), body)).andReturn().getResponse().getStatus()))
                    .limit(6).toList();
            for (var call : calls) {
                statuses.add(call.get());
            }
        }

        assertThat(statuses).containsOnly(201, 409).filteredOn(s -> s == 201).hasSize(1);
    }

    @Test
    void unknownEmailAndWrongPasswordGetTheSameAnswer() throws Exception {
        Session owner = register("Respostas Iguais");

        String unknown = login(uniqueEmail("ninguem"), PASSWORD).andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();
        String wrong = login(owner.email(), "senha-errada-123").andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();

        assertThat(detail(unknown)).isEqualTo(detail(wrong)).isEqualTo("E-mail ou senha inválidos.");
    }

    @Test
    void fiveWrongPasswordsLockTheAccountAndTheCorrectOneIsStillRefused() throws Exception {
        Session owner = register("Bloqueio");
        for (int i = 0; i < 5; i++) {
            login(owner.email(), "senha-errada-123").andExpect(status().isUnauthorized());
        }

        String locked = login(owner.email(), PASSWORD).andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();

        assertThat(detail(locked)).isEqualTo("E-mail ou senha inválidos.");
        assertThat(jdbc.queryForObject("select locked_until is not null from app_user where lower(email) = ?",
                Boolean.class, owner.email())).isTrue();
    }

    @Test
    void refreshRotatesAndReusingAnOldTokenRevokesTheWholeFamily() throws Exception {
        Session first = register("Rotação");

        Session second = session(refresh(first.refreshToken()).andExpect(status().isOk()), first.email());
        Session third = session(refresh(second.refreshToken()).andExpect(status().isOk()), first.email());
        assertThat(second.refreshToken()).isNotEqualTo(first.refreshToken());

        // alguém reapresenta um token já trocado: a família inteira cai, inclusive o mais novo
        refresh(first.refreshToken()).andExpect(status().isUnauthorized());
        refresh(third.refreshToken()).andExpect(status().isUnauthorized());
        assertThat(audit(first.userId(), "REFRESH_TOKEN_REUSED")).isEqualTo(1);
    }

    @Test
    void logoutRevokesTheRefreshToken() throws Exception {
        Session owner = register("Logout");

        mvc.perform(json(post("/api/v1/auth/logout"), "{\"refreshToken\": \"%s\"}".formatted(owner.refreshToken())))
                .andExpect(status().isNoContent());

        refresh(owner.refreshToken()).andExpect(status().isUnauthorized());
    }

    @Test
    void invalidAccessTokenIsRejected() throws Exception {
        mvc.perform(get("/api/v1/members").header("Authorization", "Bearer abc.def.ghi"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.correlationId").exists());
    }

    @Test
    void personInTwoOrganizationsCanSwitchBetweenThem() throws Exception {
        Session alpha = register("Grupo Alfa");
        Session beta = register("Grupo Beta");
        String token = createInvitation(beta, alpha.email(), "ANALYST");

        // já tem conta: confirma a senha dela em vez de criar outra
        mvc.perform(json(post("/api/v1/invitations/accept"),
                        "{\"token\": \"%s\", \"password\": \"%s\"}".formatted(token, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.organization.id").value(beta.organizationId()))
                .andExpect(jsonPath("$.organizations.length()").value(2));

        Session inAlpha = loginOk(alpha.email());
        assertThat(inAlpha.organizationId()).isEqualTo(alpha.organizationId());
        Session inBeta = session(mvc.perform(json(as(inAlpha, post("/api/v1/auth/switch-organization")),
                "{\"organizationId\": \"%s\"}".formatted(beta.organizationId()))).andExpect(status().isOk()),
                alpha.email());
        assertThat(inBeta.organizationId()).isEqualTo(beta.organizationId());
        assertThat(inBeta.role()).isEqualTo("ANALYST");

        // convite é de uso único
        mvc.perform(json(post("/api/v1/invitations/accept"),
                        "{\"token\": \"%s\", \"password\": \"%s\"}".formatted(token, PASSWORD)))
                .andExpect(status().isNotFound());
    }

    private Integer audit(String userId, String action) {
        return jdbc.queryForObject("select count(*) from audit_log where actor_user_id = ?::uuid and action = ?",
                Integer.class, userId, action);
    }

    private static String detail(String problem) {
        return com.jayway.jsonpath.JsonPath.read(problem, "$.detail");
    }
}
