package com.documentflow;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.documentflow.support.ApiIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** O que muda em produção: a documentação da API some e o cadastro pode ser fechado. */
@ActiveProfiles("prod")
@TestPropertySource(properties = "documentflow.iam.registration-enabled=false")
class ProductionProfileIT extends ApiIntegrationTest {

    @Test
    void theApiDocumentationIsNotServed() throws Exception {
        mvc.perform(get("/v3/api-docs")).andExpect(status().isNotFound());
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isNotFound());
    }

    @Test
    void registrationCanBeClosed() throws Exception {
        mvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/register")
                        .contentType("application/json").content("""
                                {"organizationName": "Fechado", "fullName": "Pessoa", "email": "x@exemplo.com.br",
                                 "password": "senha-de-teste-123",
                                 "company": {"taxId": "11222333000181", "legalName": "Fechado Ltda"}}"""))
                .andExpect(status().isForbidden());
    }
}
