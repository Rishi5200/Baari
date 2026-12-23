package com.baari.clinic;

import com.baari.common.InvalidRequestException;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.format.TextStyle;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * When a doctor sees patients in a normal week, in the clinic's time zone (ADR 0020). It only
 * informs wait times: it never opens a day or refuses a patient. Stored as JSON in {@code
 * doctor.hours}.
 *
 * @param sessions sorted by day and start; two sessions of a day never overlap
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record WorkingHours(List<Session> sessions) {

    /** No timetable: the doctor counts as there whenever the queue is open. */
    public static final WorkingHours NONE = new WorkingHours(List.of());

    public record Session(DayOfWeek day, LocalTime start, LocalTime end) {
        public Session {
            Objects.requireNonNull(day, "day");
            Objects.requireNonNull(start, "start");
            Objects.requireNonNull(end, "end");
            if (!start.isBefore(end)) {
                throw new InvalidRequestException(nameOf(day) + ": the end must be after the start.");
            }
        }
    }

    public WorkingHours {
        sessions = sessions.stream()
                .sorted(Comparator.comparing(Session::day).thenComparing(Session::start))
                .toList();
        for (int i = 1; i < sessions.size(); i++) {
            Session before = sessions.get(i - 1);
            Session session = sessions.get(i);
            if (before.day() == session.day() && session.start().isBefore(before.end())) {
                throw new InvalidRequestException(nameOf(session.day()) + ": the two sessions overlap.");
            }
        }
    }

    @JsonIgnore
    public boolean isEmpty() {
        return sessions.isEmpty();
    }

    /** The sessions of one weekday, earliest first. */
    public List<Session> on(DayOfWeek day) {
        return sessions.stream().filter(s -> s.day() == day).toList();
    }

    private static String nameOf(DayOfWeek day) {
        return day.getDisplayName(TextStyle.FULL, Locale.ENGLISH);
    }
}
