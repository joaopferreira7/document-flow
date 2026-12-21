package com.documentflow.iam.application;

import com.documentflow.audit.AuditLog;
import com.documentflow.iam.application.AuthResult.OrganizationSummary;
import com.documentflow.iam.domain.AccountStatus;
import com.documentflow.iam.domain.AppUser;
import com.documentflow.iam.domain.Invitation;
import com.documentflow.iam.domain.Membership;
import com.documentflow.iam.domain.Organization;
import com.documentflow.iam.domain.RefreshToken;
import com.documentflow.iam.domain.Role;
import com.documentflow.iam.persistence.AppUserRepository;
import com.documentflow.iam.persistence.InvitationRepository;
import com.documentflow.iam.persistence.MembershipRepository;
import com.documentflow.iam.persistence.OrganizationRepository;
import com.documentflow.iam.persistence.RefreshTokenRepository;
import com.documentflow.iam.persistence.UserOrganization;
import com.documentflow.registry.CompanyService;
import com.documentflow.shared.error.ApiException;
import com.documentflow.shared.security.CurrentUser;
import com.documentflow.shared.taxid.Cnpj;
import com.documentflow.shared.tenant.TenantContext;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Fluxos que acontecem antes de existir uma organização no contexto: cadastro, login, refresh,
 * logout, troca de organização e aceite de convite.
 *
 * <p>Duas regras guiam esta classe:
 * <ul>
 *   <li>O escopo de sistema é aberto <b>antes</b> da transação. O Hibernate fixa a organização ao
 *       abrir a sessão, então um escopo aberto dentro da transação não teria efeito. As consultas
 *       daqui filtram explicitamente (por e-mail, hash de token ou organização + usuário).</li>
 *   <li>Falhas que precisam ficar gravadas (contador de senha errada, revogação por reuso de token,
 *       auditoria) voltam como resultado da transação, e o erro só é lançado depois do commit.</li>
 * </ul>
 */
@Service
public class AuthService {

    static final String INVALID_CREDENTIALS = "E-mail ou senha inválidos.";
    static final String INVALID_REFRESH = "Sessão expirada. Entre novamente.";

    private final AppUserRepository users;
    private final OrganizationRepository organizations;
    private final MembershipRepository memberships;
    private final RefreshTokenRepository refreshTokens;
    private final InvitationRepository invitations;
    private final CompanyService companies;
    private final TokenService tokens;
    private final PasswordEncoder passwords;
    private final LoginAttemptLimiter limiter;
    private final AuditLog audit;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final boolean registrationEnabled;
    /** Conta de demonstração, de senha pública; vazio quando não há. */
    private final String publicAccountEmail;
    /** Hash usado quando o e-mail não existe, para o tempo de resposta não denunciar a diferença. */
    private final String dummyHash;

    AuthService(AppUserRepository users, OrganizationRepository organizations, MembershipRepository memberships,
            RefreshTokenRepository refreshTokens, InvitationRepository invitations, CompanyService companies,
            TokenService tokens, PasswordEncoder passwords, LoginAttemptLimiter limiter, AuditLog audit,
            TransactionTemplate tx, Clock clock,
            @Value("${documentflow.iam.registration-enabled:true}") boolean registrationEnabled,
            @Value("${documentflow.iam.public-account-email:}") String publicAccountEmail) {
        this.users = users;
        this.organizations = organizations;
        this.memberships = memberships;
        this.refreshTokens = refreshTokens;
        this.invitations = invitations;
        this.companies = companies;
        this.tokens = tokens;
        this.passwords = passwords;
        this.limiter = limiter;
        this.audit = audit;
        this.tx = tx;
        this.clock = clock;
        this.registrationEnabled = registrationEnabled;
        this.publicAccountEmail = publicAccountEmail;
        this.dummyHash = passwords.encode("senha-que-ninguem-usa");
    }

    public record RegisterCommand(String organizationName, String fullName, String email, String password,
            String taxId, String legalName, String tradeName) {
    }

    public record AcceptInvitationCommand(String token, String fullName, String password) {
    }

