package com.documentflow.shared.security;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Chaves RS256 em PEM, vindas do ambiente. Sem chaves, a aplicação só sobe se
 * {@code allowEphemeralKey} estiver ligado (desenvolvimento e testes): gera um par na memória,
 * e os tokens deixam de valer a cada reinício.
 */
@ConfigurationProperties("documentflow.security.jwt")
public record JwtProperties(
        String privateKey,
        String publicKey,
        @DefaultValue("false") boolean allowEphemeralKey,
        @DefaultValue("documentflow") String issuer,
        @DefaultValue("15m") Duration accessTokenTtl,
        @DefaultValue("7d") Duration refreshTokenTtl) {
}
