package com.baari.eta;

import com.baari.clinic.DoctorView;
import com.baari.clinic.WorkingHours;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Objects;

/**
 * Whether a doctor with nobody in the room can take the next patient (ADR 0020). Pure: worked out
 * from their weekly hours and from what they did last, because doctors start early and run over.
 *
 * @param from when they come; set only for {@code COMING}
 */
public record DoctorPresence(Status status, Instant from) {

    public enum Status {
        HERE,
        /** Not here yet; the next session of today starts at {@code from}. */
        COMING,
        /** No more sessions today. */
        AWAY
    }

    /** After a call or a consultation start, a doctor counts as here for this long whatever the hours say. */
    static final Duration STILL_WORKING = Duration.ofMinutes(30);

    public static final DoctorPresence HERE = new DoctorPresence(Status.HERE, null);
    public static final DoctorPresence AWAY = new DoctorPresence(Status.AWAY, null);

    public DoctorPresence {
        Objects.requireNonNull(status, "status");
        if ((status == Status.COMING) != (from != null)) {
            throw new IllegalArgumentException("from goes with COMING only");
        }
    }

    public static DoctorPresence coming(Instant from) {
        return new DoctorPresence(Status.COMING, from);
    }

    /** Like {@link #of(WorkingHours, Instant, Instant, ZoneId)}, but on a day off only being seen at work counts. */
    public static DoctorPresence of(DoctorView doctor, Instant lastActive, Instant now, ZoneId zone) {
        if (doctor.isOffOn(now.atZone(zone).toLocalDate())) {
            return stillWorking(lastActive, now) ? HERE : AWAY;
        }
        return of(doctor.hours(), lastActive, now, zone);
    }

    /**
     * @param lastActive the doctor's latest call or consultation start today; null if none
     * @param zone the clinic's time zone, which the hours are in
     */
    public static DoctorPresence of(WorkingHours hours, Instant lastActive, Instant now, ZoneId zone) {
        if (hours.isEmpty()) {
            return HERE;
        }
        if (stillWorking(lastActive, now)) {
            return HERE;
        }
        var local = now.atZone(zone);
        for (WorkingHours.Session session : hours.on(local.getDayOfWeek())) {
            if (local.toLocalTime().isBefore(session.start())) {
                return coming(
                        local.toLocalDate().atTime(session.start()).atZone(zone).toInstant());
            }
            if (local.toLocalTime().isBefore(session.end())) {
                return HERE;
            }
        }
        return AWAY;
    }

    private static boolean stillWorking(Instant lastActive, Instant now) {
        return lastActive != null && Duration.between(lastActive, now).compareTo(STILL_WORKING) <= 0;
    }
}
