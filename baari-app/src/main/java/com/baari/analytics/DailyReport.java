package com.baari.analytics;

import java.time.LocalDate;
import java.util.List;

/**
 * What the clinic admin's analytics page shows (PLAN §2.2 screen 7). Counts and times only, never
 * patient details.
 *
 * @param from first day, inclusive
 * @param to last day, inclusive
 * @param total the same figures over all the days together (medians are computed from every wait,
 *     not averaged from the daily medians)
 * @param days only the days on which a queue was opened, newest first
 * @param arrivals how many patients joined, by weekday and hour in the clinic's time zone; only
 *     combinations with at least one patient
 */
public record DailyReport(LocalDate from, LocalDate to, Figures total, List<Day> days, List<HourCount> arrivals) {

    public DailyReport {
        days = List.copyOf(days);
        arrivals = List.copyOf(arrivals);
    }

    public record Day(LocalDate date, Figures figures) {}

    /**
     * @param joined every token issued, whatever became of it
     * @param served finished consultations
     * @param medianWaitMinutes from joining to going in to the doctor; null if nobody went in
     * @param p90WaitMinutes nine in ten patients waited no longer than this; null if nobody went in
     * @param noShowRate patients who did not come when called, as a share of those who came or should
     *     have; null if nobody was called
     * @param etaErrorMinutes mean gap between the wait estimated on joining and the real one; null if
     *     there is no estimate to compare
     * @param etaInRange share of real waits inside the range estimated on joining; null likewise
     */
    public record Figures(
            int joined,
            int served,
            Double medianWaitMinutes,
            Double p90WaitMinutes,
            Double noShowRate,
            Double etaErrorMinutes,
            Double etaInRange) {}

    /** @param weekday 1 = Monday to 7 = Sunday */
    public record HourCount(int weekday, int hour, int patients) {}
}
