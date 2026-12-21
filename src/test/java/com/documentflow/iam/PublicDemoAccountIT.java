package com.documentflow.iam;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.documentflow.support.ApiIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** A senha da conta de demonstração é pública: erro de um visitante não pode barrar os outros. */
@TestPropertySource(properties = "documentflow.iam.public-account-email=visitante@exemplo.com.br")
class PublicDemoAccountIT extends ApiIntegrationTest {

    @Test
    void wrongPasswordsNeverLockThePublicAccountButStillLockTheOthers() throws Exception {
        register("Demonstração", "visitante@exemplo.com.br", CNPJ);
        Session other = register("Outra");

        for (int attempt = 0; attempt < 6; attempt++) {
            login("Visitante@exemplo.com.br", "senha-errada-123").andExpect(status().isUnauthorized());
            login(other.email(), "senha-errada-123").andExpect(status().isUnauthorized());
        }

        loginOk("visitante@exemplo.com.br");
        login(other.email(), PASSWORD).andExpect(status().isUnauthorized());
    }
}
