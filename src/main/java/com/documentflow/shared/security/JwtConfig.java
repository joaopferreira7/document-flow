package com.documentflow.shared.security;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.util.StringUtils;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(JwtProperties.class)
class JwtConfig {

    private static final Logger log = LoggerFactory.getLogger(JwtConfig.class);

    @Bean
    RsaKeys jwtKeys(JwtProperties props) throws NoSuchAlgorithmException {
        if (StringUtils.hasText(props.privateKey()) && StringUtils.hasText(props.publicKey())) {
            return new RsaKeys(
                    RsaKeyConverters.pkcs8().convert(pem(props.privateKey())),
                    RsaKeyConverters.x509().convert(pem(props.publicKey())));
        }
        if (!props.allowEphemeralKey()) {
            throw new IllegalStateException(
                    "Defina documentflow.security.jwt.private-key e public-key (PEM) para assinar os tokens.");
        }
        log.warn("Sem chaves JWT configuradas: usando um par gerado na memória. Só para desenvolvimento e testes.");
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair pair = generator.generateKeyPair();
        return new RsaKeys((RSAPrivateKey) pair.getPrivate(), (RSAPublicKey) pair.getPublic());
    }

    @Bean
    JwtEncoder jwtEncoder(RsaKeys keys) {
        RSAKey jwk = new RSAKey.Builder(keys.publicKey()).privateKey(keys.privateKey()).build();
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(jwk)));
    }

    @Bean
    JwtDecoder jwtDecoder(RsaKeys keys, JwtProperties props) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(keys.publicKey()).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(props.issuer())));
        return decoder;
    }

    private static ByteArrayInputStream pem(String value) {
        return new ByteArrayInputStream(value.replace("\\n", "\n").getBytes(StandardCharsets.US_ASCII));
    }

    record RsaKeys(RSAPrivateKey privateKey, RSAPublicKey publicKey) {
    }
}
