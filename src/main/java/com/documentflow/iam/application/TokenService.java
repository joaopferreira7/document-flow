package com.documentflow.iam.application;

import com.documentflow.iam.domain.RefreshToken;
import com.documentflow.iam.domain.Role;
import com.documentflow.iam.persistence.RefreshTokenRepository;
import com.documentflow.shared.security.JwtProperties;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

/** Emite o par de tokens. Precisa rodar dentro de uma transação (grava o refresh token). */
@Component
class TokenService {

    private final JwtEncoder encoder;
    private final JwtProperties props;
    private final RefreshTokenRepository refreshTokens;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    TokenService(JwtEncoder encoder, JwtProperties props, RefreshTokenRepository refreshTokens, Clock clock) {
        this.encoder = encoder;
        this.props = props;
        this.refreshTokens = refreshTokens;
        this.clock = clock;
    }

    /** Novo par; {@code familyId} nulo abre uma família nova (login, cadastro, troca de organização). */
    IssuedTokens issue(UUID organizationId, UUID userId, Role role, UUID familyId) {
        Instant now = clock.instant();
        String refresh = newOpaqueToken();
        RefreshToken entity = new RefreshToken(organizationId, userId,
                familyId != null ? familyId : UUID.randomUUID(), hash(refresh), now.plus(props.refreshTokenTtl()));
        // grava já: a rotação aponta replaced_by_id para esta linha
        refreshTokens.saveAndFlush(entity);
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(props.issuer())
                .subject(userId.toString())
                .issuedAt(now)
                .expiresAt(now.plus(props.accessTokenTtl()))
                .claim("org", organizationId.toString())
                .claim("role", role.name())
                .build();
        String access = encoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(SignatureAlgorithm.RS256).build(), claims)).getTokenValue();
        return new IssuedTokens(access, refresh, props.accessTokenTtl().toSeconds(), entity.getId());
    }

    /** 256 bits aleatórios em base64url. */
    String newOpaqueToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** SHA-256 basta: o token já é aleatório e longo, não precisa de hash lento como senha. */
    static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    record IssuedTokens(String accessToken, String refreshToken, long expiresIn, UUID refreshTokenId) {
    }
}
