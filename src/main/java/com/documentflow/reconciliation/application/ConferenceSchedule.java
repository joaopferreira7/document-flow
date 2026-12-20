package com.documentflow.reconciliation.application;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "documentflow.scheduling.enabled", matchIfMissing = true)
class ConferenceSchedule {

    private final DailyConference conference;

    ConferenceSchedule(DailyConference conference) {
        this.conference = conference;
    }

    @Scheduled(cron = "${documentflow.conference.daily-cron:0 0 6 * * *}", zone = "America/Sao_Paulo")
    void run() {
        conference.run();
    }
}
