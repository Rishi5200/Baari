package com.baari.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.baari.AbstractIntegrationTest;
import com.baari.clinic.ClinicAdminService;
import com.baari.clinic.ClinicView;
import com.baari.clinic.DaysOff;
import com.baari.clinic.DoctorAdminService;
import com.baari.clinic.DoctorDetails;
import com.baari.clinic.DoctorView;
import com.baari.clinic.NewClinic;
import com.baari.clinic.NewStaffUser;
import com.baari.clinic.QrMode;
import com.baari.clinic.QueueAdminService;
import com.baari.clinic.QueueDetails;
import com.baari.clinic.QueueMode;
import com.baari.clinic.ServiceQueueView;
import com.baari.clinic.StaffAdminService;
import com.baari.clinic.StaffPrincipal;
import com.baari.clinic.StaffRole;
import com.baari.clinic.WorkingHours;
import com.baari.identity.internal.StaffUserDetails;
import com.baari.queue.QueueDayService;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * The Phase 1 "Done when" checks at HTTP level, through the real security filter chain:
 *
 * <ul>
 *   <li>Tenant isolation matrix: a clinic B admin gets 404 on every clinic A resource (PLAN §9.2).
 *   <li>DOCTOR cannot manage staff, RECEPTIONIST cannot manage doctors (403), and the other role
 *       boundaries of the admin pages.
 * </ul>
 */
@AutoConfigureMockMvc
class AdminPagesIT extends AbstractIntegrationTest {

    private static final StaffPrincipal PLATFORM =
            new StaffPrincipal(UUID.randomUUID(), "platform", StaffRole.PLATFORM_ADMIN, null, null);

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
    StaffAdminService staffAdmin;

    ClinicView clinicA;
    ClinicView clinicB;
    StaffPrincipal adminA;
    StaffPrincipal adminB;
    StaffPrincipal receptionistA;
    StaffPrincipal doctorUserA;
    DoctorView doctorA;
    UUID queueA;
    UUID staffUserA;

