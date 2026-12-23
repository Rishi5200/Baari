package com.baari.analytics;

import com.baari.analytics.DailyReport.Day;
import com.baari.analytics.DailyReport.Figures;
import com.baari.analytics.DailyReport.HourCount;
import com.baari.clinic.ClinicAdminService;
import com.baari.clinic.StaffPrincipal;
import com.baari.clinic.StaffRole;
import com.baari.common.ForbiddenException;
import com.baari.common.InvalidRequestException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Daily figures of a clinic for its admin. Computed from the tokens on each request instead of kept
 * in an aggregate table: a clinic has a few hundred tokens a day and the range is capped (ADR 0018).
 */
@Service
public class DailyAnalytics {

    /** Days shown when no range is given, today included. */
    static final int DEFAULT_DAYS = 14;

    static final int MAX_DAYS = 92;

    /**
     * Closing the day turns NO_SHOW tokens into EXPIRED ones, so on past days the no-show is only
     * visible in the event log. A patient who was recalled and then seen is not a no-show.
     */
    private static final String FIGURES_SQL = """
            WITH visit AS (
              SELECT d.service_date, t.status,
                     EXTRACT(EPOCH FROM (t.consult_started_at - t.joined_at)) / 60.0 AS wait_min,
                     t.consult_started_at IS NOT NULL AS seen,
                     (t.status = 'NO_SHOW' OR (t.status = 'EXPIRED' AND EXISTS (
                        SELECT 1 FROM token_event e WHERE e.token_id = t.id AND e.type = 'NO_SHOW'))) AS no_show,
                     abs(p.predicted_wait_s - p.actual_wait_s) / 60.0 AS eta_error_min,
                     CASE WHEN p.actual_wait_s BETWEEN p.range_min_s AND p.range_max_s THEN 1.0
                          WHEN p.actual_wait_s IS NOT NULL THEN 0.0 END AS eta_hit
                FROM queue_day d
                LEFT JOIN token t ON t.queue_day_id = d.id
                LEFT JOIN eta_prediction p ON p.token_id = t.id AND p.trigger = 'JOIN'
               WHERE d.clinic_id = :clinicId AND d.service_date BETWEEN :from AND :to
            )
            SELECT service_date,
                   count(status) AS joined,
                   count(*) FILTER (WHERE status = 'COMPLETED') AS served,
                   percentile_cont(0.5) WITHIN GROUP (ORDER BY wait_min) AS median_wait,
                   percentile_cont(0.9) WITHIN GROUP (ORDER BY wait_min) AS p90_wait,
                   count(*) FILTER (WHERE no_show)::float8
                     / nullif(count(*) FILTER (WHERE no_show OR seen), 0) AS no_show_rate,
                   avg(eta_error_min) AS eta_error,
                   avg(eta_hit) AS eta_in_range
              FROM visit
             GROUP BY GROUPING SETS ((service_date), ())
             ORDER BY service_date DESC NULLS LAST
            """;

    private final JdbcClient jdbc;
    private final ClinicAdminService clinics;
    private final Clock clock;

    DailyAnalytics(JdbcClient jdbc, ClinicAdminService clinics, Clock clock) {
        this.jdbc = jdbc;
        this.clinics = clinics;
        this.clock = clock;
    }

    /**
     * The caller's clinic from {@code from} to {@code to}, both inclusive.
     *
     * @param to null for today in the clinic's time zone
     * @param from null for {@value #DEFAULT_DAYS} days ending at {@code to}
     */
    @Transactional(readOnly = true)
    public DailyReport daily(StaffPrincipal caller, LocalDate from, LocalDate to) {
        if (caller.role() != StaffRole.CLINIC_ADMIN || caller.clinicId() == null) {
            throw new ForbiddenException();
        }
        ZoneId zone = clinics.myClinic(caller).timezone();
        LocalDate last = to != null ? to : LocalDate.ofInstant(clock.instant(), zone);
        LocalDate first = from != null ? from : last.minusDays(DEFAULT_DAYS - 1);
        if (first.isAfter(last)) {
            throw new InvalidRequestException("The first day must not be after the last day.");
        }
        if (ChronoUnit.DAYS.between(first, last) >= MAX_DAYS) {
            throw new InvalidRequestException("Please choose at most " + MAX_DAYS + " days.");
        }

        List<Day> days = new ArrayList<>();
        Figures[] total = new Figures[1];
        jdbc.sql(FIGURES_SQL)
                .param("clinicId", caller.clinicId())
                .param("from", first)
                .param("to", last)
                .query((ResultSet rs) -> {
                    LocalDate date = rs.getObject("service_date", LocalDate.class);
                    if (date == null) {
                        total[0] = figures(rs); // the () grouping set: always exactly one row
                    } else {
                        days.add(new Day(date, figures(rs)));
                    }
                });
        return new DailyReport(first, last, total[0], days, arrivals(caller.clinicId(), first, last, zone));
    }

    private List<HourCount> arrivals(UUID clinicId, LocalDate from, LocalDate to, ZoneId zone) {
        return jdbc.sql("""
                        SELECT EXTRACT(ISODOW FROM t.joined_at AT TIME ZONE :zone)::int AS weekday,
                               EXTRACT(HOUR FROM t.joined_at AT TIME ZONE :zone)::int AS hour,
                               count(*) AS patients
                          FROM queue_day d
                          JOIN token t ON t.queue_day_id = d.id
                         WHERE d.clinic_id = :clinicId AND d.service_date BETWEEN :from AND :to
                         GROUP BY 1, 2
                         ORDER BY 1, 2
                        """)
                .param("zone", zone.getId())
                .param("clinicId", clinicId)
                .param("from", from)
                .param("to", to)
                .query((rs, n) -> new HourCount(rs.getInt("weekday"), rs.getInt("hour"), rs.getInt("patients")))
                .list();
    }

    private static Figures figures(ResultSet rs) throws SQLException {
        return new Figures(
                rs.getInt("joined"),
                rs.getInt("served"),
                number(rs, "median_wait"),
                number(rs, "p90_wait"),
                number(rs, "no_show_rate"),
                number(rs, "eta_error"),
                number(rs, "eta_in_range"));
    }

    private static Double number(ResultSet rs, String column) throws SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : value;
    }
}
