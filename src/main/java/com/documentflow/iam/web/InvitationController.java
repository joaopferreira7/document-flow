package com.documentflow.iam.web;

import com.documentflow.iam.application.AuthResult;
import com.documentflow.iam.application.AuthService;
import com.documentflow.iam.application.AuthService.AcceptInvitationCommand;
import com.documentflow.iam.application.InvitationService;
import com.documentflow.iam.application.InvitationService.CreatedInvitation;
import com.documentflow.iam.application.InvitationService.InvitationView;
import com.documentflow.iam.domain.Role;
import com.documentflow.shared.security.Authz;
import com.documentflow.shared.web.PageResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/invitations")
class InvitationController {

    private final InvitationService invitations;
    private final AuthService auth;

    InvitationController(InvitationService invitations, AuthService auth) {
        this.invitations = invitations;
        this.auth = auth;
    }

    @GetMapping
    @PreAuthorize(Authz.MANAGER)
    PageResponse<InvitationView> list(@PageableDefault(size = 20) Pageable pageable) {
        return invitations.list(pageable);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(Authz.MANAGER)
    CreatedInvitation create(@Valid @RequestBody CreateInvitationRequest r) {
        return invitations.create(r.email(), r.role());
    }

    @PostMapping("/accept")
    @PreAuthorize(Authz.PUBLIC)
    @SecurityRequirements
    AuthResult accept(@Valid @RequestBody AcceptInvitationRequest r, HttpServletRequest request) {
        return auth.acceptInvitation(new AcceptInvitationCommand(r.token(), r.fullName(), r.password()),
                request.getRemoteAddr());
    }

    record CreateInvitationRequest(
            @NotBlank(message = "Informe o e-mail.") @Email(message = "E-mail inválido.") @Size(max = 254) String email,
            @NotNull(message = "Informe o perfil.") Role role) {
    }

    record AcceptInvitationRequest(
            @NotBlank @Size(max = 100) String token,
            @Size(max = 120) String fullName,
            @NotBlank @Size(min = 10, max = 128, message = "A senha precisa ter de 10 a 128 caracteres.") String password) {
    }
}
