package com.baari.clinic;

import com.baari.common.InvalidRequestException;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Days a doctor does not come although their weekly hours say so: a holiday, a conference (ADR
 * 0027). Dates are in the clinic's time zone.
 *
 * @param from first day away
 * @param until last day away, included
 */
public record DaysOff(LocalDate from, LocalDate until) {

    /** A longer range is almost always a mistyped year. */
    static final int MAX_DAYS = 366;

    public DaysOff {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(until, "until");
        if (until.isBefore(from)) {
            throw new InvalidRequestException("The last day off can't be before the first.");
        }
        if (until.isAfter(from.plusDays(MAX_DAYS))) {
            throw new InvalidRequestException("Days off can cover one year at most.");
        }
    }

    public boolean covers(LocalDate date) {
        return !date.isBefore(from) && !date.isAfter(until);
    }
}
