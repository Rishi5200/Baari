package com.baari.web;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.baari.AbstractIntegrationTest;
import com.baari.clinic.ClinicAdminService;
import com.baari.clinic.ClinicDetails;
import com.baari.clinic.ClinicView;
import com.baari.clinic.DaysOff;
import com.baari.clinic.DoctorAdminService;
import com.baari.clinic.DoctorDetails;
import com.baari.clinic.DoctorProfile;
import com.baari.clinic.NewClinic;
import com.baari.clinic.QrMode;
import com.baari.clinic.QueueAdminService;
import com.baari.clinic.QueueDetails;
import com.baari.clinic.QueueMode;
import com.baari.clinic.StaffPrincipal;
import com.baari.clinic.StaffRole;
import com.baari.clinic.WorkingHours;
import com.baari.common.MutableClock;
import com.baari.queue.Priority;
import com.baari.queue.QueueDayService;
import com.baari.queue.TokenService;
import com.baari.queue.VisitType;
import com.baari.queue.WalkInRequest;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.servlet.MockMvc;

/** The clinic's public page (ADR 0027), on Saturday 14 November 2026 at 10:00 in Kolkata. */
@AutoConfigureMockMvc
class ClinicPageIT extends AbstractIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-11-14T10:00:00+05:30");
    private static final MutableClock CLOCK = MutableClock.at(NOW);
    private static final StaffPrincipal PLATFORM =
            new StaffPrincipal(UUID.randomUUID(), "platform", StaffRole.PLATFORM_ADMIN, null, null);
    private static final WorkingHours SATURDAYS = new WorkingHours(
            List.of(new WorkingHours.Session(DayOfWeek.SATURDAY, LocalTime.of(9, 30), LocalTime.of(13, 30))));
    private static final DoctorProfile PHYSICIAN = new DoctorProfile(
            "General physician", "MBBS", List.of("Fever", "Diabetes"), "Speaks Hindi <b>and</b> English.", 400);

    @TestBean
    Clock clock;

    static Clock clock() {
        return CLOCK;
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    ClinicAdminService clinicAdmin;

    @Autowired
    DoctorAdminService doctorAdmin;

    @Autowired
    QueueAdminService queueAdmin;

    @Autowired
    QueueDayService days;

    @Autowired
    TokenService tokens;

    ClinicView clinic;
    StaffPrincipal admin;
    UUID doctorId;
    UUID queueId;

    @BeforeEach
    void setUp() {
        CLOCK.set(NOW);
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        clinic = clinicAdmin.createClinic(
                PLATFORM,
                new NewClinic("c-" + suffix, "Sharma Clinic", "Asia/Kolkata", "adm-" + suffix, "s3cret-pass"));
        admin = new StaffPrincipal(UUID.randomUUID(), "adm-" + suffix, StaffRole.CLINIC_ADMIN, clinic.id(), null);
        doctorId = doctorAdmin
                .create(admin, new DoctorDetails("Dr. Rajesh Sharma", "Room 1", SATURDAYS, PHYSICIAN, null))
                .id();
        queueId = createQueue("general", "General OPD", QrMode.STATIC);
    }

    private UUID createQueue(String slug, String name, QrMode qr) {
        return queueAdmin
                .create(admin, slug, new QueueDetails(name, QueueMode.SINGLE, qr, "A", Set.of(doctorId)))
                .queue()
                .id();
    }

    private String page() {
        return "/c/" + clinic.slug();
    }

    @Test
    void tellsPatientsWhichDoctorSeesWhatAndWhenWithoutOpeningASession() throws Exception {
        clinicAdmin.updateMyClinic(admin, new ClinicDetails("Sharma Clinic", "Sector 22", "0172 555 0100"));

        mvc.perform(get(page()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Sector 22")))
                .andExpect(content().string(containsString("href=\"tel:01725550100\"")))
                .andExpect(content().string(containsString("General physician")))
                .andExpect(content().string(containsString("<li>Diabetes</li>")))
                .andExpect(content().string(containsString("9:30\u00a0am\u00a0–\u00a01:30\u00a0pm")))
                .andExpect(content().string(containsString("₹400")))
                // what staff typed is text, never markup
                .andExpect(content().string(containsString("&lt;b&gt;and&lt;/b&gt;")))
                .andExpect(content().string(containsString("Not open yet today")))
                .andExpect(header().doesNotExist("Set-Cookie"));
    }

    @Test
    void anOpenQueueShowsTheWaitAndAWayIn() throws Exception {
        days.open(admin, queueId);

        mvc.perform(get(page()))
                .andExpect(content().string(containsString("a few minutes")))
                .andExpect(content().string(containsString("/j/" + clinic.slug() + "/general")));

        days.close(admin, queueId);
        mvc.perform(get(page()))
                .andExpect(content().string(containsString("Closed for today")))
                .andExpect(content().string(not(containsString("/j/" + clinic.slug() + "/general"))));
    }

    @Test
    void aQueueWithAChangingCodeCanOnlyBeJoinedAtTheClinic() throws Exception {
        days.open(admin, createQueue("rotating", "Evening OPD", QrMode.ROTATING));

        mvc.perform(get(page()))
                .andExpect(content().string(containsString("Scan the code on the clinic’s screen")))
                .andExpect(content().string(not(containsString("/rotating"))));
    }

    @Test
    void theJoinPageNamesTheDoctorsSpecialityProblemsAndHours() throws Exception {
        mvc.perform(get("/j/" + clinic.slug() + "/general"))
                .andExpect(content().string(containsString("General physician")))
                .andExpect(content().string(containsString("Fever · Diabetes")))
                .andExpect(content().string(containsString("9:30\u00a0am\u00a0–\u00a01:30\u00a0pm")))
                .andExpect(content().string(containsString("href=\"" + page() + "\"")));
    }

    @Test
    void aDoctorOnLeaveIsShownAsAwayWithTheDayTheyAreBack() throws Exception {
        LocalDate today = LocalDate.of(2026, 11, 14);
        doctorAdmin.update(
                admin,
                doctorId,
                new DoctorDetails(
                        "Dr. Rajesh Sharma", "Room 1", SATURDAYS, PHYSICIAN, new DaysOff(today, today.plusDays(2))));

        mvc.perform(get(page()))
                .andExpect(content().string(containsString("14 Nov – 16 Nov")))
                .andExpect(content().string(containsString("Sat 21 Nov, 9:30\u00a0am")));
        mvc.perform(get(page() + "?lang=hi"))
                .andExpect(content().string(containsString("छुट्टी पर")))
                .andExpect(content().string(containsString("टोकन")));
    }

    @Test
    void inactiveDoctorsQueuesTurnedOffAndOtherClinicsAreNotShown() throws Exception {
        UUID other = doctorAdmin
                .create(admin, new DoctorDetails("Dr. Retired", null))
                .id();
        doctorAdmin.setActive(admin, other, false);
        queueAdmin.setActive(admin, queueId, false);

        mvc.perform(get(page()))
                .andExpect(content().string(containsString("Dr. Rajesh Sharma")))
                .andExpect(content().string(not(containsString("Dr. Retired"))))
                .andExpect(content().string(not(containsString("General OPD"))));
        mvc.perform(get("/c/no-such-clinic")).andExpect(status().isNotFound());
    }

    @Test
    void theSlipHasTheNumberAndACodeButNoPatientName() throws Exception {
        days.open(admin, queueId);
        String code = tokens.issueWalkIn(
                        admin,
                        queueId,
                        new WalkInRequest("Ramesh Kumar", null, VisitType.NEW, Priority.NORMAL, UUID.randomUUID()))
                .publicCode();

        mvc.perform(get("/t/" + code + "/slip"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Sharma Clinic")))
                .andExpect(content().string(containsString("A-001")))
                .andExpect(content().string(containsString("<svg")))
                .andExpect(content().string(not(containsString("Ramesh"))))
                .andExpect(header().string("Referrer-Policy", "no-referrer"));
        mvc.perform(get("/t/" + "x".repeat(22) + "/slip")).andExpect(status().isNotFound());
    }
}
