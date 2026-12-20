package com.documentflow.registry;

import com.documentflow.registry.persistence.BusinessPartnerRepository;
import com.documentflow.shared.error.ApiException;
import com.documentflow.shared.persistence.Ids;
import com.documentflow.shared.taxid.TaxId;
import com.documentflow.shared.tenant.TenantContext;
import com.documentflow.shared.web.PageResponse;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Fornecedores da organização atual. Ninguém os cadastra à mão: eles nascem na importação. */
@Service
public class SupplierService {

    /** Nome de um fornecedor que até agora só apareceu num pagamento, que não traz o nome. */
    static final String UNNAMED = "(nome não informado)";

    private final BusinessPartnerRepository partners;
    private final Clock clock;

    SupplierService(BusinessPartnerRepository partners, Clock clock) {
        this.partners = partners;
        this.clock = clock;
    }

    /**
     * Id do fornecedor, criado se for novo.
     *
     * @param seenAt emissão da nota que traz este nome. Vale o nome da nota mais recente, seja qual for
     *               a ordem em que elas são importadas.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID ensure(TaxId taxId, String legalName, Instant seenAt) {
        partners.createOrRename(Ids.newId(), TenantContext.current(), taxId.value(), taxId.type().name(), legalName,
                seenAt, clock.instant());
        return partners.findByTaxId(taxId.value()).orElseThrow().getId();
    }

    /**
     * Id do fornecedor citado num CSV, criado se for novo. O CSV não troca o nome de quem já veio numa
     * nota: o nome fica como o de uma data anterior a qualquer emissão.
     *
     * @param legalName nulo quando o arquivo não informa (pagamentos); qualquer nome o substitui
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID ensureFromCsv(TaxId taxId, String legalName) {
        partners.createOrRename(Ids.newId(), TenantContext.current(), taxId.value(), taxId.type().name(),
                legalName == null ? UNNAMED : legalName,
                legalName == null ? Instant.EPOCH : Instant.EPOCH.plusSeconds(1), clock.instant());
        return partners.findByTaxId(taxId.value()).orElseThrow().getId();
    }

    @Transactional(readOnly = true)
    public PageResponse<SupplierView> list(Pageable pageable) {
        // ordem fixa; o desempate por id mantém a paginação estável
        return PageResponse.of(partners.findAllByOrderByLegalNameAscIdAsc(
                PageRequest.of(pageable.getPageNumber(), pageable.getPageSize())), SupplierView::of);
    }

    @Transactional(readOnly = true)
    public SupplierView get(UUID id) {
        return partners.findById(id).map(SupplierView::of)
                .orElseThrow(() -> ApiException.notFound("Fornecedor não encontrado."));
    }

    /** Para outros módulos mostrarem o fornecedor numa listagem sem uma consulta por linha. */
    @Transactional(readOnly = true)
    public Map<UUID, SupplierView> byId(Collection<UUID> ids) {
        return partners.findAllById(ids).stream().map(SupplierView::of)
                .collect(Collectors.toMap(SupplierView::id, Function.identity()));
    }
}
