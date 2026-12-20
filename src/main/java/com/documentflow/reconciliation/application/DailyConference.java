package com.documentflow.reconciliation.application;

import com.documentflow.reconciliation.domain.ReconciliationRun;
import com.documentflow.records.RecordsLookup;
import com.documentflow.shared.tenant.TenantContext;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Pede a conferência de cada organização que tem registros: é ela que faz aparecer o que depende de
 * prazo, mesmo que nada tenha sido enviado.
 */
@Component
public class DailyConference {

    private static final Logger log = LoggerFactory.getLogger(DailyConference.class);

    private final RecordsLookup records;
    private final ConferenceRequests requests;
    private final TransactionTemplate tx;

    DailyConference(RecordsLookup records, ConferenceRequests requests, TransactionTemplate tx) {
        this.records = records;
        this.requests = requests;
        this.tx = tx;
    }

    public void run() {
        Set<UUID> organizations = TenantContext.callAsSystem(records::organizationsWithRecords);
        for (UUID organizationId : organizations) {
            try {
                TenantContext.callAs(organizationId, () -> tx.execute(
                        status -> requests.request(ReconciliationRun.Trigger.SCHEDULED)));
            } catch (RuntimeException e) {
                // uma organização com problema não impede as outras
                log.error("Não foi possível pedir a conferência diária da organização {}", organizationId, e);
            }
        }
    }
}
