package com.baari.clinic;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Read model of a doctor. {@code roomLabel} and {@code daysOff} may be null. */
public record DoctorView(
        UUID id,
        UUID clinicId,
        String name,
        String roomLabel,
        boolean active,
        WorkingHours hours,
        DoctorProfile profile,
        DaysOff daysOff) {

    /** Far enough to look past a year of days off to the next working day. */
    private static final int LOOK_AHEAD_DAYS = DaysOff.MAX_DAYS + 7;

    public boolean isOffOn(LocalDate date) {
        return daysOff != null && daysOff.covers(date);
    }

    /** The sessions of one date, earliest first: the weekly hours, unless it is a day off. */
    public List<WorkingHours.Session> sessionsOn(LocalDate date) {
        return isOffOn(date) ? List.of() : hours.on(date.getDayOfWeek());
    }

    /** When the next session starts, strictly after {@code now}; empty without a timetable. */
    public Optional<LocalDateTime> nextStart(LocalDateTime now) {
        if (hours.isEmpty()) {
            return Optional.empty();
        }
        return now.toLocalDate()
                .datesUntil(now.toLocalDate().plusDays(LOOK_AHEAD_DAYS))
                .flatMap(date -> sessionsOn(date).stream().map(s -> date.atTime(s.start())))
                .filter(start -> start.isAfter(now))
                .findFirst();
    }
}
