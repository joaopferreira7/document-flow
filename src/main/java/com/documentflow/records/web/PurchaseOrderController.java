package com.documentflow.records.web;

import com.documentflow.records.application.PurchaseOrderDetails;
import com.documentflow.records.application.PurchaseOrderQueries;
import com.documentflow.records.application.PurchaseOrderView;
import com.documentflow.shared.security.Authz;
import com.documentflow.shared.web.PageResponse;
import com.documentflow.shared.web.Period;
import java.time.LocalDate;
import java.util.Locale;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Só leitura: o pedido é criado pela importação do CSV. */
@RestController
@RequestMapping("/api/v1/purchase-orders")
class PurchaseOrderController {

    private final PurchaseOrderQueries orders;

    PurchaseOrderController(PurchaseOrderQueries orders) {
        this.orders = orders;
    }

    /** {@code from} e {@code to} são dias de emissão. */
    @GetMapping
    @PreAuthorize(Authz.ANY_MEMBER)
    PageResponse<PurchaseOrderView> list(
            @RequestParam(required = false) UUID companyId,
            @RequestParam(required = false) UUID supplierId,
            @RequestParam(required = false) String orderNumber,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @PageableDefault(size = 20) Pageable pageable) {
        String number = orderNumber == null || orderNumber.isBlank() ? null
                : orderNumber.strip().toUpperCase(Locale.ROOT);
        return orders.list(new PurchaseOrderQueries.Filter(companyId, supplierId, number, new Period(from, to)),
                pageable);
    }

    @GetMapping("/{id}")
    @PreAuthorize(Authz.ANY_MEMBER)
    PurchaseOrderDetails get(@PathVariable UUID id) {
        return orders.get(id);
    }
}
