package com.documentflow.registry;

import com.documentflow.audit.AuditLog;
import com.documentflow.registry.domain.ItemCodeMapping;
import com.documentflow.registry.persistence.BusinessPartnerRepository;
import com.documentflow.registry.persistence.ItemCodeMappingRepository;
import com.documentflow.shared.error.ApiException;
import com.documentflow.shared.tenant.TenantContext;
import com.documentflow.shared.web.PageResponse;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** De-para: o código que o fornecedor usa na nota para o código interno usado no pedido. */
@Service
public class ItemCodeService {

    /** O mesmo tratamento de espaços dos códigos lidos da nota e do CSV (docs/DATABASE.md, seção 5). */
    private static final Pattern SPACES = Pattern.compile("\\s+", Pattern.UNICODE_CHARACTER_CLASS);

    private final ItemCodeMappingRepository mappings;
    private final BusinessPartnerRepository partners;
    private final AuditLog audit;
    private final ApplicationEventPublisher events;

    ItemCodeService(ItemCodeMappingRepository mappings, BusinessPartnerRepository partners, AuditLog audit,
            ApplicationEventPublisher events) {
        this.mappings = mappings;
        this.partners = partners;
        this.audit = audit;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public PageResponse<ItemCodeView> list(UUID supplierId, Pageable pageable) {
        requireSupplier(supplierId);
        return PageResponse.of(mappings.findBySupplierIdOrderBySupplierCodeAsc(supplierId,
                PageRequest.of(pageable.getPageNumber(), pageable.getPageSize())), ItemCodeService::view);
    }

    /** Cria ou troca o código interno de um código do fornecedor. */
    @Transactional
    public ItemCodeView save(UUID supplierId, String supplierCode, String internalCode) {
        requireSupplier(supplierId);
        String code = normalize(supplierCode);
        String internal = normalize(internalCode);
        ItemCodeMapping mapping = mappings.findBySupplierIdAndSupplierCode(supplierId, code)
                .orElseGet(() -> new ItemCodeMapping(TenantContext.current(), supplierId, code));
        mapping.mapTo(internal);
        mapping = mappings.save(mapping);
        audit.record("ITEM_CODE_SAVED", "item_code_mapping", mapping.getId(), Map.of("supplierId",
                supplierId.toString()));
        events.publishEvent(new ItemCodeChanged(supplierId, code));
        return view(mapping);
    }

    @Transactional
    public void remove(UUID supplierId, UUID mappingId) {
        ItemCodeMapping mapping = mappings.findById(mappingId)
                .filter(m -> m.getSupplierId().equals(supplierId))
                .orElseThrow(() -> ApiException.notFound("De-para não encontrado."));
        mappings.delete(mapping);
        audit.record("ITEM_CODE_REMOVED", "item_code_mapping", mappingId, Map.of("supplierId",
                supplierId.toString()));
        events.publishEvent(new ItemCodeChanged(supplierId, mapping.getSupplierCode()));
    }

    /** Por fornecedor, do código dele para o interno. Fornecedor sem de-para não aparece. */
    @Transactional(readOnly = true)
    public Map<UUID, Map<String, String>> mappings(Collection<UUID> supplierIds) {
        return mappings.findBySupplierIdIn(supplierIds).stream()
                .collect(Collectors.groupingBy(ItemCodeMapping::getSupplierId,
                        Collectors.toMap(ItemCodeMapping::getSupplierCode, ItemCodeMapping::getInternalCode)));
    }

    private void requireSupplier(UUID supplierId) {
        if (partners.findById(supplierId).isEmpty()) {
            throw ApiException.notFound("Fornecedor não encontrado.");
        }
    }

    private static String normalize(String code) {
        return SPACES.matcher(code).replaceAll(" ").strip();
    }

    private static ItemCodeView view(ItemCodeMapping m) {
        return new ItemCodeView(m.getId(), m.getSupplierCode(), m.getInternalCode());
    }
}
