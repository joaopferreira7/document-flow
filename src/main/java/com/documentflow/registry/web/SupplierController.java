package com.documentflow.registry.web;

import com.documentflow.registry.ItemCodeService;
import com.documentflow.registry.ItemCodeView;
import com.documentflow.registry.SupplierService;
import com.documentflow.registry.SupplierView;
import com.documentflow.shared.security.Authz;
import com.documentflow.shared.web.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Fornecedores são só leitura (nascem na importação); o de-para de itens deles é mantido aqui. */
@RestController
@RequestMapping("/api/v1/suppliers")
class SupplierController {

    record ItemCodeRequest(@NotBlank @Size(max = 60) String supplierCode,
            @NotBlank @Size(max = 60) String internalCode) {
    }

    private final SupplierService suppliers;
    private final ItemCodeService itemCodes;

    SupplierController(SupplierService suppliers, ItemCodeService itemCodes) {
        this.suppliers = suppliers;
        this.itemCodes = itemCodes;
    }

    @GetMapping
    @PreAuthorize(Authz.ANY_MEMBER)
    PageResponse<SupplierView> list(@PageableDefault(size = 20) Pageable pageable) {
        return suppliers.list(pageable);
    }

    @GetMapping("/{id}")
    @PreAuthorize(Authz.ANY_MEMBER)
    SupplierView get(@PathVariable UUID id) {
        return suppliers.get(id);
    }

    @GetMapping("/{id}/item-codes")
    @PreAuthorize(Authz.ANY_MEMBER)
    PageResponse<ItemCodeView> itemCodes(@PathVariable UUID id, @PageableDefault(size = 20) Pageable pageable) {
        return itemCodes.list(id, pageable);
    }

    @PutMapping("/{id}/item-codes")
    @PreAuthorize(Authz.MANAGER)
    ItemCodeView saveItemCode(@PathVariable UUID id, @Valid @RequestBody ItemCodeRequest request) {
        return itemCodes.save(id, request.supplierCode(), request.internalCode());
    }

    @DeleteMapping("/{id}/item-codes/{mappingId}")
    @PreAuthorize(Authz.MANAGER)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeItemCode(@PathVariable UUID id, @PathVariable UUID mappingId) {
        itemCodes.remove(id, mappingId);
    }
}
