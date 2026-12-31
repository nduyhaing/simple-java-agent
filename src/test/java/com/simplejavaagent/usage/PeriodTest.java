package com.simplejavaagent.usage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;

import org.junit.jupiter.api.Test;

class PeriodTest {

    private static final LocalDate DAY = LocalDate.of(2026, 3, 29);

    @Test
    void startsAndEndsInTheTimeZoneOfTheReader() {
        Period period = Period.of(DAY, DAY, "Asia/Saigon"); // The old name, which browsers still send.

        assertThat(period.start()).isEqualTo(OffsetDateTime.parse("2026-03-29T00:00+07:00"));
        assertThat(period.end()).isEqualTo(OffsetDateTime.parse("2026-03-30T00:00+07:00"));
        assertThat(period.days()).containsExactly(DAY);
    }

    @Test
    void knowsThatSomeDaysAreShorter() {
        Period period = Period.of(DAY, DAY, "Europe/Zurich");

        assertThat(Duration.between(period.start(), period.end())).hasHours(23);
    }

    @Test
    void isTheLast30DaysByDefault() {
        Period period = Period.of(null, null, "UTC");

        assertThat(period.days()).hasSize(30).last().isEqualTo(LocalDate.now(ZoneId.of("UTC")));
    }

    @Test
    void refusesOddPeriods() {
        assertThat(Period.of(DAY, DAY.plusDays(365), "UTC").days()).hasSize(366);
        assertThatThrownBy(() -> Period.of(DAY, DAY.plusDays(366), "UTC")).hasMessageContaining("at most 366");
        assertThatThrownBy(() -> Period.of(DAY, DAY.minusDays(1), "UTC")).hasMessageContaining("after");
        assertThatThrownBy(() -> Period.of(LocalDate.MIN, DAY, "UTC")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Period.of(DAY, DAY, "Mars/Base")).hasMessage("Unknown time zone");
    }
}
