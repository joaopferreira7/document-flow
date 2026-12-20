package com.documentflow.processing.relay;

import com.documentflow.processing.store.JobStore;
import com.documentflow.shared.tenant.TenantContext;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Leva os jobs do banco para a fila. Com o broker fora do ar nada se perde: o job continua
 * {@code PENDING} sem despacho e é tentado de novo na próxima volta.
 */
@Service
public class JobRelay {

    private static final int BATCH = 50;

    private final JobStore store;
    private final JobTransport transport;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final Duration redispatchAfter;

    JobRelay(JobStore store, JobTransport transport, TransactionTemplate tx, Clock clock,
            @Value("${documentflow.processing.redispatch-after:5m}") Duration redispatchAfter) {
        this.store = store;
        this.transport = transport;
        this.tx = tx;
        this.clock = clock;
        this.redispatchAfter = redispatchAfter;
    }

    /** @return quantos jobs o broker confirmou */
    public int dispatchDue() {
        // a fila é uma só para todas as organizações; o escopo é aberto antes da transação
        return TenantContext.callAsSystem(() -> tx.execute(status -> {
            Instant now = clock.instant();
            int sent = 0;
            for (UUID jobId : store.lockDue(now, now.minus(redispatchAfter), BATCH)) {
                if (!transport.publish(jobId)) {
                    break;
                }
                store.markDispatched(jobId, now);
                sent++;
            }
            return sent;
        }));
    }
}
