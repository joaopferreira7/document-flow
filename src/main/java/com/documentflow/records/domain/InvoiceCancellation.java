package com.documentflow.records.domain;

import com.documentflow.shared.persistence.TenantEntity;
import com.documentflow.shared.taxid.AccessKey;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Cancelamento de uma chave de acesso. Existe sem a nota, porque pode chegar antes dela. */
@Entity
@Table(name = "invoice_cancellation")
public class InvoiceCancellation extends TenantEntity {

    @Column(name = "access_key", nullable = false, length = 44, updatable = false)
    private String accessKey;

    @Column(name = "document_id", nullable = false, updatable = false)
    private UUID documentId;

    @Column(name = "cancelled_at", nullable = false)
    private Instant cancelledAt;

    @Column(nullable = false, length = 17)
    private String protocol;

    protected InvoiceCancellation() {
    }

    public InvoiceCancellation(UUID organizationId, AccessKey accessKey, UUID documentId, Instant cancelledAt,
            String protocol) {
        super(organizationId);
        this.accessKey = accessKey.value();
        this.documentId = documentId;
        update(cancelledAt, protocol);
    }

    public void update(Instant cancelledAt, String protocol) {
        this.cancelledAt = cancelledAt;
        this.protocol = protocol;
    }

    public String getAccessKey() {
        return accessKey;
    }

    public UUID getDocumentId() {
        return documentId;
    }

    public Instant getCancelledAt() {
        return cancelledAt;
    }

    public String getProtocol() {
        return protocol;
    }
}
