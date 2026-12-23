package com.baari.web;

import com.baari.analytics.DailyAnalytics;
import com.baari.analytics.DailyReport;
import com.baari.clinic.StaffPrincipal;
import com.baari.common.InvalidRequestException;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** Clinic admin: patients, waits and no-shows per day, and the busiest hours (PLAN §2.2 screen 7). */
@Controller
class AnalyticsPages {

    private final DailyAnalytics analytics;

    AnalyticsPages(DailyAnalytics analytics) {
        this.analytics = analytics;
    }

    @GetMapping("/staff/analytics")
    String view(
            StaffPrincipal caller,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            Model model) {
        DailyReport report;
        try {
            report = analytics.daily(caller, from, to);
        } catch (InvalidRequestException e) {
            // a range typed the wrong way round: say so above the default range
            model.addAttribute("formError", e.getMessage());
            report = analytics.daily(caller, null, null);
        }
        model.addAttribute("report", report);
        model.addAttribute("busyHours", BusyHours.of(report.arrivals()));
        return "staff/analytics";
    }
}
