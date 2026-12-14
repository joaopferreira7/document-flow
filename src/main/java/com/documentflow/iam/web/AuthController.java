package com.documentflow.iam.web;

import com.documentflow.iam.application.AuthResult;
import com.documentflow.iam.application.AuthService;
import com.documentflow.iam.application.AuthService.RegisterCommand;
import com.documentflow.shared.security.Authz;
import com.documentflow.shared.taxid.ValidCnpj;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
class AuthController {

    private final AuthService auth;

    AuthController(AuthService auth) {
        this.auth = auth;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(Authz.PUBLIC)
    @SecurityRequirements
    AuthResult register(@Valid @RequestBody RegisterRequest r) {
        return auth.register(new RegisterCommand(r.organizationName(), r.fullName(), r.email(), r.password(),
                r.company().taxId(), r.company().legalName(), r.company().tradeName()));
    }

    @PostMapping("/login")
    @PreAuthorize(Authz.PUBLIC)
    @SecurityRequirements
    AuthResult login(@Valid @RequestBody LoginRequest r, HttpServletRequest request) {
        return auth.login(r.email(), r.password(), r.organizationId(), request.getRemoteAddr());
    }

    @PostMapping("/refresh")
    @PreAuthorize(Authz.PUBLIC)
    @SecurityRequirements
    AuthResult refresh(@Valid @RequestBody RefreshRequest r) {
        return auth.refresh(r.refreshToken());
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize(Authz.PUBLIC)
    @SecurityRequirements
    void logout(@Valid @RequestBody RefreshRequest r) {
        auth.logout(r.refreshToken());
    }

    @PostMapping("/switch-organization")
    @PreAuthorize(Authz.ANY_MEMBER)
    AuthResult switchOrganization(@Valid @RequestBody SwitchRequest r) {
        return auth.switchOrganization(r.organizationId());
    }

    record RegisterRequest(
            @NotBlank(message = "Informe o nome da organização.") @Size(max = 120) String organizationName,
            @NotBlank(message = "Informe o nome completo.") @Size(max = 120) String fullName,
            @NotBlank(message = "Informe o e-mail.") @Email(message = "E-mail inválido.") @Size(max = 254) String email,
            @NotBlank @Size(min = 10, max = 128, message = "A senha precisa ter de 10 a 128 caracteres.") String password,
            @NotNull(message = "Informe a primeira empresa.") @Valid CompanyRequest company) {
    }

    record CompanyRequest(
            @NotBlank(message = "Informe o CNPJ.") @ValidCnpj String taxId,
            @NotBlank(message = "Informe a razão social.") @Size(max = 150) String legalName,
            @Size(max = 150) String tradeName) {
    }

    record LoginRequest(
            @NotBlank @Size(max = 254) String email,
            @NotBlank @Size(max = 128) String password,
            UUID organizationId) {
    }

    record RefreshRequest(@NotBlank @Size(max = 100) String refreshToken) {
    }

    record SwitchRequest(@NotNull UUID organizationId) {
    }
}
