package com.documentflow.processing.worker;

import com.documentflow.processing.store.JobStore;
import com.documentflow.shared.tenant.TenantContext;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import org.springframework.stereotype.Component;

/** Tamanho da fila por estado e há quanto tempo o job pendente mais antigo espera. */
@Component
class JobMetrics implements MeterBinder {

    private final JobStore store;
    private final Clock clock;

    JobMetrics(JobStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        for (String status : List.of("PENDING", "RUNNING", "SUCCEEDED", "FAILED", "DEAD")) {
            Gauge.builder("documentflow.jobs", store, s -> TenantContext.callAsSystem(() -> s.count(status)))
                    .tag("status", status)
                    .register(registry);
        }
        Gauge.builder("documentflow.jobs.oldest.pending.age", store, this::oldestPendingSeconds)
                .baseUnit("seconds")
                .register(registry);
    }

    private double oldestPendingSeconds(JobStore jobs) {
        return TenantContext.callAsSystem(jobs::oldestPending).map(since -> Duration.between(since, clock.instant()).toSeconds()).orElse(0L);
    }
}
