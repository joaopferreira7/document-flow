package com.documentflow.records.web;

import com.documentflow.records.application.PaymentQueries;
import com.documentflow.records.application.PaymentView;
import com.documentflow.shared.security.Authz;
import com.documentflow.shared.web.PageResponse;
import com.documentflow.shared.web.Period;
import java.time.LocalDate;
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

/** Só leitura: o pagamento é criado pela importação do CSV. */
@RestController
@RequestMapping("/api/v1/payments")
class PaymentController {

    private final PaymentQueries payments;

    PaymentController(PaymentQueries payments) {
        this.payments = payments;
    }

    /** {@code from} e {@code to} são dias de pagamento. */
    @GetMapping
    @PreAuthorize(Authz.ANY_MEMBER)
    PageResponse<PaymentView> list(
            @RequestParam(required = false) UUID companyId,
            @RequestParam(required = false) UUID supplierId,
            @RequestParam(required = false) String externalReference,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @PageableDefault(size = 20) Pageable pageable) {
        String reference = externalReference == null || externalReference.isBlank() ? null : externalReference.strip();
        return payments.list(new PaymentQueries.Filter(companyId, supplierId, reference, new Period(from, to)),
                pageable);
    }

    @GetMapping("/{id}")
    @PreAuthorize(Authz.ANY_MEMBER)
    PaymentView get(@PathVariable UUID id) {
        return payments.get(id);
    }
}
