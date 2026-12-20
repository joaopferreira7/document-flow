package com.documentflow.reconciliation.web;

import com.documentflow.reconciliation.application.InvoiceItemLinkView;
import com.documentflow.reconciliation.application.InvoiceOrderLinkView;
import com.documentflow.reconciliation.application.LinkService;
import com.documentflow.reconciliation.application.PaymentLinkView;
import com.documentflow.shared.security.Authz;
import com.documentflow.shared.web.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Vínculos entre nota e pedido, item de nota e item de pedido, e pagamento e nota. Criar um par que já
 * existe o confirma como decisão do usuário, por isso responde 200.
 */
@RestController
@RequestMapping("/api/v1/links")
class LinkController {

    record InvoiceOrderRequest(@NotNull UUID invoiceId, @NotNull UUID purchaseOrderId) {
    }

    record InvoiceItemRequest(@NotNull UUID invoiceItemId, @NotNull UUID purchaseOrderItemId) {
    }

    record PaymentRequest(@NotNull UUID paymentId, @NotNull UUID invoiceId,
            @DecimalMin("0.01") @Digits(integer = 13, fraction = 2) BigDecimal allocatedAmount) {
    }

    private final LinkService links;

    LinkController(LinkService links) {
        this.links = links;
    }

    @GetMapping("/invoice-orders")
    @PreAuthorize(Authz.ANY_MEMBER)
    PageResponse<InvoiceOrderLinkView> orderLinks(@RequestParam(required = false) UUID invoiceId,
            @RequestParam(required = false) UUID purchaseOrderId, @PageableDefault(size = 20) Pageable pageable) {
        return links.orderLinks(invoiceId, purchaseOrderId, pageable);
    }

    @PostMapping("/invoice-orders")
    @PreAuthorize(Authz.OPERATOR)
    InvoiceOrderLinkView linkOrder(@Valid @RequestBody InvoiceOrderRequest request) {
        return links.linkOrder(request.invoiceId(), request.purchaseOrderId());
    }

    @DeleteMapping("/invoice-orders/{id}")
    @PreAuthorize(Authz.OPERATOR)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unlinkOrder(@PathVariable UUID id) {
        links.unlinkOrder(id);
    }

    @GetMapping("/invoice-items")
    @PreAuthorize(Authz.ANY_MEMBER)
    PageResponse<InvoiceItemLinkView> itemLinks(@RequestParam(required = false) UUID invoiceId,
            @RequestParam(required = false) UUID purchaseOrderId, @PageableDefault(size = 20) Pageable pageable) {
        return links.itemLinks(invoiceId, purchaseOrderId, pageable);
    }

    @PostMapping("/invoice-items")
    @PreAuthorize(Authz.OPERATOR)
    InvoiceItemLinkView linkItem(@Valid @RequestBody InvoiceItemRequest request) {
        return links.linkItem(request.invoiceItemId(), request.purchaseOrderItemId());
    }

    @DeleteMapping("/invoice-items/{id}")
    @PreAuthorize(Authz.OPERATOR)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unlinkItem(@PathVariable UUID id) {
        links.unlinkItem(id);
    }

    @GetMapping("/payments")
    @PreAuthorize(Authz.ANY_MEMBER)
    PageResponse<PaymentLinkView> paymentLinks(@RequestParam(required = false) UUID paymentId,
            @RequestParam(required = false) UUID invoiceId, @PageableDefault(size = 20) Pageable pageable) {
        return links.paymentLinks(paymentId, invoiceId, pageable);
    }

    @PostMapping("/payments")
    @PreAuthorize(Authz.OPERATOR)
    PaymentLinkView linkPayment(@Valid @RequestBody PaymentRequest request) {
        return links.linkPayment(request.paymentId(), request.invoiceId(), request.allocatedAmount());
    }

    @DeleteMapping("/payments/{id}")
    @PreAuthorize(Authz.OPERATOR)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unlinkPayment(@PathVariable UUID id) {
        links.unlinkPayment(id);
    }
}
