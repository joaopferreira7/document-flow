package com.documentflow.shared.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.documentflow.shared.error.ApiException;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class PeriodTest {

    private static final LocalDate DAY = LocalDate.of(2026, 9, 10);

    @Test
    void coversWholeDaysInBrasiliaTime() {
        var period = new Period(DAY, DAY);

        assertThat(period.start()).isEqualTo("2026-09-10T03:00:00Z");
        assertThat(period.end()).isEqualTo("2026-09-11T03:00:00Z");
    }

    @Test
    void eachEndIsOptional() {
        assertThat(new Period(null, DAY).start()).isNull();
        assertThat(new Period(DAY, null).end()).isNull();
    }

    @Test
    void refusesInvertedAndAbsurdDates() {
        assertThatThrownBy(() -> new Period(DAY, DAY.minusDays(1))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> new Period(LocalDate.MIN, null)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> new Period(null, LocalDate.MAX)).isInstanceOf(ApiException.class);
    }
}
