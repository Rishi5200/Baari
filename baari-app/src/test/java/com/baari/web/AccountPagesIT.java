package com.baari.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.baari.AbstractIntegrationTest;
import com.baari.clinic.ClinicAdminService;
import com.baari.clinic.NewClinic;
import com.baari.clinic.StaffPrincipal;
import com.baari.clinic.StaffRole;
import jakarta.servlet.http.Cookie;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * The change-password page through the real filter chain, with real logins and Redis sessions:
 * CSRF, form errors, the nav link for every role, and other sessions ending after a change.
 */
@AutoConfigureMockMvc
class AccountPagesIT extends AbstractIntegrationTest {

    private static final String PASSWORD = "old-password-1";
    private static final String NEW_PASSWORD = "brand-new-pass";

    @Autowired
    MockMvc mvc;

    @Autowired
    ClinicAdminService clinicAdmin;

    @Autowired
    PasswordEncoder encoder;

    @Autowired
    JdbcClient jdbc;

    String username;

    @BeforeEach
    void setUp() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        username = "adm-" + suffix;
        clinicAdmin.createClinic(
                new StaffPrincipal(UUID.randomUUID(), "platform", StaffRole.PLATFORM_ADMIN, null, null),
                new NewClinic("acct-" + suffix, "Clinic", "Asia/Kolkata", username, PASSWORD));
    }

    @Test
    void everyLoggedInPageLinksToThePageAndItShowsTheForm() throws Exception {
        Cookie session = login(username, PASSWORD);

        mvc.perform(get("/").cookie(session))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"/account/password\"")));
        mvc.perform(get("/account/password").cookie(session))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"currentPassword\"")))
                .andExpect(content().string(containsString("name=\"_csrf\"")));
        mvc.perform(get("/account/password").param("lang", "hi").cookie(session))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("मौजूदा पासवर्ड")));
    }

    @Test
    void notLoggedInGoesToTheLoginPage() throws Exception {
        mvc.perform(get("/account/password")).andExpect(redirectedUrl("/login"));
    }

    @Test
    void aPlatformAdminCanChangeTheirPasswordToo() throws Exception {
        String platform = "plat-" + UUID.randomUUID().toString().substring(0, 8);
        jdbc.sql("""
                        insert into staff_user (id, clinic_id, username, password_hash, role, enabled, created_at)
                        values (:id, null, :username, :hash, 'PLATFORM_ADMIN', true, now())
                        """)
                .param("id", UUID.randomUUID())
                .param("username", platform)
                .param("hash", encoder.encode(PASSWORD))
                .update();
        Cookie session = login(platform, PASSWORD);

        mvc.perform(get("/platform/clinics").cookie(session))
                .andExpect(content().string(containsString("href=\"/account/password\"")));
        mvc.perform(change(PASSWORD, NEW_PASSWORD, NEW_PASSWORD).cookie(session))
                .andExpect(redirectedUrl("/account/password"));

        login(platform, NEW_PASSWORD);
    }

    @Test
    void withoutTheCsrfTokenNothingChanges() throws Exception {
        Cookie session = login(username, PASSWORD);

        mvc.perform(post("/account/password")
                        .cookie(session)
                        .param("currentPassword", PASSWORD)
                        .param("newPassword", NEW_PASSWORD)
                        .param("confirmPassword", NEW_PASSWORD))
                .andExpect(status().isForbidden());

        login(username, PASSWORD);
    }

    @Test
    void aChangeKeepsThisSessionAndEndsTheOthers() throws Exception {
        Cookie here = login(username, PASSWORD);
        Cookie elsewhere = login(username, PASSWORD);

        mvc.perform(change(PASSWORD, NEW_PASSWORD, NEW_PASSWORD).cookie(here))
                .andExpect(redirectedUrl("/account/password"))
                .andExpect(flash().attribute("flash", containsString("Password changed")));

        mvc.perform(get("/").cookie(here)).andExpect(status().isOk());
        mvc.perform(get("/").cookie(elsewhere)).andExpect(redirectedUrl("/login"));
        mvc.perform(formLogin().user(username).password(PASSWORD)).andExpect(redirectedUrl("/login?error"));
        login(username, NEW_PASSWORD);
    }

    @Test
    void aWrongCurrentPasswordIsAFormError() throws Exception {
        Cookie session = login(username, PASSWORD);

        mvc.perform(change("not-my-password", NEW_PASSWORD, NEW_PASSWORD).cookie(session))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("The current password is not correct.")))
                .andExpect(content().string(not(containsString(NEW_PASSWORD))));
        mvc.perform(change("not-my-password", NEW_PASSWORD, NEW_PASSWORD)
                        .param("lang", "hi")
                        .cookie(session))
                .andExpect(content().string(containsString("मौजूदा पासवर्ड सही नहीं है।")));

        login(username, PASSWORD);
    }

    @Test
    void lengthAndRepeatMistakesAreFormErrors() throws Exception {
        Cookie session = login(username, PASSWORD);

        mvc.perform(change(PASSWORD, "short12", "short12").cookie(session))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("The new password must be 8 to 72 characters.")));
        mvc.perform(change(PASSWORD, "x".repeat(73), "x".repeat(73)).cookie(session))
                .andExpect(content().string(containsString("The new password must be 8 to 72 characters.")));
        mvc.perform(change(PASSWORD, NEW_PASSWORD, "something-else").cookie(session))
                .andExpect(content().string(containsString("The two new passwords are not the same.")));
        mvc.perform(change("", NEW_PASSWORD, NEW_PASSWORD).cookie(session))
                .andExpect(content().string(containsString("Enter your current password.")));

        login(username, PASSWORD);
    }

    @Test
    void fiveWrongCurrentPasswordsLockTheLoginAndEndTheSession() throws Exception {
        Cookie session = login(username, PASSWORD);

        for (int i = 0; i < 5; i++) {
            mvc.perform(change("a-wrong-guess", NEW_PASSWORD, NEW_PASSWORD).cookie(session))
                    .andExpect(content().string(containsString("The current password is not correct.")));
        }

        mvc.perform(get("/").cookie(session)).andExpect(redirectedUrl("/login"));
        // locked: even the right password is refused for now
        mvc.perform(formLogin().user(username).password(PASSWORD)).andExpect(redirectedUrl("/login?error"));
    }

    private static MockHttpServletRequestBuilder change(String current, String next, String repeat) {
        return post("/account/password")
                .with(csrf())
                .param("currentPassword", current)
                .param("newPassword", next)
                .param("confirmPassword", repeat);
    }

    private Cookie login(String user, String password) throws Exception {
        Cookie session = mvc.perform(formLogin().user(user).password(password))
                .andExpect(redirectedUrl("/"))
                .andReturn()
                .getResponse()
                .getCookie("SESSION");
        assertThat(session).as("session cookie for %s", user).isNotNull();
        return session;
    }
}
