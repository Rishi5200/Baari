package com.baari.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.baari.AbstractIntegrationTest;
import com.baari.clinic.ClinicAdminService;
import com.baari.clinic.NewClinic;
import com.baari.clinic.NewStaffUser;
import com.baari.clinic.StaffAdminService;
import com.baari.clinic.StaffPrincipal;
import com.baari.clinic.StaffRole;
import com.baari.common.MutableClock;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Staff login end to end through the real filter chain: form login, CSRF, Redis-backed sessions,
 * logout and the 5-failures / 15-minutes lockout (PLAN §12 Phase 1 "Done when").
 */
@AutoConfigureMockMvc
class StaffLoginIT extends AbstractIntegrationTest {

    private static final String PASSWORD = "correct-horse";
    private static final MutableClock CLOCK = MutableClock.at(Instant.parse("2026-11-14T04:30:00Z"));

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
    StaffAdminService staffAdmin;

    @Autowired
    StringRedisTemplate redis;

    @Autowired
    SessionRepository<? extends Session> sessions;

    String username;
    StaffPrincipal admin;

    @BeforeEach
    void createClinicWithAdmin() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        username = "admin-" + suffix;
        var platform = new StaffPrincipal(UUID.randomUUID(), "platform", StaffRole.PLATFORM_ADMIN, null, null);
        var clinic = clinicAdmin.createClinic(
                platform, new NewClinic("clinic-" + suffix, "Clinic", "Asia/Kolkata", username, PASSWORD));
        admin = new StaffPrincipal(UUID.randomUUID(), username, StaffRole.CLINIC_ADMIN, clinic.id(), null);
    }

    private void loginFails(String user, String password) throws Exception {
        mvc.perform(formLogin().user(user).password(password))
                .andExpect(redirectedUrl("/login?error"))
                .andExpect(unauthenticated());
    }

    private Cookie loginSucceeds(String user, String password) throws Exception {
        MvcResult result = mvc.perform(formLogin().user(user).password(password))
                .andExpect(redirectedUrl("/"))
                .andExpect(authenticated().withUsername(username))
                .andReturn();
        Cookie session = result.getResponse().getCookie("SESSION");
        assertThat(session).as("Spring Session cookie").isNotNull();
        return session;
    }

    @Test
    void anonymousUserIsSentToLoginPage() throws Exception {
        mvc.perform(get("/")).andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/login"));
    }

    @Test
    void loginPageIsPublicAndCarriesCsrfToken() throws Exception {
        mvc.perform(get("/login"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("name=\"_csrf\"")));
    }

    @Test
    void correctPasswordLogsInWithSessionStoredInRedis() throws Exception {
        Cookie session = loginSucceeds(username, PASSWORD);

        assertThat(redis.keys("baari:session:sessions:*")).isNotEmpty();
        // The home page is rendered from the session alone: the StaffPrincipal parameter is filled
        // by TenantContext from the Redis-backed session.
        mvc.perform(get("/").cookie(session))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(username)))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("CLINIC_ADMIN")));
    }

    @Test
    void usernameIsCaseInsensitive() throws Exception {
        loginSucceeds(username.toUpperCase(), PASSWORD);
    }

    @Test
    void wrongPasswordAndUnknownUserFail() throws Exception {
        loginFails(username, "wrong-password");
        loginFails("nobody-" + UUID.randomUUID(), PASSWORD);
    }

    @Test
    void fiveWrongPasswordsLockTheAccountForFifteenMinutes() throws Exception {
        for (int i = 0; i < 5; i++) {
            loginFails(username, "wrong-password");
        }

        loginFails(username, PASSWORD); // locked: even the right password is refused

        CLOCK.advance(Duration.ofMinutes(14));
        loginFails(username, PASSWORD);

        CLOCK.advance(Duration.ofMinutes(1));
        loginSucceeds(username, PASSWORD);
    }

    @Test
    void successfulLoginResetsTheFailureCount() throws Exception {
        for (int i = 0; i < 4; i++) {
            loginFails(username, "wrong-password");
        }
        loginSucceeds(username, PASSWORD);
        for (int i = 0; i < 4; i++) {
            loginFails(username, "wrong-password");
        }

        loginSucceeds(username, PASSWORD);
    }

    // --- known browsers (ADR 0030) ---

    private void strangersLockTheUsername() throws Exception {
        for (int i = 0; i < 5; i++) {
            loginFails(username, "wrong-password");
        }
        loginFails(username, PASSWORD);
    }

    private Cookie browserAfterLogin() throws Exception {
        Cookie browser = mvc.perform(formLogin().user(username).password(PASSWORD))
                .andExpect(authenticated().withUsername(username))
                .andReturn()
                .getResponse()
                .getCookie("baari_browser");
        assertThat(browser).as("cookie naming the browser").isNotNull();
        assertThat(browser.isHttpOnly()).isTrue();
        return browser;
    }

    private ResultActions loginFrom(Cookie browser, String user, String password) throws Exception {
        return mvc.perform(post("/login")
                .with(csrf())
                .cookie(browser)
                .param("username", user)
                .param("password", password));
    }

    @Test
    void strangersCannotLockTheBrowserTheUserLoggedInWithBefore() throws Exception {
        Cookie frontDesk = browserAfterLogin();

        strangersLockTheUsername();

        loginFrom(frontDesk, username, PASSWORD).andExpect(authenticated().withUsername(username));
        loginFails(username, PASSWORD); // that login didn't open the door for the strangers again
    }

    @Test
    void aKnownBrowserHasOnlyFiveTriesOfItsOwn() throws Exception {
        Cookie stolen = browserAfterLogin();
        for (int i = 0; i < 5; i++) {
            loginFrom(stolen, username, "wrong-password").andExpect(redirectedUrl("/login?error"));
        }

        loginFrom(stolen, username, PASSWORD).andExpect(redirectedUrl("/login?error"));
        loginSucceeds(username, PASSWORD); // other places are counted apart

        CLOCK.advance(Duration.ofMinutes(15));
        loginFrom(stolen, username, PASSWORD).andExpect(authenticated().withUsername(username));
    }

    @Test
    void aBrowserIsKnownOnlyForThePeopleWhoLoggedInWithIt() throws Exception {
        String receptionist = "rec-" + UUID.randomUUID().toString().substring(0, 8);
        createReceptionist(receptionist);
        login(receptionist, PASSWORD);
        Cookie receptionistsBrowser = mvc.perform(formLogin().user(receptionist).password(PASSWORD))
                .andReturn()
                .getResponse()
                .getCookie("baari_browser");
        strangersLockTheUsername();

        loginFrom(receptionistsBrowser, username, PASSWORD).andExpect(redirectedUrl("/login?error"));
        loginFrom(new Cookie("baari_browser", "x".repeat(43)), username, PASSWORD)
                .andExpect(redirectedUrl("/login?error"));
        loginFrom(new Cookie("baari_browser", "made up"), username, PASSWORD).andExpect(redirectedUrl("/login?error"));
    }

    @Test
    void peopleWhoShareTheFrontDeskComputerAreBothKnownThere() throws Exception {
        String receptionist = "rec-" + UUID.randomUUID().toString().substring(0, 8);
        createReceptionist(receptionist);
        Cookie shared = browserAfterLogin();
        loginFrom(shared, receptionist, PASSWORD)
                .andExpect(authenticated().withUsername(receptionist))
                .andExpect(cookie().value("baari_browser", shared.getValue()));

        strangersLockTheUsername();

        loginFrom(shared, username, PASSWORD).andExpect(authenticated().withUsername(username));
    }

    @Test
    void aBrowserIsForgottenAfterNinetyDaysAndAfterAPasswordReset() throws Exception {
        Cookie old = browserAfterLogin();
        CLOCK.advance(Duration.ofDays(90));
        strangersLockTheUsername();
        loginFrom(old, username, PASSWORD).andExpect(redirectedUrl("/login?error"));

        String receptionist = "rec-" + UUID.randomUUID().toString().substring(0, 8);
        UUID id = createReceptionist(receptionist);
        Cookie leaver = mvc.perform(formLogin().user(receptionist).password(PASSWORD))
                .andReturn()
                .getResponse()
                .getCookie("baari_browser");
        staffAdmin.resetPassword(admin, id, "brand-new-pass");
        for (int i = 0; i < 5; i++) {
            loginFails(receptionist, "wrong-password");
        }
        loginFrom(leaver, receptionist, "brand-new-pass").andExpect(redirectedUrl("/login?error"));
    }

    @Test
    void disabledUserCannotLogIn() throws Exception {
        String receptionist = "rec-" + UUID.randomUUID().toString().substring(0, 8);
        var created = staffAdmin.create(admin, new NewStaffUser(receptionist, PASSWORD, StaffRole.RECEPTIONIST, null));
        staffAdmin.setEnabled(admin, created.id(), false);

        loginFails(receptionist, PASSWORD);
    }

    /** A receptionist with an open session, created by the clinic admin. */
    private UUID createReceptionist(String user) {
        return staffAdmin
                .create(admin, new NewStaffUser(user, PASSWORD, StaffRole.RECEPTIONIST, null))
                .id();
    }

    private Cookie login(String user, String password) throws Exception {
        return mvc.perform(formLogin().user(user).password(password))
                .andExpect(authenticated().withUsername(user))
                .andReturn()
                .getResponse()
                .getCookie("SESSION");
    }

    private void isLoggedOut(Cookie session) throws Exception {
        mvc.perform(get("/").cookie(session)).andExpect(redirectedUrl("/login"));
    }

    @Test
    void disablingAUserEndsTheirOpenSessionsAndNobodyElses() throws Exception {
        String user = "rec-" + UUID.randomUUID().toString().substring(0, 8);
        UUID id = createReceptionist(user);
        Cookie phone = login(user, PASSWORD);
        Cookie desk = login(user, PASSWORD);
        Cookie other = login(username, PASSWORD);
        mvc.perform(get("/").cookie(desk)).andExpect(status().isOk());

        staffAdmin.setEnabled(admin, id, false);

        isLoggedOut(phone);
        isLoggedOut(desk);
        mvc.perform(get("/").cookie(other)).andExpect(status().isOk());
    }

    @Test
    void changingARoleEndsTheSessionThatStillHasTheOldRole() throws Exception {
        String user = "adm-" + UUID.randomUUID().toString().substring(0, 8);
        UUID id = staffAdmin
                .create(admin, new NewStaffUser(user, PASSWORD, StaffRole.CLINIC_ADMIN, null))
                .id();
        Cookie session = login(user, PASSWORD);
        mvc.perform(get("/admin/staff").cookie(session)).andExpect(status().isOk());

        staffAdmin.changeRole(admin, id, StaffRole.CLINIC_ADMIN, null); // nothing changed
        mvc.perform(get("/admin/staff").cookie(session)).andExpect(status().isOk());

        staffAdmin.changeRole(admin, id, StaffRole.RECEPTIONIST, null);
        isLoggedOut(session);
        mvc.perform(get("/admin/staff").cookie(login(user, PASSWORD))).andExpect(status().isForbidden());
    }

    @Test
    void anAdminResettingAPasswordEndsSessionsOpenedWithTheOldOne() throws Exception {
        String user = "rec-" + UUID.randomUUID().toString().substring(0, 8);
        UUID id = createReceptionist(user);
        Cookie session = login(user, PASSWORD);

        staffAdmin.resetPassword(admin, id, "brand-new-pass");

        isLoggedOut(session);
        login(user, "brand-new-pass");
    }

    @Test
    void loginWithoutCsrfTokenIsRejected() throws Exception {
        mvc.perform(post("/login").param("username", username).param("password", PASSWORD))
                .andExpect(status().isForbidden())
                .andExpect(unauthenticated());
    }

    /** Anyone can open the login page, so the session it creates must not stay for half a day. */
    @Test
    void onlyALoginGetsTheLongSession() throws Exception {
        Cookie visitor = mvc.perform(get("/login")).andReturn().getResponse().getCookie("SESSION");
        assertThat(idleTimeout(visitor)).isEqualTo(Duration.ofHours(1));

        assertThat(idleTimeout(loginSucceeds(username, PASSWORD))).isEqualTo(Duration.ofHours(12));
    }

    private Duration idleTimeout(Cookie session) {
        String id = new String(Base64.getDecoder().decode(session.getValue()), StandardCharsets.UTF_8);
        return sessions.findById(id).getMaxInactiveInterval();
    }

    @Test
    void aLoginPageLeftOpenTooLongIsShownAgain() throws Exception {
        mvc.perform(post("/login")
                        .param("username", username)
                        .param("password", PASSWORD)
                        .param("_csrf", "from-a-session-that-ended"))
                .andExpect(redirectedUrl("/login?again"))
                .andExpect(unauthenticated());
        mvc.perform(get("/login?again"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("open for too long")));
    }

    @Test
    void aWrongTokenInALivingSessionStaysForbidden() throws Exception {
        Cookie visitor = mvc.perform(get("/login")).andReturn().getResponse().getCookie("SESSION");
        mvc.perform(post("/login")
                        .cookie(visitor)
                        .param("username", username)
                        .param("password", PASSWORD)
                        .param("_csrf", "made-up"))
                .andExpect(status().isForbidden())
                .andExpect(unauthenticated());
    }

    @Test
    void logoutNeedsCsrfAndEndsTheSession() throws Exception {
        Cookie session = loginSucceeds(username, PASSWORD);

        mvc.perform(post("/logout").cookie(session)).andExpect(status().isForbidden());

        mvc.perform(post("/logout").with(csrf()).cookie(session)).andExpect(redirectedUrl("/login?logout"));

        mvc.perform(get("/").cookie(session))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));
    }
}
