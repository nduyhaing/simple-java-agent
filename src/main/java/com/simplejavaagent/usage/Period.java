package com.simplejavaagent.usage;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * Whole days in the time zone of the person who looks at them.
 *
 * @param to the last day, included
 */
record Period(LocalDate from, LocalDate to, ZoneId zone) {

    private static final int MAX_DAYS = 366;
    private static final int USUAL_DAYS = 30;

    Period {
        if (from.isAfter(to)) {
            throw new IllegalArgumentException("The first day is after the last one");
        }
        if (from.getYear() < 2000 || to.getYear() > 2100) {
            throw new IllegalArgumentException("Choose days between 2000 and 2100");
        }
        if (ChronoUnit.DAYS.between(from, to) >= MAX_DAYS) {
            throw new IllegalArgumentException("Choose at most " + MAX_DAYS + " days");
        }
    }

    /** Without days, it is the last {@value USUAL_DAYS} up to today. */
    static Period of(LocalDate from, LocalDate to, String zone) {
        try {
            ZoneId id = ZoneId.of(zone);
            LocalDate last = to == null ? LocalDate.now(id) : to;
            return new Period(from == null ? last.minusDays(USUAL_DAYS - 1) : from, last, id);
        } catch (DateTimeException e) {
            throw new IllegalArgumentException("Unknown time zone", e);
        }
    }

    List<LocalDate> days() {
        return from.datesUntil(to.plusDays(1)).toList();
    }

    OffsetDateTime start() {
        return startOf(from);
    }

    OffsetDateTime end() {
        return startOf(to.plusDays(1));
    }

    /** Not always midnight, and not always 24 hours after the day before. */
    OffsetDateTime startOf(LocalDate day) {
        return day.atStartOfDay(zone).toOffsetDateTime();
    }
}
