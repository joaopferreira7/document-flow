package com.documentflow.registry;

import com.documentflow.audit.AuditLog;
import com.documentflow.registry.domain.Company;
import com.documentflow.registry.persistence.CompanyRepository;
import com.documentflow.shared.error.ApiException;
import com.documentflow.shared.taxid.Cnpj;
import com.documentflow.shared.tenant.TenantContext;
import com.documentflow.shared.web.PageResponse;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Empresas da organização atual. A organização vem sempre do contexto, nunca do request. */
@Service
public class CompanyService {

    private final CompanyRepository companies;
    private final AuditLog audit;

    CompanyService(CompanyRepository companies, AuditLog audit) {
        this.companies = companies;
        this.audit = audit;
    }

    /** Primeira empresa, criada junto com a organização no cadastro (UC-01). */
    @Transactional
    public CompanyView registerInitial(UUID organizationId, Cnpj taxId, String legalName, String tradeName) {
        return CompanyView.of(companies.save(new Company(organizationId, taxId, legalName, tradeName)));
    }

    @Transactional
    public CompanyView create(Cnpj taxId, String legalName, String tradeName) {
        if (companies.existsByTaxId(taxId.value())) {
            throw ApiException.conflict("Esta organização já tem uma empresa com este CNPJ.");
        }
        Company company = companies.save(new Company(TenantContext.current(), taxId, legalName, tradeName));
        audit.record("COMPANY_CREATED", "company", company.getId(), Map.of("taxId", taxId.value()));
        return CompanyView.of(company);
    }

    @Transactional(readOnly = true)
    public PageResponse<CompanyView> list(Pageable pageable) {
        return PageResponse.of(companies.findAllByOrderByLegalName(pageable), CompanyView::of);
    }

    @Transactional(readOnly = true)
    public CompanyView get(UUID id) {
        return CompanyView.of(find(id));
    }

    /** Todas, para a conferência mostrar os CNPJs. São poucas por organização. */
    @Transactional(readOnly = true)
    public List<CompanyView> all() {
        return companies.findAll().stream().map(CompanyView::of).toList();
    }

    /** Quem importa um documento procura por aqui a empresa a que ele pertence. */
    @Transactional(readOnly = true)
    public Optional<CompanyView> findByTaxId(Cnpj taxId) {
        return companies.findByTaxId(taxId.value()).map(CompanyView::of);
    }

    @Transactional
    public CompanyView update(UUID id, String legalName, String tradeName, Boolean active) {
        Company company = find(id);
        company.rename(legalName, tradeName);
        if (active != null) {
            company.setActive(active);
        }
        audit.record("COMPANY_UPDATED", "company", company.getId(), Map.of());
        return CompanyView.of(company);
    }

    private Company find(UUID id) {
        return companies.findById(id).orElseThrow(() -> ApiException.notFound("Empresa não encontrada."));
    }
}
