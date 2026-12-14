package com.documentflow.registry.web;

import com.documentflow.registry.CompanyService;
import com.documentflow.registry.CompanyView;
import com.documentflow.shared.security.Authz;
import com.documentflow.shared.taxid.Cnpj;
import com.documentflow.shared.taxid.ValidCnpj;
import com.documentflow.shared.web.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/companies")
class CompanyController {

    private final CompanyService companies;

    CompanyController(CompanyService companies) {
        this.companies = companies;
    }

    @GetMapping
    @PreAuthorize(Authz.ANY_MEMBER)
    PageResponse<CompanyView> list(@PageableDefault(size = 20) Pageable pageable) {
        return companies.list(pageable);
    }

    @GetMapping("/{id}")
    @PreAuthorize(Authz.ANY_MEMBER)
    CompanyView get(@PathVariable UUID id) {
        return companies.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(Authz.MANAGER)
    CompanyView create(@Valid @RequestBody CreateCompanyRequest request) {
        return companies.create(Cnpj.parse(request.taxId()), request.legalName(), request.tradeName());
    }

    @PatchMapping("/{id}")
    @PreAuthorize(Authz.MANAGER)
    CompanyView update(@PathVariable UUID id, @Valid @RequestBody UpdateCompanyRequest request) {
        return companies.update(id, request.legalName(), request.tradeName(), request.active());
    }

    record CreateCompanyRequest(
            @NotBlank(message = "Informe o CNPJ.") @ValidCnpj String taxId,
            @NotBlank(message = "Informe a razão social.") @Size(max = 150) String legalName,
            @Size(max = 150) String tradeName) {
    }

    record UpdateCompanyRequest(
            @Size(min = 1, max = 150) String legalName,
            @Size(max = 150) String tradeName,
            Boolean active) {
    }
}