    /** UC-01: organização, primeiro usuário (OWNER) e primeira empresa, numa transação só. */
    public AuthResult register(RegisterCommand c) {
        if (!registrationEnabled) {
            throw ApiException.forbidden("O cadastro está fechado neste ambiente.");
        }
        Cnpj taxId = Cnpj.parse(c.taxId());
        String passwordHash = passwords.encode(c.password());
        return inSystemTransaction(() -> {
            if (users.findByEmail(c.email()).isPresent()) {
                throw ApiException.conflict("Já existe uma conta com este e-mail. Entre com ela ou use outro.");
            }
            Organization org = organizations.save(new Organization(c.organizationName().strip()));
            AppUser user = users.save(new AppUser(c.email(), passwordHash, c.fullName()));
            memberships.save(new Membership(org.getId(), user.getId(), Role.OWNER));
            companies.registerInitial(org.getId(), taxId, c.legalName(), c.tradeName());
            audit.record(org.getId(), user.getId(), "ORGANIZATION_REGISTERED", "organization", org.getId(),
                    Map.of("taxId", taxId.value()));
            OrganizationSummary active = new OrganizationSummary(org.getId(), org.getName(), Role.OWNER);
            return AuthResult.of(tokens.issue(org.getId(), user.getId(), Role.OWNER, null), active, List.of(active));
        });
    }

    /**
     * Login. E-mail inexistente, senha errada, conta bloqueada ou desativada: a mesma resposta 401.
     * Depois de 5 erros seguidos a conta fica bloqueada por 15 minutos (menos a de
     * demonstração, de senha pública); o IP tem um limite próprio.
     */
    public AuthResult login(String email, String password, UUID organizationId, String ip) {
        limiter.check(ip);
        Attempt attempt = inSystemTransaction(() -> {
            Optional<AppUser> found = users.findByEmail(email);
            if (found.isEmpty()) {
                passwords.matches(password, dummyHash);
                audit.record(null, null, "LOGIN_FAILED", null, null, Map.of("reason", "unknown_email"));
                return Attempt.fail(HttpStatus.UNAUTHORIZED, INVALID_CREDENTIALS);
            }
            AppUser user = found.get();
            Instant now = clock.instant();
            boolean passwordMatches = passwords.matches(password, user.getPasswordHash());
            if (!user.canLogIn(now)) {
                audit.record(null, user.getId(), "LOGIN_FAILED", "app_user", user.getId(),
                        Map.of("reason", user.isActive() ? "locked" : "disabled"));
                return Attempt.fail(HttpStatus.UNAUTHORIZED, INVALID_CREDENTIALS);
            }
            if (!passwordMatches) {
                // com a senha pública o bloqueio não protege nada, só deixaria um visitante barrar os outros
                if (!user.getEmail().equalsIgnoreCase(publicAccountEmail)) {
                    user.registerFailedLogin(now);
                }
                audit.record(null, user.getId(), "LOGIN_FAILED", "app_user", user.getId(),
                        Map.of("reason", "wrong_password"));
                return Attempt.fail(HttpStatus.UNAUTHORIZED, INVALID_CREDENTIALS);
            }
            user.registerSuccessfulLogin();
            List<OrganizationSummary> orgs = activeOrganizationsOf(user.getId());
            if (orgs.isEmpty()) {
                return Attempt.fail(HttpStatus.FORBIDDEN, "Você não tem acesso ativo a nenhuma organização.");
            }
            OrganizationSummary active = organizationId == null ? orgs.getFirst()
                    : orgs.stream().filter(o -> o.id().equals(organizationId)).findFirst().orElse(null);
            if (active == null) {
                return Attempt.fail(HttpStatus.NOT_FOUND, "Organização não encontrada.");
            }
            audit.record(active.id(), user.getId(), "LOGIN_SUCCEEDED", "app_user", user.getId(), Map.of());
            return Attempt.ok(AuthResult.of(tokens.issue(active.id(), user.getId(), active.role(), null), active, orgs));
        });
        if (!attempt.succeeded() && attempt.status() == HttpStatus.UNAUTHORIZED) {
            limiter.recordFailure(ip);
        }
        return attempt.orThrow();
    }

