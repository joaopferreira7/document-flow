package com.documentflow.iam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.documentflow.support.ApiIntegrationTest;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** A sessão do navegador: o refresh token fica num cookie que o JavaScript não lê. */
class CookieSessionIT extends ApiIntegrationTest {

    private static final String COOKIE = "df_refresh";

    @Test
    void cookieLoginKeepsTheRefreshTokenOutOfTheBody() throws Exception {
        String email = register("Cookie Login").email();

        MockHttpServletResponse response = cookieLogin(email).andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isEmpty())
                .andReturn().getResponse();

        assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).startsWith(COOKIE + "=")
                .contains("HttpOnly", "Secure", "SameSite=Strict", "Path=/api/v1/auth", "Max-Age=604800");
    }

    @Test
    void loginWithoutTheHeaderKeepsWorkingAsBefore() throws Exception {
        String email = register("Cliente da API").email();

        MockHttpServletResponse response = login(email, PASSWORD).andExpect(status().isOk())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty()).andReturn().getResponse();

        assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).isNull();
    }

    @Test
    void refreshReadsAndRotatesTheCookie() throws Exception {
        Cookie first = cookieOf(cookieLogin(register("Cookie Refresh").email()));

        Cookie second = cookieOf(mvc.perform(browser(post("/api/v1/auth/refresh")).cookie(first))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isEmpty()));

        assertThat(second.getValue()).isNotEqualTo(first.getValue());
        mvc.perform(browser(post("/api/v1/auth/refresh")).cookie(first)).andExpect(status().isUnauthorized());
    }

    /** Outro site consegue enviar o cookie num formulário, mas não o cabeçalho. */
    @Test
    void theCookieAloneDoesNotRefreshNorLogOut() throws Exception {
        Cookie cookie = cookieOf(cookieLogin(register("Cookie CSRF").email()));

        mvc.perform(post("/api/v1/auth/refresh").cookie(cookie)).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/auth/logout").cookie(cookie)).andExpect(status().isBadRequest());

        mvc.perform(browser(post("/api/v1/auth/refresh")).cookie(cookie)).andExpect(status().isOk());
    }

    @Test
    void refreshWithoutACookieIsUnauthorized() throws Exception {
        mvc.perform(browser(post("/api/v1/auth/refresh"))).andExpect(status().isUnauthorized());
    }

    @Test
    void logoutRevokesTheSessionAndClearsTheCookie() throws Exception {
        Cookie cookie = cookieOf(cookieLogin(register("Cookie Logout").email()));

        MockHttpServletResponse response = mvc.perform(browser(post("/api/v1/auth/logout")).cookie(cookie))
                .andExpect(status().isNoContent()).andReturn().getResponse();

        assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).contains(COOKIE + "=;", "Max-Age=0", "Path=/api/v1/auth");
        mvc.perform(browser(post("/api/v1/auth/refresh")).cookie(cookie)).andExpect(status().isUnauthorized());
    }

    @Test
    void switchingOrganizationAlsoUsesTheCookie() throws Exception {
        Session session = register("Cookie Troca");

        mvc.perform(browser(json(as(session, post("/api/v1/auth/switch-organization")),
                        "{\"organizationId\": \"%s\"}".formatted(session.organizationId()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refreshToken").isEmpty())
                .andExpect(result -> assertThat(result.getResponse().getCookie(COOKIE)).isNotNull());
    }

    private ResultActions cookieLogin(String email) throws Exception {
        return mvc.perform(browser(json(post("/api/v1/auth/login"),
                "{\"email\": \"%s\", \"password\": \"%s\"}".formatted(email, PASSWORD))));
    }

    private static MockHttpServletRequestBuilder browser(MockHttpServletRequestBuilder request) {
        return request.header("X-Session-Mode", "cookie");
    }

    private static Cookie cookieOf(ResultActions result) {
        return result.andReturn().getResponse().getCookie(COOKIE);
    }
}
