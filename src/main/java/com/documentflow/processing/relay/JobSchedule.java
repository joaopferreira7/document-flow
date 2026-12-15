package com.documentflow.processing.relay;

import com.documentflow.processing.worker.JobWorker;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Desligado com {@code documentflow.scheduling.enabled=false} (ver {@code SchedulingConfig}). */
@Component
@ConditionalOnProperty(name = "documentflow.scheduling.enabled", matchIfMissing = true)
class JobSchedule {

    private final JobRelay relay;
    private final JobWorker worker;

    JobSchedule(JobRelay relay, JobWorker worker) {
        this.relay = relay;
        this.worker = worker;
    }

    @Scheduled(fixedDelayString = "${documentflow.processing.poll-interval:2s}")
    void dispatch() {
        relay.dispatchDue();
    }

    @Scheduled(fixedDelayString = "${documentflow.processing.recovery-interval:1m}")
    void recover() {
        worker.recoverStuck();
    }
}
