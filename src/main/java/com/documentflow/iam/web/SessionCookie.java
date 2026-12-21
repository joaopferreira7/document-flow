package com.documentflow.iam.web;

import com.documentflow.iam.application.AuthResult;
import com.documentflow.shared.error.ApiException;
import com.documentflow.shared.security.JwtProperties;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import org.springframework.web.util.WebUtils;

/**
 * A sessão do navegador: com o cabeçalho {@code X-Session-Mode: cookie}, o refresh token vai e volta num
 * cookie {@code HttpOnly} em vez do corpo, e um script na página não consegue lê-lo.
 *
 * <p>O cabeçalho também é a proteção contra CSRF: outro site não consegue enviá-lo sem uma permissão de
 * CORS, que a API não dá. O {@code SameSite=Strict} é a segunda barreira.
 */
@Component
class SessionCookie {

    static final String HEADER = "X-Session-Mode";
    private static final String NAME = "df_refresh";
    private static final String PATH = "/api/v1/auth";

    private final Duration ttl;

    SessionCookie(JwtProperties properties) {
        this.ttl = properties.refreshTokenTtl();
    }

    /** Guarda o refresh token no cookie e o tira do corpo, se o cliente pediu. */
    AuthResult deliver(AuthResult result, HttpServletRequest request, HttpServletResponse response) {
        if (!requested(request)) {
            return result;
        }
        write(response, result.refreshToken(), ttl);
        return result.withoutRefreshToken();
    }

    /** O token do cookie no modo de navegador; nos outros clientes, o do corpo. */
    String read(HttpServletRequest request, String fromBody) {
        if (!requested(request)) {
            if (fromBody == null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "Informe o refresh token.");
            }
            return fromBody;
        }
        Cookie cookie = WebUtils.getCookie(request, NAME);
        if (cookie == null || cookie.getValue().isBlank()) {
            throw ApiException.unauthorized("Sessão encerrada. Entre de novo.");
        }
        return cookie.getValue();
    }

    void clear(HttpServletRequest request, HttpServletResponse response) {
        if (requested(request)) {
            write(response, "", Duration.ZERO);
        }
    }

    private static boolean requested(HttpServletRequest request) {
        return "cookie".equalsIgnoreCase(request.getHeader(HEADER));
    }

    private static void write(HttpServletResponse response, String value, Duration maxAge) {
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(NAME, value)
                .httpOnly(true).secure(true).sameSite("Strict").path(PATH).maxAge(maxAge).build().toString());
    }
}
