package com.documentflow.document.application;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "documentflow.scheduling.enabled", matchIfMissing = true)
class CleanupSchedule {

    private final OrphanCleanup cleanup;

    CleanupSchedule(OrphanCleanup cleanup) {
        this.cleanup = cleanup;
    }

    @Scheduled(fixedDelayString = "${documentflow.storage.cleanup-interval:1h}")
    void run() {
        cleanup.run();
    }
}
