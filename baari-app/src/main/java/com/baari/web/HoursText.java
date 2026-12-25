package com.baari.web;

import com.baari.clinic.WorkingHours;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.stream.Collectors;

/** A doctor's week in short, e.g. "Mon–Fri 09:30–13:30, 17:00–20:00": days in a row with equal hours are joined. */
public final class HoursText {

    private static final DateTimeFormatter CLOCK_TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH);

    private HoursText() {}

    /** Keeps a time in one piece, so that "1:30" and "pm" never end up on two lines of a phone. */
    private static final String NO_BREAK = "\u00a0";

    /** For staff. One line per run of equal days; empty if the doctor has no hours. */
    public static List<String> of(WorkingHours hours) {
        return lines(hours, Locale.ENGLISH, s -> s.start() + "–" + s.end());
    }

    /** For patients: day names in their language and times such as "9:30 am – 1:30 pm". */
    static List<String> forPatients(WorkingHours hours, Locale locale) {
        return lines(hours, locale, HoursText::range);
    }

    static String range(WorkingHours.Session session) {
        return clock(session.start()) + NO_BREAK + "–" + NO_BREAK + clock(session.end());
    }

    /** e.g. "9:30 am"; read the same way in English and Hindi, like the waits. */
    static String clock(LocalTime time) {
        return CLOCK_TIME.format(time).toLowerCase(Locale.ENGLISH).replace(" ", NO_BREAK);
    }

    private static List<String> lines(
            WorkingHours hours, Locale locale, Function<WorkingHours.Session, String> session) {
        List<String> lines = new ArrayList<>();
        DayOfWeek[] week = DayOfWeek.values();
        int from = 0;
        while (from < week.length) {
            String text = hours.on(week[from]).stream().map(session).collect(Collectors.joining(", "));
            int to = from;
            while (to + 1 < week.length
                    && hours.on(week[to + 1]).stream()
                            .map(session)
                            .collect(Collectors.joining(", "))
                            .equals(text)) {
                to++;
            }
            if (!text.isEmpty()) {
                String first = shortName(week[from], locale);
                lines.add((from == to ? first : first + "–" + shortName(week[to], locale)) + " " + text);
            }
            from = to + 1;
        }
        return lines;
    }

    private static String shortName(DayOfWeek day, Locale locale) {
        return day.getDisplayName(TextStyle.SHORT, locale);
    }
}
