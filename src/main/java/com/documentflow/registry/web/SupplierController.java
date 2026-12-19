package com.documentflow.registry.web;

import com.documentflow.registry.SupplierService;
import com.documentflow.registry.SupplierView;
import com.documentflow.shared.security.Authz;
import com.documentflow.shared.web.PageResponse;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Só leitura: o fornecedor é criado pela importação das notas. */
@RestController
@RequestMapping("/api/v1/suppliers")
class SupplierController {

    private final SupplierService suppliers;

    SupplierController(SupplierService suppliers) {
        this.suppliers = suppliers;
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
}
