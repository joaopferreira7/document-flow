package com.documentflow.shared.error;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.ServletWebRequest;

class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void aDuplicateKeyIsAConflict() {
        assertThat(statusFor("23505")).isEqualTo(409);
    }

    /** Chave estrangeira, NOT NULL ou CHECK violados são defeito nosso: 500, com log. */
    @Test
    void anyOtherConstraintViolationIsAnUnexpectedError() {
        for (String state : new String[] {"23503", "23502", "23514"}) {
            assertThat(statusFor(state)).as(state).isEqualTo(500);
        }
    }

    private int statusFor(String sqlState) {
        var ex = new DataIntegrityViolationException("falhou", new SQLException("detalhe interno", sqlState));
        var response = handler.integrity(ex, new ServletWebRequest(new MockHttpServletRequest()));
        assertThat(String.valueOf(response.getBody())).doesNotContain("detalhe interno");
        return response.getStatusCode().value();
    }
}
