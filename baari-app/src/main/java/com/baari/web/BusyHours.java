package com.baari.web;

import com.baari.analytics.DailyReport.HourCount;
import java.time.DayOfWeek;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.IntStream;

/**
 * The busiest-hours table: a row per weekday, a column per hour from the first to the last hour in
 * which anyone joined. A cell's shade is one of {@value #LEVELS} steps relative to the busiest cell.
 */
record BusyHours(List<Integer> hours, List<Row> rows) {

    static final int LEVELS = 5;

    record Row(String weekday, List<Cell> cells) {}

    /** @param level 0 for nobody, otherwise 1 to {@value BusyHours#LEVELS}; picks the CSS class */
    record Cell(int hour, int patients, int level) {}

    static BusyHours of(List<HourCount> arrivals) {
        if (arrivals.isEmpty()) {
            return new BusyHours(List.of(), List.of());
        }
        int first = arrivals.stream().mapToInt(HourCount::hour).min().orElseThrow();
        int last = arrivals.stream().mapToInt(HourCount::hour).max().orElseThrow();
        int busiest = arrivals.stream().mapToInt(HourCount::patients).max().orElseThrow();
        int[][] counts = new int[8][24];
        arrivals.forEach(a -> counts[a.weekday()][a.hour()] = a.patients());

        List<Row> rows = new ArrayList<>();
        for (DayOfWeek day : DayOfWeek.values()) {
            List<Cell> cells = IntStream.rangeClosed(first, last)
                    .mapToObj(hour -> {
                        int patients = counts[day.getValue()][hour];
                        return new Cell(hour, patients, Math.ceilDiv(patients * LEVELS, busiest));
                    })
                    .toList();
            rows.add(new Row(day.getDisplayName(TextStyle.SHORT, Locale.ENGLISH), cells));
        }
        return new BusyHours(IntStream.rangeClosed(first, last).boxed().toList(), rows);
    }
}
