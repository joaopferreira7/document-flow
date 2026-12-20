package com.documentflow.ingestion.parser.pdf;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;

class TimeLimitTest {

    private final TimeLimit limit = new TimeLimit(1);

    @Test
    void givesTheResultOfATaskThatFinishes() throws Exception {
        assertThat(limit.call(() -> "pronto", Duration.ofSeconds(10))).isEqualTo("pronto");
    }

    /**
     * Uma leitura travada que ignora a interrupção: quem chamou segue em frente, e a thread presa continua
     * contando no limite, para que travamentos não se acumulem sem fim.
     */
    @Test
    void aTaskThatIgnoresInterruptionDoesNotHoldTheCallerAndKeepsItsSlot() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        try {
            assertThatThrownBy(() -> limit.call(() -> {
                while (release.getCount() > 0) {
                    Thread.onSpinWait();
                }
                return null;
            }, Duration.ofMillis(50))).isInstanceOf(TimeoutException.class);

            assertThatThrownBy(() -> limit.call(() -> "outra", Duration.ofSeconds(1)))
                    .isInstanceOf(RejectedExecutionException.class);
        } finally {
            release.countDown();
        }
    }
}
