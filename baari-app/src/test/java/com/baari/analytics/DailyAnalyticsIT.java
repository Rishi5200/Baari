package com.baari.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.baari.AbstractIntegrationTest;
import com.baari.analytics.DailyReport.Day;
import com.baari.analytics.DailyReport.Figures;
import com.baari.analytics.DailyReport.HourCount;
import com.baari.clinic.ClinicAdminService;
import com.baari.clinic.DoctorAdminService;
import com.baari.clinic.DoctorDetails;
import com.baari.clinic.NewClinic;
import com.baari.clinic.QrMode;
import com.baari.clinic.QueueAdminService;
import com.baari.clinic.QueueDetails;
import com.baari.clinic.QueueMode;
import com.baari.clinic.StaffPrincipal;
import com.baari.clinic.StaffRole;
import com.baari.common.ForbiddenException;
import com.baari.common.InvalidRequestException;
import com.baari.common.MutableClock;
import com.baari.eta.AccuracyReport;
import com.baari.eta.EtaDisplay;
import com.baari.identity.internal.StaffUserDetails;
import com.baari.queue.Priority;
import com.baari.queue.QueueDayService;
import com.baari.queue.TokenActionService;
import com.baari.queue.TokenService;
import com.baari.queue.VisitType;
import com.baari.queue.WalkInRequest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** The analytics figures against Postgres, and who may see them. */
@AutoConfigureMockMvc
class DailyAnalyticsIT extends AbstractIntegrationTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
    private static final Instant NOW = Instant.parse("2026-11-20T06:00:00Z"); // Friday 11:30 in India
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 20);
    private static final MutableClock CLOCK = MutableClock.at(NOW);
    private static final StaffPrincipal PLATFORM =
            new StaffPrincipal(UUID.randomUUID(), "platform", StaffRole.PLATFORM_ADMIN, null, null);

    @TestBean
    Clock clock;

    static Clock clock() {
        return CLOCK;
    }

    @Autowired
    DailyAnalytics analytics;

    @Autowired
    AccuracyReport accuracy;

    @Autowired
    QueueDayService days;

    @Autowired
    TokenService tokens;

    @Autowired
    TokenActionService actions;

    @Autowired
    ClinicAdminService clinicAdmin;

    @Autowired
    DoctorAdminService doctorAdmin;

    @Autowired
    QueueAdminService queueAdmin;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    MockMvc mvc;

    record Clinic(StaffPrincipal admin, UUID doctorId, UUID queueId) {}

    Clinic clinic;

    @BeforeEach
    void setUp() {
        CLOCK.set(NOW);
        clinic = newClinic();
    }

    private Clinic newClinic() {
        String slug = "an-" + UUID.randomUUID().toString().substring(0, 8);
        UUID clinicId = clinicAdmin
                .createClinic(PLATFORM, new NewClinic(slug, "Clinic", "Asia/Kolkata", "adm-" + slug, "s3cret-pass"))
                .id();
        StaffPrincipal admin = new StaffPrincipal(UUID.randomUUID(), "admin", StaffRole.CLINIC_ADMIN, clinicId, null);
        UUID doctorId =
                doctorAdmin.create(admin, new DoctorDetails("Dr. A", null)).id();
        UUID queueId = queueAdmin
                .create(admin, "dr", new QueueDetails("Dr", QueueMode.SINGLE, QrMode.STATIC, "A", Set.of(doctorId)))
                .queue()
                .id();
        return new Clinic(admin, doctorId, queueId);
    }

    private static RequestPostProcessor as(StaffPrincipal p) {
        return user(new StaffUserDetails(p, null, true, false));
    }

    private static OffsetDateTime odt(Instant i) {
        return OffsetDateTime.ofInstant(i, ZoneOffset.UTC);
    }

    private static Instant at(LocalDate date, int hour, int minute) {
        return date.atTime(hour, minute).atZone(ZONE).toInstant();
    }

    private UUID closedDay(Clinic c, LocalDate date) {
        UUID day = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO queue_day (id, queue_id, clinic_id, service_date, status, last_number, opened_at, closed_at)
                        VALUES (?, ?, ?, ?, 'CLOSED', 99, ?, ?)
                        """)
                .params(day, c.queueId(), c.admin().clinicId(), date, odt(at(date, 9, 0)), odt(at(date, 18, 0)))
                .update();
        return day;
    }

    /** A token that waited {@code waitMinutes} and was seen, or was never seen if that is null. */
    private UUID token(Clinic c, UUID day, int number, String status, Instant joined, Integer waitMinutes) {
        UUID id = UUID.randomUUID();
        Instant started = waitMinutes == null ? null : joined.plus(Duration.ofMinutes(waitMinutes));
        jdbc.sql("""
                        INSERT INTO token (id, queue_day_id, clinic_id, number, sort_key, public_code, visit_type, priority,
                                           status, source, joined_at, consult_started_at, completed_at)
                        VALUES (:id, :day, :clinic, :number, :number, :code, 'NEW', 'NORMAL', :status, 'QR', :joined,
                                CAST(:started AS timestamptz), CAST(:completed AS timestamptz))
                        """)
                .param("id", id)
                .param("day", day)
                .param("clinic", c.admin().clinicId())
                .param("number", number)
                .param("code", id.toString().replace("-", "").substring(0, 22))
                .param("status", status)
                .param("joined", odt(joined))
                .param("started", started == null ? null : odt(started))
                .param("completed", started == null ? null : odt(started.plusSeconds(300)))
                .update();
        return id;
    }

    private void joinEstimate(Clinic c, UUID tokenId, int predictedS, int minS, int maxS, int actualS) {
        jdbc.sql("""
                        INSERT INTO eta_prediction (id, token_id, clinic_id, predicted_at, trigger, position,
                                                    predicted_wait_s, range_min_s, range_max_s, estimator, actual_wait_s,
                                                    in_shown_range)
                        VALUES (?, ?, ?, ?, 'JOIN', 1, ?, ?, ?, 'DEFAULT', ?, ?)
                        """)
                .params(
                        UUID.randomUUID(),
                        tokenId,
                        c.admin().clinicId(),
                        odt(NOW),
                        predictedS,
                        minS,
                        maxS,
                        actualS,
                        EtaDisplay.of(minS, maxS).holds(actualS))
                .update();
    }

    @Test
    void figuresPerDayAndOverAllDays() {
        LocalDate monday = LocalDate.of(2026, 11, 16);
        LocalDate tuesday = monday.plusDays(1);
        UUID first = closedDay(clinic, monday);
        UUID a = token(clinic, first, 1, "COMPLETED", at(monday, 9, 5), 10);
        UUID b = token(clinic, first, 2, "COMPLETED", at(monday, 9, 10), 20);
        token(clinic, first, 3, "COMPLETED", at(monday, 10, 0), 30);
        token(clinic, first, 4, "NO_SHOW", at(monday, 10, 5), null);
        token(clinic, first, 5, "CANCELLED", at(monday, 10, 6), null);
        joinEstimate(clinic, a, 900, 600, 1200, 600); // 5 min off, inside
        joinEstimate(clinic, b, 600, 300, 900, 1200); // 10 min off, outside
        UUID second = closedDay(clinic, tuesday);
        token(clinic, second, 1, "COMPLETED", at(tuesday, 9, 0), 100);

        DailyReport report = analytics.daily(clinic.admin(), monday, tuesday);

        assertThat(report.days()).extracting(Day::date).containsExactly(tuesday, monday);
        Figures m = report.days().get(1).figures();
        assertThat(m.joined()).isEqualTo(5);
        assertThat(m.served()).isEqualTo(3);
        assertThat(m.medianWaitMinutes()).isEqualTo(20);
        assertThat(m.p90WaitMinutes()).isCloseTo(28, within(1e-6));
        assertThat(m.noShowRate()).isEqualTo(0.25); // the cancelled patient was never called
        assertThat(m.etaErrorMinutes()).isEqualTo(7.5);
        assertThat(m.etaInRange()).isEqualTo(0.5);

        Figures t = report.days().get(0).figures();
        assertThat(t.noShowRate()).isZero();
        assertThat(t.etaErrorMinutes()).isNull();

        assertThat(report.total().served()).isEqualTo(4);
        assertThat(report.total().medianWaitMinutes()).isEqualTo(25); // of 10, 20, 30, 100
        assertThat(report.arrivals())
                .containsExactly(new HourCount(1, 9, 2), new HourCount(1, 10, 3), new HourCount(2, 9, 1));
    }

    @Test
    void aNoShowStillCountsAfterTheDayIsClosed() {
        StaffPrincipal admin = clinic.admin();
        days.open(admin, clinic.queueId());
        for (int i = 0; i < 2; i++) {
            tokens.issueWalkIn(
                    admin,
                    clinic.queueId(),
                    new WalkInRequest("P" + i, null, VisitType.NEW, Priority.NORMAL, UUID.randomUUID()));
        }
        var absent = actions.callNext(admin, clinic.queueId(), null);
        actions.noShow(admin, absent.id(), true);
        var present = actions.callNext(admin, clinic.queueId(), null);
        actions.start(admin, present.id());
        actions.complete(admin, present.id());
        assertThat(analytics.daily(admin, null, null).total().noShowRate()).isEqualTo(0.5);

        days.close(admin, clinic.queueId());

        assertThat(analytics.daily(admin, null, null).total().noShowRate()).isEqualTo(0.5);
        assertThat(accuracy.view(admin).noShowRate()).isEqualTo(0.5);
    }

    @Test
    void aClinicWithoutHistoryGetsZerosAndNoDays() {
        DailyReport report = analytics.daily(clinic.admin(), null, null);

        assertThat(report.from()).isEqualTo(TODAY.minusDays(13));
        assertThat(report.to()).isEqualTo(TODAY);
        assertThat(report.days()).isEmpty();
        assertThat(report.arrivals()).isEmpty();
        assertThat(report.total()).isEqualTo(new Figures(0, 0, null, null, null, null, null));
    }

    @Test
    void todayIsTheClinicsDateNotUtc() {
        CLOCK.set(Instant.parse("2026-11-20T19:00:00Z")); // already 00:30 on the 21st in India
        assertThat(analytics.daily(clinic.admin(), null, null).to()).isEqualTo(TODAY.plusDays(1));
    }

    @Test
    void anotherClinicsPatientsAreNotCounted() {
        UUID day = closedDay(clinic, TODAY.minusDays(1));
        token(clinic, day, 1, "COMPLETED", at(TODAY.minusDays(1), 9, 0), 10);

        DailyReport other = analytics.daily(newClinic().admin(), null, null);

        assertThat(other.days()).isEmpty();
        assertThat(other.total().joined()).isZero();
    }

    @Test
    void badRangesAreRefused() {
        assertThatThrownBy(() -> analytics.daily(clinic.admin(), TODAY, TODAY.minusDays(1)))
                .isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> analytics.daily(clinic.admin(), TODAY.minusDays(92), TODAY))
                .isInstanceOf(InvalidRequestException.class);
        assertThat(analytics.daily(clinic.admin(), TODAY.minusDays(91), TODAY).days())
                .isEmpty();
    }

    @Test
    void onlyTheClinicAdminMaySeeIt() throws Exception {
        UUID clinicId = clinic.admin().clinicId();
        for (StaffPrincipal p : new StaffPrincipal[] {
            new StaffPrincipal(UUID.randomUUID(), "rec", StaffRole.RECEPTIONIST, clinicId, null),
            new StaffPrincipal(UUID.randomUUID(), "doc", StaffRole.DOCTOR, clinicId, clinic.doctorId()),
            PLATFORM
        }) {
            assertThatThrownBy(() -> analytics.daily(p, null, null)).isInstanceOf(ForbiddenException.class);
            mvc.perform(get("/api/staff/analytics/daily").with(as(p))).andExpect(status().isForbidden());
            mvc.perform(get("/staff/analytics").with(as(p))).andExpect(status().isForbidden());
        }
        mvc.perform(get("/api/staff/analytics/daily")).andExpect(status().isUnauthorized());
    }

    @Test
    void theApiAnswersInJson() throws Exception {
        UUID day = closedDay(clinic, TODAY.minusDays(1));
        token(clinic, day, 1, "COMPLETED", at(TODAY.minusDays(1), 9, 0), 10);

        mvc.perform(get("/api/staff/analytics/daily?from=2026-11-19&to=2026-11-20")
                        .with(as(clinic.admin())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.from").value("2026-11-19"))
                .andExpect(jsonPath("$.days[0].date").value("2026-11-19"))
                .andExpect(jsonPath("$.days[0].figures.medianWaitMinutes").value(10.0))
                .andExpect(jsonPath("$.arrivals[0].weekday").value(4));
        mvc.perform(get("/api/staff/analytics/daily?from=yesterday").with(as(clinic.admin())))
                .andExpect(status().isBadRequest());
    }

    @Test
    void thePageShowsTheFiguresAndExplainsABadRange() throws Exception {
        mvc.perform(get("/staff/analytics").with(as(clinic.admin())))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("No queue was open on these days.")));

        UUID day = closedDay(clinic, TODAY.minusDays(1));
        token(clinic, day, 1, "COMPLETED", at(TODAY.minusDays(1), 9, 0), 10);
        // the admin pages are in English, also for someone who once opened a patient page in Hindi
        mvc.perform(get("/staff/analytics")
                        .cookie(new jakarta.servlet.http.Cookie("baari-lang", "hi"))
                        .with(as(clinic.admin())))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Busiest hours")))
                .andExpect(content().string(containsString("class=\"heat-5\"")))
                .andExpect(content().string(containsString("Thu 19 Nov 2026")));

        mvc.perform(get("/staff/analytics?from=2026-11-20&to=2026-11-01").with(as(clinic.admin())))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("must not be after")));
    }
}
