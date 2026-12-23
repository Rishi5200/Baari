package com.baari.web;

import com.baari.clinic.WorkingHours;
import java.time.DayOfWeek;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/** A doctor's week in short, e.g. "Mon–Fri 09:30–13:30, 17:00–20:00": days in a row with equal hours are joined. */
public final class HoursText {

    private HoursText() {}

    /** One line per run of equal days; empty if the doctor has no hours. */
    public static List<String> of(WorkingHours hours) {
        List<String> lines = new ArrayList<>();
        DayOfWeek[] week = DayOfWeek.values();
        int from = 0;
        while (from < week.length) {
            String text = times(hours, week[from]);
            int to = from;
            while (to + 1 < week.length && times(hours, week[to + 1]).equals(text)) {
                to++;
            }
            if (!text.isEmpty()) {
                String days = from == to ? shortName(week[from]) : shortName(week[from]) + "–" + shortName(week[to]);
                lines.add(days + " " + text);
            }
            from = to + 1;
        }
        return lines;
    }

    private static String times(WorkingHours hours, DayOfWeek day) {
        return hours.on(day).stream().map(s -> s.start() + "–" + s.end()).collect(Collectors.joining(", "));
    }

    private static String shortName(DayOfWeek day) {
        return day.getDisplayName(TextStyle.SHORT, Locale.ENGLISH);
    }
}
