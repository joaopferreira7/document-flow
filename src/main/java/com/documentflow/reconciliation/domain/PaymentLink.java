package com.documentflow.reconciliation.domain;

import com.documentflow.reconciliation.matching.MatchMethod;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;

/** Quanto de um pagamento quita uma nota. */
@Entity
@Table(name = "payment_link")
public class PaymentLink extends Link {

    @Column(name = "payment_id", nullable = false, updatable = false)
    private UUID paymentId;

    @Column(name = "invoice_id", nullable = false, updatable = false)
    private UUID invoiceId;

    @Column(name = "allocated_amount", nullable = false, precision = 15, scale = 2)
    private BigDecimal allocatedAmount;

    protected PaymentLink() {
    }

    public PaymentLink(UUID organizationId, UUID paymentId, UUID invoiceId, BigDecimal allocatedAmount,
            MatchMethod method) {
        super(organizationId, method);
        this.paymentId = paymentId;
        this.invoiceId = invoiceId;
        this.allocatedAmount = allocatedAmount;
    }

    public void allocate(BigDecimal amount) {
        this.allocatedAmount = amount;
    }

    public UUID getPaymentId() {
        return paymentId;
    }

    public UUID getInvoiceId() {
        return invoiceId;
    }

    public BigDecimal getAllocatedAmount() {
        return allocatedAmount;
    }
}