    /**
     * Troca o refresh token por um par novo da mesma família. O perfil vem do vínculo atual, então
     * uma mudança de perfil vale a partir daqui. Token já usado: alguém o copiou, e a família toda cai.
     */
    public AuthResult refresh(String refreshToken) {
        return inSystemTransaction(() -> {
            Optional<RefreshToken> found = refreshTokens.findByTokenHash(TokenService.hash(refreshToken));
            if (found.isEmpty()) {
                return Attempt.fail(HttpStatus.UNAUTHORIZED, INVALID_REFRESH);
            }
            RefreshToken current = found.get();
            Instant now = clock.instant();
            if (current.isRevoked()) {
                // trocado antes: cópia em uso. Revogado por logout ou pela queda da família: só inválido.
                return current.wasRotated() ? reuseDetected(current, now)
                        : Attempt.fail(HttpStatus.UNAUTHORIZED, INVALID_REFRESH);
            }
            if (current.isExpired(now)) {
                return Attempt.fail(HttpStatus.UNAUTHORIZED, INVALID_REFRESH);
            }
            Optional<Membership> membership = activeMembership(current.getOrganizationId(), current.getUserId());
            if (membership.isEmpty()) {
                refreshTokens.revokeFamily(current.getFamilyId(), now);
                return Attempt.fail(HttpStatus.UNAUTHORIZED, INVALID_REFRESH);
            }
            Role role = membership.get().getRole();
            TokenService.IssuedTokens next = tokens.issue(current.getOrganizationId(), current.getUserId(), role,
                    current.getFamilyId());
            if (refreshTokens.rotate(current.getId(), next.refreshTokenId(), now) == 0) {
                // outra requisição trocou este mesmo token um instante antes
                return reuseDetected(current, now);
            }
            List<OrganizationSummary> orgs = activeOrganizationsOf(current.getUserId());
            OrganizationSummary active = orgs.stream()
                    .filter(o -> o.id().equals(current.getOrganizationId())).findFirst().orElseThrow();
            return Attempt.ok(AuthResult.of(next, active, orgs));
        }).orThrow();
    }

    /** Encerra a sessão: revoga a família do refresh token. Responde igual se o token não existir. */
    public void logout(String refreshToken) {
        inSystemTransaction(() -> {
            refreshTokens.findByTokenHash(TokenService.hash(refreshToken)).ifPresent(t -> {
                refreshTokens.revokeFamily(t.getFamilyId(), clock.instant());
                audit.record(t.getOrganizationId(), t.getUserId(), "LOGOUT", "app_user", t.getUserId(), Map.of());
            });
            return null;
        });
    }

    /** RF-005: novo par de tokens para outra organização da qual o usuário é membro ativo. */
    public AuthResult switchOrganization(UUID organizationId) {
        CurrentUser me = CurrentUser.get();
        return inSystemTransaction(() -> {
            List<OrganizationSummary> orgs = activeOrganizationsOf(me.userId());
            OrganizationSummary target = orgs.stream().filter(o -> o.id().equals(organizationId)).findFirst()
                    .orElseThrow(() -> ApiException.notFound("Organização não encontrada."));
            audit.record(target.id(), me.userId(), "ORGANIZATION_SWITCHED", "organization", target.id(),
                    Map.of("from", me.organizationId().toString()));
            return AuthResult.of(tokens.issue(target.id(), me.userId(), target.role(), null), target, orgs);
        });
    }

