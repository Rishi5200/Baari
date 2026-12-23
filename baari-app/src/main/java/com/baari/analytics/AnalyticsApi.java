package com.baari.analytics;

import com.baari.clinic.StaffPrincipal;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The figures of the analytics page as JSON (PLAN Appendix A). Clinic admins only. */
@RestController
@RequestMapping("/api/staff/analytics")
class AnalyticsApi {

    private final DailyAnalytics analytics;

    AnalyticsApi(DailyAnalytics analytics) {
        this.analytics = analytics;
    }

    @GetMapping("/daily")
    DailyReport daily(
            StaffPrincipal caller,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return analytics.daily(caller, from, to);
    }
}