    private static String unique(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    private ClinicView newClinic() {
        return clinicAdmin.createClinic(
                PLATFORM, new NewClinic(unique("clinic"), "Clinic", "Asia/Kolkata", unique("admin"), "s3cret-pass"));
    }

    private static StaffPrincipal principal(StaffRole role, UUID clinicId, UUID doctorId) {
        return new StaffPrincipal(UUID.randomUUID(), unique("u"), role, clinicId, doctorId);
    }

    /** Logs the request in as this principal, exactly as the session would after a form login. */
    private static RequestPostProcessor as(StaffPrincipal p) {
        return user(new StaffUserDetails(p, null, true, false));
    }

    @BeforeEach
    void setUp() {
        clinicA = newClinic();
        clinicB = newClinic();
        adminA = principal(StaffRole.CLINIC_ADMIN, clinicA.id(), null);
        adminB = principal(StaffRole.CLINIC_ADMIN, clinicB.id(), null);
        doctorA = doctorAdmin.create(adminA, new DoctorDetails(unique("Dr. A"), "Room 1"));
        receptionistA = principal(StaffRole.RECEPTIONIST, clinicA.id(), null);
        doctorUserA = principal(StaffRole.DOCTOR, clinicA.id(), doctorA.id());
        queueA = queueAdmin
                .create(
                        adminA,
                        "general",
                        new QueueDetails("General", QueueMode.POOL, QrMode.STATIC, "A", Set.of(doctorA.id())))
                .queue()
                .id();
        staffUserA = staffAdmin
                .create(adminA, new NewStaffUser(unique("rec"), "s3cret-pass", StaffRole.RECEPTIONIST, null))
                .id();
    }

    // --- request builders, with valid bodies so a 403/404 can't be a validation error in disguise

    private MockHttpServletRequestBuilder createDoctor() {
        return post("/admin/doctors").with(csrf()).param("name", "Dr. New").param("roomLabel", "R9");
    }

    private MockHttpServletRequestBuilder updateDoctor(UUID id) {
        return post("/admin/doctors/{id}", id)
                .with(csrf())
                .param("name", "Hijacked")
                .param("roomLabel", "");
    }

    private MockHttpServletRequestBuilder setDoctorActive(UUID id) {
        return post("/admin/doctors/{id}/active", id).with(csrf()).param("active", "false");
    }

    private MockHttpServletRequestBuilder createQueue() {
        return post("/admin/queues")
                .with(csrf())
                .param("slug", unique("q"))
                .param("name", "Q")
                .param("mode", "POOL")
                .param("qrMode", "STATIC")
                .param("displayCodePrefix", "A");
    }

    private MockHttpServletRequestBuilder updateQueue(UUID id) {
        return post("/admin/queues/{id}", id)
                .with(csrf())
                .param("name", "Hijacked")
                .param("mode", "POOL")
                .param("qrMode", "STATIC")
                .param("displayCodePrefix", "A");
    }

    private MockHttpServletRequestBuilder setQueueActive(UUID id) {
        return post("/admin/queues/{id}/active", id).with(csrf()).param("active", "false");
    }

    private MockHttpServletRequestBuilder renewTvKey(UUID id) {
        return post("/admin/queues/{id}/display-key", id).with(csrf());
    }

    private MockHttpServletRequestBuilder createStaff() {
        return post("/admin/staff")
                .with(csrf())
                .param("username", unique("new"))
                .param("password", "s3cret-pass")
                .param("role", "RECEPTIONIST");
    }

    private MockHttpServletRequestBuilder changeRole(UUID id) {
        return post("/admin/staff/{id}/role", id).with(csrf()).param("role", "CLINIC_ADMIN");
    }

    private MockHttpServletRequestBuilder resetPassword(UUID id) {
        return post("/admin/staff/{id}/password", id).with(csrf()).param("password", "hijacked-pass");
    }

    private MockHttpServletRequestBuilder setStaffEnabled(UUID id) {
        return post("/admin/staff/{id}/enabled", id).with(csrf()).param("enabled", "false");
    }

    private void expectStatus(StaffPrincipal who, List<MockHttpServletRequestBuilder> requests, int expected)
            throws Exception {
        for (MockHttpServletRequestBuilder request : requests) {
            mvc.perform(request.with(as(who))).andExpect(status().is(expected));
        }
    }

    // --- Done when: tenant isolation matrix

    @Test
    void otherClinicsAdminGets404OnEveryClinicAResource() throws Exception {
        expectStatus(
                adminB,
                List.of(
                        get("/admin/doctors/{id}/edit", doctorA.id()),
                        updateDoctor(doctorA.id()),
                        setDoctorActive(doctorA.id()),
                        get("/admin/queues/{id}/edit", queueA),
                        updateQueue(queueA),
                        setQueueActive(queueA),
                        renewTvKey(queueA),
                        get("/admin/staff/{id}", staffUserA),
                        changeRole(staffUserA),
                        resetPassword(staffUserA),
                        setStaffEnabled(staffUserA)),
                404);

        // ...and nothing of clinic A changed.
        DoctorView doctor = doctorAdmin.get(adminA, doctorA.id());
        assertThat(doctor.name()).isEqualTo(doctorA.name());
        assertThat(doctor.active()).isTrue();
        assertThat(queueAdmin.get(adminA, queueA).name()).isEqualTo("General");
        var user = staffAdmin.get(adminA, staffUserA);
        assertThat(user.role()).isEqualTo(StaffRole.RECEPTIONIST);
        assertThat(user.enabled()).isTrue();
    }

    @Test
    void otherClinicsListsDoNotShowClinicAData() throws Exception {
        mvc.perform(get("/admin/doctors").with(as(adminB)))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString(doctorA.name()))));
    }

    @Test
    void clinicIdInRequestIsIgnored() throws Exception {
        String name = unique("Dr. Sneaky");
        mvc.perform(post("/admin/doctors")
                        .with(csrf())
                        .with(as(adminA))
                        .param("name", name)
                        .param("clinicId", clinicB.id().toString()))
                .andExpect(redirectedUrl("/admin/doctors"));

        assertThat(doctorAdmin.list(adminA)).extracting(DoctorView::name).contains(name);
        assertThat(doctorAdmin.list(adminB)).extracting(DoctorView::name).doesNotContain(name);
    }

    // --- Done when: role boundaries

    @Test
    void doctorCannotManageStaff() throws Exception {
        expectStatus(
                doctorUserA,
                List.of(
                        get("/admin/staff"),
                        get("/admin/staff/new"),
                        createStaff(),
                        get("/admin/staff/{id}", staffUserA),
                        changeRole(staffUserA),
                        resetPassword(staffUserA),
                        setStaffEnabled(staffUserA)),
                403);
    }

    @Test
    void theFrontDeskKeepsDoctorsAndQueuesUpToDate() throws Exception {
        expectStatus(
                receptionistA,
                List.of(
                        get("/admin/doctors/new"),
                        get("/admin/doctors/{id}/edit", doctorA.id()),
                        get("/admin/queues/new"),
                        get("/admin/queues/{id}/edit", queueA),
                        get("/admin/queues/{id}/poster", queueA)),
                200);
        mvc.perform(createDoctor().with(as(receptionistA))).andExpect(redirectedUrl("/admin/doctors"));
        assertThat(doctorAdmin.list(adminA)).extracting(DoctorView::name).contains("Dr. New");
        mvc.perform(createQueue().with(as(receptionistA)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Queue created")));
        // the start page leads there, but not to the pages that stay with the clinic admin
        mvc.perform(get("/").with(as(receptionistA)))
                .andExpect(content().string(containsString("class=\"card\" href=\"/admin/doctors\"")))
                .andExpect(content().string(not(containsString("/admin/staff"))))
                .andExpect(content().string(not(containsString("/admin/settings"))));
    }

    @Test
    void doctorsCannotManageDoctors() throws Exception {
        expectStatus(
                doctorUserA,
                List.of(
                        get("/admin/doctors/new"),
                        createDoctor(),
                        get("/admin/doctors/{id}/edit", doctorA.id()),
                        updateDoctor(doctorA.id()),
                        setDoctorActive(doctorA.id())),
                403);
        assertThat(doctorAdmin.get(adminA, doctorA.id()).name()).isEqualTo(doctorA.name());
    }

    @Test
    void doctorsCannotManageQueues() throws Exception {
        expectStatus(
                doctorUserA,
                List.of(
                        get("/admin/queues/new"),
                        createQueue(),
                        updateQueue(queueA),
                        setQueueActive(queueA),
                        renewTvKey(queueA)),
                403);
        assertThat(queueAdmin.get(adminA, queueA).active()).isTrue();
    }

    @Test
    void receptionistAndDoctorCannotManageStaffOrClinics() throws Exception {
        for (StaffPrincipal p : List.of(receptionistA, doctorUserA)) {
            expectStatus(p, List.of(get("/admin/staff"), createStaff(), get("/platform/clinics")), 403);
        }
    }

    @Test
    void receptionistAndDoctorCanViewDoctorAndQueueLists() throws Exception {
        for (StaffPrincipal p : List.of(receptionistA, doctorUserA)) {
            mvc.perform(get("/admin/doctors").with(as(p)))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString(doctorA.name())));
            mvc.perform(get("/admin/queues").with(as(p))).andExpect(status().isOk());
        }
        mvc.perform(get("/admin/doctors").with(as(doctorUserA)))
                .andExpect(content().string(not(containsString("Add doctor"))));
        mvc.perform(get("/admin/queues").with(as(doctorUserA)))
                .andExpect(content().string(not(containsString("Add queue"))));
    }

    @Test
    void clinicAdminCannotUsePlatformPagesAndPlatformAdminCannotUseClinicPages() throws Exception {
        expectStatus(adminA, List.of(get("/platform/clinics"), get("/platform/clinics/new")), 403);
        expectStatus(PLATFORM, List.of(get("/admin/doctors"), get("/admin/staff"), createDoctor()), 403);
    }

    // --- the pages work for the roles that may use them

    @Test
    void theClinicAdminChangesSettingsAndAnEmptyFieldMeansStandard() throws Exception {
        mvc.perform(get("/admin/settings").with(as(adminA)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Standard: 300")));
        mvc.perform(post("/admin/settings")
                        .param("maxOpenTokens", "40")
                        .param("noShowGraceMinutes", "")
                        .param("clinicId", clinicB.id().toString())
                        .with(as(adminA))
                        .with(csrf()))
                .andExpect(redirectedUrl("/admin/settings"));
        mvc.perform(get("/admin/settings").with(as(adminA)))
                .andExpect(content().string(containsString("value=\"40\"")));
        mvc.perform(get("/admin/settings").with(as(adminB)))
                .andExpect(content().string(not(containsString("value=\"40\""))));
    }

    @Test
    void settingsThatMakeNoSenseAreShownAgainWithErrors() throws Exception {
        for (String wrong : List.of("0", "100000", "many")) {
            mvc.perform(post("/admin/settings")
                            .param("maxOpenTokens", wrong)
                            .with(as(adminA))
                            .with(csrf()))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("field-error")));
        }
    }

    @Test
    void otherRolesCannotOpenOrChangeTheSettings() throws Exception {
        for (StaffPrincipal p : List.of(receptionistA, doctorUserA, PLATFORM)) {
            expectStatus(
                    p,
                    List.of(
                            get("/admin/settings"),
                            post("/admin/settings").param("maxOpenTokens", "1").with(csrf())),
                    403);
        }
    }

    @Test
    void clinicAdminManagesDoctors() throws Exception {
        String name = unique("Dr. Kaur");
        mvc.perform(post("/admin/doctors")
                        .with(csrf())
                        .with(as(adminA))
                        .param("name", name)
                        .param("roomLabel", "Room 2"))
                .andExpect(redirectedUrl("/admin/doctors"));

        mvc.perform(get("/admin/doctors").with(as(adminA)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(name)));
    }

    @Test
    void theClinicAdminSetsADoctorsWeeklyHoursAndClearsThemAgain() throws Exception {
        mvc.perform(updateDoctor(doctorA.id())
                        .with(as(adminA))
                        .param("hours[0].start1", "09:30")
                        .param("hours[0].end1", "13:30")
                        .param("hours[0].start2", "17:00")
                        .param("hours[0].end2", "20:00")
                        .param("hours[1].start1", "09:30")
                        .param("hours[1].end1", "13:30")
                        .param("hours[6].start1", ""))
                .andExpect(redirectedUrl("/admin/doctors"));

        assertThat(doctorAdmin.get(adminA, doctorA.id()).hours().sessions())
                .containsExactly(
                        new WorkingHours.Session(DayOfWeek.MONDAY, LocalTime.of(9, 30), LocalTime.of(13, 30)),
                        new WorkingHours.Session(DayOfWeek.MONDAY, LocalTime.of(17, 0), LocalTime.of(20, 0)),
                        new WorkingHours.Session(DayOfWeek.TUESDAY, LocalTime.of(9, 30), LocalTime.of(13, 30)));
        mvc.perform(get("/admin/doctors").with(as(adminA)))
                .andExpect(content().string(containsString("Mon 09:30–13:30, 17:00–20:00")));
        mvc.perform(get("/admin/doctors/{id}/edit", doctorA.id()).with(as(adminA)))
                .andExpect(content().string(containsString("value=\"17:00\"")));

        mvc.perform(updateDoctor(doctorA.id()).with(as(adminA)).param("hours[0].start1", ""))
                .andExpect(redirectedUrl("/admin/doctors"));
        assertThat(doctorAdmin.get(adminA, doctorA.id()).hours().isEmpty()).isTrue();
    }

    @Test
    void hoursThatMakeNoSenseAreShownAgainAndNotSaved() throws Exception {
        String[][] wrong = {
            {"13:30", "09:30", "", "", "the end must be after the start"},
            {"09:30", "", "", "", "enter both a start and an end"},
            {"09:30", "13:30", "13:00", "20:00", "the two sessions overlap"},
            {"half nine", "13:30", "", "", "enter times like 09:30"}
        };
        for (String[] w : wrong) {
            mvc.perform(updateDoctor(doctorA.id())
                            .with(as(adminA))
                            .param("hours[2].start1", w[0])
                            .param("hours[2].end1", w[1])
                            .param("hours[2].start2", w[2])
                            .param("hours[2].end2", w[3]))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("Wednesday: " + w[4])))
                    .andExpect(content().string(containsString("value=\"" + w[0] + "\"")));
        }
        assertThat(doctorAdmin.get(adminA, doctorA.id()).name()).isEqualTo(doctorA.name());
    }

    @Test
    void aDoctorsProfileAndDaysOffAreSavedAndShownInTheFormAgain() throws Exception {
        mvc.perform(updateDoctor(doctorA.id())
                        .with(as(receptionistA))
                        .param("speciality", "Child specialist")
                        .param("treats", "Fever, Vaccination")
                        .param("feeRupees", "500")
                        .param("offFrom", "2099-01-05")
                        .param("offUntil", ""))
                .andExpect(redirectedUrl("/admin/doctors"));

        DoctorView saved = doctorAdmin.get(adminA, doctorA.id());
        assertThat(saved.profile().treats()).containsExactly("Fever", "Vaccination");
        assertThat(saved.profile().feeRupees()).isEqualTo(500);
        assertThat(saved.daysOff())
                .isEqualTo(new DaysOff(LocalDate.of(2099, 1, 5), LocalDate.of(2099, 1, 5))); // one day
        mvc.perform(get("/admin/doctors/{id}/edit", doctorA.id()).with(as(receptionistA)))
                .andExpect(content().string(containsString("value=\"Fever, Vaccination\"")))
                .andExpect(content().string(containsString("value=\"2099-01-05\"")));
    }

    @Test
    void aProfileThatMakesNoSenseIsShownAgainAndNotSaved() throws Exception {
        String[][] wrong = {
            {"treats", "a very long sentence about everything this doctor has ever treated", "commas between them"},
            {"feeRupees", "-5", "field-error"},
            {"feeRupees", "free", "is not a valid value"},
            {"offUntil", "2099-01-05", "Enter the first day off too."}
        };
        for (String[] w : wrong) {
            mvc.perform(updateDoctor(doctorA.id()).with(as(adminA)).param(w[0], w[1]))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString(w[2])));
        }
        mvc.perform(updateDoctor(doctorA.id())
                        .with(as(adminA))
                        .param("offFrom", "2099-01-05")
                        .param("offUntil", "2099-01-04"))
                .andExpect(content().string(containsString("can&#39;t be before the first")));
        assertThat(doctorAdmin.get(adminA, doctorA.id())).isEqualTo(doctorA);
    }

    @Test
    void aQueueWithoutALinkNameGetsOneFromItsName() throws Exception {
        MockHttpServletRequestBuilder evening = post("/admin/queues")
                .with(csrf())
                .with(as(receptionistA))
                .param("slug", "")
                .param("mode", "POOL")
                .param("qrMode", "STATIC")
                .param("displayCodePrefix", "E");
        mvc.perform(evening.param("name", "Evening OPD")).andExpect(content().string(containsString("/display/")));
        assertThat(queueAdmin.list(adminA)).extracting(ServiceQueueView::slug).contains("evening-opd");
    }

    @Test
    void aQueueWhoseNameGivesNoLinkNameAsksForOne() throws Exception {
        mvc.perform(post("/admin/queues")
                        .with(csrf())
                        .with(as(adminA))
                        .param("name", "सामान्य")
                        .param("mode", "POOL")
                        .param("qrMode", "STATIC")
                        .param("displayCodePrefix", "A"))
                .andExpect(content().string(containsString("Please type a link name in English letters.")));
        assertThat(queueAdmin.list(adminA)).hasSize(1);
    }

    @Test
    void aQueueTurnedOffLeavesTheStartPageOnceItsDayIsOver() throws Exception {
        days.open(adminA, queueA);
        mvc.perform(setQueueActive(queueA).with(as(receptionistA))).andExpect(redirectedUrl("/admin/queues"));
        String console = "/staff/queues/" + queueA;
        mvc.perform(get("/").with(as(receptionistA))).andExpect(content().string(containsString(console)));

        days.close(adminA, queueA);
        mvc.perform(get("/").with(as(receptionistA))).andExpect(content().string(not(containsString(console))));
        mvc.perform(get("/admin/queues").with(as(receptionistA)))
                .andExpect(content().string(containsString("Turn on")));
    }

    @Test
    void theClinicAdminChangesWhatPatientsSeeOfTheClinic() throws Exception {
        MockHttpServletRequestBuilder save = post("/admin/settings/details")
                .with(csrf())
                .param("name", "Gill Clinic")
                .param("address", "Sector 35")
                .param("phone", "0172 555 0100");
        mvc.perform(save.with(as(adminA))).andExpect(redirectedUrl("/admin/settings"));
        assertThat(clinicAdmin.myClinic(adminA).address()).isEqualTo("Sector 35");

        mvc.perform(post("/admin/settings/details")
                        .with(csrf())
                        .with(as(adminA))
                        .param("name", "")
                        .param("phone", "call us"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("use digits, spaces, + and - only")));
        assertThat(clinicAdmin.myClinic(adminA).name()).isEqualTo("Gill Clinic");
        expectStatus(
                receptionistA,
                List.of(post("/admin/settings/details").with(csrf()).param("name", "Mine")),
                403);
    }

    @Test
    void invalidFormIsShownAgainWithErrors() throws Exception {
        mvc.perform(post("/admin/doctors")
                        .with(csrf())
                        .with(as(adminA))
                        .param("name", "")
                        .param("roomLabel", ""))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("field-error")));
    }

    @Test
    void creatingAQueueShowsTheDisplayKeyOnce() throws Exception {
        mvc.perform(createQueue().with(as(adminA)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("TV display key")));
    }

    @Test
    void duplicateQueueSlugIsShownOnTheForm() throws Exception {
        mvc.perform(post("/admin/queues")
                        .with(csrf())
                        .with(as(adminA))
                        .param("slug", "general")
                        .param("name", "Again")
                        .param("mode", "POOL")
                        .param("qrMode", "STATIC")
                        .param("displayCodePrefix", "A"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("already exists")));
    }

    @Test
    void clinicAdminManagesStaff() throws Exception {
        mvc.perform(createStaff().with(as(adminA))).andExpect(redirectedUrl("/admin/staff"));

        mvc.perform(setStaffEnabled(staffUserA).with(as(adminA)))
                .andExpect(redirectedUrl("/admin/staff/" + staffUserA));
        assertThat(staffAdmin.get(adminA, staffUserA).enabled()).isFalse();
    }

    @Test
    void platformAdminCreatesClinic() throws Exception {
        String slug = unique("clinic");
        mvc.perform(post("/platform/clinics")
                        .with(csrf())
                        .with(as(PLATFORM))
                        .param("slug", slug)
                        .param("name", "New Clinic")
                        .param("timezone", "Asia/Kolkata")
                        .param("adminUsername", unique("owner"))
                        .param("adminPassword", "s3cret-pass"))
                .andExpect(redirectedUrl("/platform/clinics"));

        mvc.perform(get("/platform/clinics").with(as(PLATFORM)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(slug)));
    }

    @Test
    void forbiddenAndNotFoundRenderTheHtmlErrorPage() throws Exception {
        mvc.perform(get("/admin/doctors/{id}/edit", doctorA.id()).with(as(adminB)))
                .andExpect(status().isNotFound())
                .andExpect(content().string(containsString("Doctor not found.")));
    }

    @Test
    void aWrongAddressOrValueInsideTheAppIsNotAnsweredWithJson() throws Exception {
        for (String url : List.of("/no-such-page", "/admin/doctors/not-an-id/edit")) {
            mvc.perform(get(url).with(as(adminA)))
                    .andExpect(status().is4xxClientError())
                    .andExpect(content().string("")); // left to Spring Boot's /error, which draws the page
        }
        mvc.perform(get("/api/staff/no-such-thing").with(as(adminA)))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType("application/problem+json"));
    }

    @Test
    void aNewQueueIsOfferedTheNextFreeLetter() throws Exception {
        mvc.perform(get("/admin/queues/new").with(as(receptionistA)))
                .andExpect(content().string(containsString("value=\"B\"")));
    }

    @Test
    void theClinicAdminSeesThePredictionAccuracyPageAndCanTrain() throws Exception {
        mvc.perform(get("/admin/accuracy").with(as(adminA)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Prediction accuracy")))
                .andExpect(content().string(containsString("No model trained yet.")));
        // a new clinic has no history, so training reports that and changes nothing
        mvc.perform(post("/admin/accuracy/train").with(csrf()).with(as(adminA)))
                .andExpect(redirectedUrl("/admin/accuracy"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash()
                        .attribute("flash", containsString("Not enough history yet")));
    }

    @Test
    void otherRolesCannotSeeAccuracyOrTrain() throws Exception {
        mvc.perform(get("/admin/accuracy").with(as(receptionistA))).andExpect(status().isForbidden());
        mvc.perform(post("/admin/accuracy/train").with(csrf()).with(as(doctorUserA)))
                .andExpect(status().isForbidden());
    }
}