    /**
     * UC-02: aceite de convite. Quem ainda não tem conta define nome e senha; quem já tem confirma a
     * senha da conta existente.
     */
    public AuthResult acceptInvitation(AcceptInvitationCommand c, String ip) {
        limiter.check(ip);
        String newPasswordHash = passwords.encode(c.password());
        Attempt attempt = inSystemTransaction(() -> {
            Instant now = clock.instant();
            Invitation invitation = invitations.findByTokenHash(TokenService.hash(c.token()))
                    .filter(i -> i.isUsable(now))
                    .filter(i -> organizations.findById(i.getOrganizationId()).map(Organization::isActive).orElse(false))
                    .orElse(null);
            if (invitation == null) {
                return Attempt.fail(HttpStatus.NOT_FOUND, "Convite inválido, expirado ou já usado.");
            }
            UUID orgId = invitation.getOrganizationId();
            AppUser user = users.findByEmail(invitation.getEmail()).orElse(null);
            if (user != null) {
                boolean matches = passwords.matches(c.password(), user.getPasswordHash());
                if (!user.canLogIn(now) || !matches) {
                    if (user.canLogIn(now)) {
                        user.registerFailedLogin(now);
                    }
                    audit.record(orgId, user.getId(), "LOGIN_FAILED", "invitation", invitation.getId(),
                            Map.of("reason", "invitation_wrong_password"));
                    return Attempt.fail(HttpStatus.UNAUTHORIZED, INVALID_CREDENTIALS);
                }
                user.registerSuccessfulLogin();
            } else {
                if (c.fullName() == null || c.fullName().isBlank()) {
                    return Attempt.fail(HttpStatus.BAD_REQUEST, "Informe o nome completo para criar a conta.");
                }
                user = users.save(new AppUser(invitation.getEmail(), newPasswordHash, c.fullName()));
            }
            Membership membership = memberships.findByOrganizationIdAndUserId(orgId, user.getId()).orElse(null);
            if (membership != null && membership.isActive()) {
                return Attempt.fail(HttpStatus.CONFLICT, "Você já é membro desta organização.");
            }
            if (membership == null) {
                membership = memberships.save(new Membership(orgId, user.getId(), invitation.getRole()));
            } else {
                membership.changeRole(invitation.getRole());
                membership.changeStatus(AccountStatus.ACTIVE);
            }
            invitation.accept(now);
            audit.record(orgId, user.getId(), "INVITATION_ACCEPTED", "invitation", invitation.getId(),
                    Map.of("role", invitation.getRole().name()));
            List<OrganizationSummary> orgs = activeOrganizationsOf(user.getId());
            OrganizationSummary active = orgs.stream().filter(o -> o.id().equals(orgId)).findFirst().orElseThrow();
            return Attempt.ok(AuthResult.of(tokens.issue(orgId, user.getId(), invitation.getRole(), null), active, orgs));
        });
        if (!attempt.succeeded() && attempt.status() == HttpStatus.UNAUTHORIZED) {
            limiter.recordFailure(ip);
        }
        return attempt.orThrow();
    }

    private Attempt reuseDetected(RefreshToken token, Instant now) {
        refreshTokens.revokeFamily(token.getFamilyId(), now);
        audit.record(token.getOrganizationId(), token.getUserId(), "REFRESH_TOKEN_REUSED", "app_user",
                token.getUserId(), Map.of("family", token.getFamilyId().toString()));
        return Attempt.fail(HttpStatus.UNAUTHORIZED, INVALID_REFRESH);
    }

    private Optional<Membership> activeMembership(UUID organizationId, UUID userId) {
        boolean userActive = users.findById(userId).map(AppUser::isActive).orElse(false);
        boolean orgActive = organizations.findById(organizationId).map(Organization::isActive).orElse(false);
        if (!userActive || !orgActive) {
            return Optional.empty();
        }
        return memberships.findByOrganizationIdAndUserId(organizationId, userId).filter(Membership::isActive);
    }

    private List<OrganizationSummary> activeOrganizationsOf(UUID userId) {
        return memberships.findActiveOrganizationsOf(userId).stream()
                .map((UserOrganization o) -> new OrganizationSummary(o.organizationId(), o.name(), o.role()))
                .toList();
    }

    private <T> T inSystemTransaction(Supplier<T> work) {
        return TenantContext.callAsSystem(() -> tx.execute(status -> work.get()));
    }

    /** Resultado de uma transação que deve ser gravada mesmo quando a resposta é de erro. */
    private record Attempt(AuthResult result, HttpStatus status, String error) {
        static Attempt ok(AuthResult result) {
            return new Attempt(result, HttpStatus.OK, null);
        }

        static Attempt fail(HttpStatus status, String error) {
            return new Attempt(null, status, error);
        }

        boolean succeeded() {
            return result != null;
        }

        AuthResult orThrow() {
            if (result == null) {
                throw new ApiException(status, error);
            }
            return result;
        }
    }
}
