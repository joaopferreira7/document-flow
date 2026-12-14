package com.documentflow.shared.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtValidationException;

class JwtConfigTest {

    private final JwtConfig config = new JwtConfig();

    @Test
    void keysFromTheEnvironmentSignAndVerifyTokens() throws Exception {
        KeyPair pair = rsa();
        // como num .env: PEM numa linha só, com \n escrito
        JwtProperties props = props(pem("PRIVATE KEY", pair.getPrivate().getEncoded()).replace("\n", "\\n"),
                pem("PUBLIC KEY", pair.getPublic().getEncoded()).replace("\n", "\\n"), false);
        JwtConfig.RsaKeys keys = config.jwtKeys(props);

        String token = config.jwtEncoder(keys).encode(params("documentflow")).getTokenValue();

        assertThat(config.jwtDecoder(keys, props).decode(token).getSubject()).isEqualTo("usuario");
        assertThat(keys.publicKey().getEncoded()).isEqualTo(pair.getPublic().getEncoded());
    }

    @Test
    void refusesToStartWithoutKeysOutsideDevelopment() {
        assertThatThrownBy(() -> config.jwtKeys(props(null, null, false)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("private-key");
    }

    @Test
    void tokenFromAnotherIssuerIsRejected() throws Exception {
        JwtProperties props = props(null, null, true);
        JwtConfig.RsaKeys keys = config.jwtKeys(props);

        String token = config.jwtEncoder(keys).encode(params("outro-emissor")).getTokenValue();

        assertThatThrownBy(() -> config.jwtDecoder(keys, props).decode(token))
                .isInstanceOf(JwtValidationException.class);
    }

    private static JwtEncoderParameters params(String issuer) {
        Instant now = Instant.now();
        return JwtEncoderParameters.from(JwsHeader.with(SignatureAlgorithm.RS256).build(),
                JwtClaimsSet.builder().issuer(issuer).subject("usuario").issuedAt(now)
                        .expiresAt(now.plusSeconds(60)).build());
    }

    private static JwtProperties props(String privateKey, String publicKey, boolean ephemeral) {
        return new JwtProperties(privateKey, publicKey, ephemeral, "documentflow", Duration.ofMinutes(15),
                Duration.ofDays(7));
    }

    private static KeyPair rsa() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        return generator.generateKeyPair();
    }

    private static String pem(String type, byte[] der) {
        return "-----BEGIN " + type + "-----\n"
                + Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(der)
                + "\n-----END " + type + "-----\n";
    }
}
