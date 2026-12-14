package com.documentflow.iam.application;

import com.documentflow.shared.error.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Limite de falhas de login por IP, em memória (ARCHITECTURE, seção 3: uma instância só).
 * O bloqueio por conta fica no próprio usuário. Com uma segunda instância, isso vai para o Redis.
 */
@Component
class LoginAttemptLimiter {

    private final ConcurrentHashMap<String, Window> failures = new ConcurrentHashMap<>();
    private final int maxFailures;
    private final Duration window;
    private final Clock clock;

    LoginAttemptLimiter(@Value("${documentflow.security.login.max-failures-per-ip:30}") int maxFailures,
            @Value("${documentflow.security.login.ip-window:15m}") Duration window, Clock clock) {
        this.maxFailures = maxFailures;
        this.window = window;
        this.clock = clock;
    }

    void check(String ip) {
        Window current = failures.get(ip);
        if (current != null && !current.expired(clock.instant(), window) && current.count() >= maxFailures) {
            throw ApiException.tooManyRequests("Muitas tentativas. Aguarde alguns minutos e tente de novo.");
        }
    }

    void recordFailure(String ip) {
        Instant now = clock.instant();
        failures.compute(ip, (key, w) -> w == null || w.expired(now, window) ? new Window(now, 1) : w.plusOne());
        if (failures.size() > 10_000) {
            failures.values().removeIf(w -> w.expired(now, window));
        }
    }

    private record Window(Instant start, int count) {
        boolean expired(Instant now, Duration length) {
            return !start.plus(length).isAfter(now);
        }

        Window plusOne() {
            return new Window(start, count + 1);
        }
    }
}
