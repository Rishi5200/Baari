package com.baari.web;

import com.baari.clinic.DoctorDetails;
import com.baari.clinic.DoctorView;
import com.baari.clinic.WorkingHours;
import com.baari.common.InvalidRequestException;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The doctor form as the browser sends it: one row per weekday, Monday first, with up to two
 * sessions. Times stay text here, so a wrong one can be shown again as it was typed.
 *
 * <p>Public only because templates call its methods through reflection (SpEL needs public types).
 */
public record DoctorForm(
        @NotBlank @Size(max = 120) String name,
        @Size(max = 40) String roomLabel,
        @Size(max = 7) List<Day> hours) {

    /** Empty text means the doctor has no such session. */
    public record Day(String start1, String end1, String start2, String end2) {
        static final Day OFF = new Day("", "", "", "");
    }

    public DoctorForm {
        List<Day> days = new ArrayList<>(hours == null ? List.of() : hours);
        while (days.size() < 7) {
            days.add(Day.OFF);
        }
        days.replaceAll(d -> d == null ? Day.OFF : d);
        hours = List.copyOf(days);
    }

    static DoctorForm empty() {
        return new DoctorForm("", "", List.of());
    }

    static DoctorForm of(DoctorView doctor) {
        List<Day> days = new ArrayList<>();
        for (DayOfWeek day : DayOfWeek.values()) {
            List<WorkingHours.Session> s = doctor.hours().on(day);
            days.add(new Day(
                    s.size() > 0 ? s.get(0).start().toString() : "",
                    s.size() > 0 ? s.get(0).end().toString() : "",
                    s.size() > 1 ? s.get(1).start().toString() : "",
                    s.size() > 1 ? s.get(1).end().toString() : ""));
        }
        return new DoctorForm(doctor.name(), doctor.roomLabel(), days);
    }

    /** @throws InvalidRequestException if the hours make no sense; the message names the day */
    DoctorDetails toDetails() {
        List<WorkingHours.Session> sessions = new ArrayList<>();
        for (DayOfWeek day : DayOfWeek.values()) {
            Day row = hours.get(day.getValue() - 1);
            addSession(sessions, day, row.start1(), row.end1());
            addSession(sessions, day, row.start2(), row.end2());
        }
        return new DoctorDetails(name, roomLabel, new WorkingHours(sessions));
    }

    private static void addSession(List<WorkingHours.Session> sessions, DayOfWeek day, String start, String end) {
        boolean noStart = start == null || start.isBlank();
        boolean noEnd = end == null || end.isBlank();
        if (noStart && noEnd) {
            return;
        }
        if (noStart || noEnd) {
            throw new InvalidRequestException(dayName(day.getValue() - 1) + ": enter both a start and an end.");
        }
        try {
            sessions.add(new WorkingHours.Session(day, LocalTime.parse(start.trim()), LocalTime.parse(end.trim())));
        } catch (DateTimeParseException e) {
            throw new InvalidRequestException(dayName(day.getValue() - 1) + ": enter times like 09:30.");
        }
    }

    /** @param row 0 = Monday */
    public static String dayName(int row) {
        return DayOfWeek.of(row + 1).getDisplayName(TextStyle.FULL, Locale.ENGLISH);
    }
}
