package com.baari.clinic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.baari.AbstractIntegrationTest;
import com.baari.common.NotFoundException;
import jakarta.validation.ConstraintViolationException;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;

/** Changing one's own password (ADR 0016), against the real database and Redis. */
class OwnPasswordServiceIT extends AbstractIntegrationTest {

    private static final String PASSWORD = "old-password-1";
    private static final StaffPrincipal PLATFORM =
            new StaffPrincipal(UUID.randomUUID(), "platform", StaffRole.PLATFORM_ADMIN, null, null);

    @Autowired
    OwnPasswordService passwords;

    @Autowired
    ClinicAdminService clinicAdmin;

    @Autowired
    StaffAdminService staffAdmin;

    @Autowired
    PasswordEncoder encoder;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    StringRedisTemplate redis;

    StaffPrincipal admin;
    StaffPrincipal receptionist;

    @BeforeEach
    void setUp() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        ClinicView clinic = clinicAdmin.createClinic(
                PLATFORM, new NewClinic("pw-" + suffix, "Clinic", "Asia/Kolkata", "adm-" + suffix, PASSWORD));
        StaffPrincipal anyAdmin = new StaffPrincipal(UUID.randomUUID(), "x", StaffRole.CLINIC_ADMIN, clinic.id(), null);
        UUID adminId = staffAdmin.list(anyAdmin).getFirst().id();
        admin = new StaffPrincipal(adminId, "adm-" + suffix, StaffRole.CLINIC_ADMIN, clinic.id(), null);
        StaffUserView rec =
                staffAdmin.create(admin, new NewStaffUser("rec-" + suffix, PASSWORD, StaffRole.RECEPTIONIST, null));
        receptionist = new StaffPrincipal(rec.id(), rec.username(), StaffRole.RECEPTIONIST, clinic.id(), null);
    }

    @Test
    void theNewPasswordReplacesTheOldOne() {
        passwords.change(receptionist, PASSWORD, "brand-new-pass");

        assertThat(encoder.matches("brand-new-pass", hash(receptionist))).isTrue();
        assertThat(encoder.matches(PASSWORD, hash(receptionist))).isFalse();
    }

    @Test
    void aPlatformAdminWithoutAClinicCanChangeTheirOwnPassword() {
        UUID id = UUID.randomUUID();
        String username = "plat-" + id.toString().substring(0, 8);
        jdbc.sql("""
                        insert into staff_user (id, clinic_id, username, password_hash, role, enabled, created_at)
                        values (:id, null, :username, :hash, 'PLATFORM_ADMIN', true, now())
                        """)
                .param("id", id)
                .param("username", username)
                .param("hash", encoder.encode(PASSWORD))
                .update();
        StaffPrincipal platform = new StaffPrincipal(id, username, StaffRole.PLATFORM_ADMIN, null, null);

        passwords.change(platform, PASSWORD, "platform-new-pass");

        assertThat(encoder.matches("platform-new-pass", hash(platform))).isTrue();
    }

    @Test
    void aWrongCurrentPasswordChangesNothingAndCountsAsAFailedLogin() {
        String before = hash(receptionist);

        assertThatThrownBy(() -> passwords.change(receptionist, "not-my-password", "brand-new-pass"))
                .isInstanceOf(WrongPasswordException.class)
                .hasMessage("The current password is not correct.");

        assertThat(hash(receptionist)).isEqualTo(before);
        assertThat(redis.opsForValue().get("login:fail:" + receptionist.username()))
                .isEqualTo("1");
    }

    @Test
    void fiveWrongCurrentPasswordsLockTheLoginLikeFiveWrongLogins() {
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> passwords.change(receptionist, "a-wrong-guess", "brand-new-pass"))
                    .isInstanceOf(WrongPasswordException.class);
        }

        assertThat(redis.hasKey("login:lock:" + receptionist.username())).isTrue();
    }

    @Test
    void theNewPasswordMustBeEightToSeventyTwoCharacters() {
        String before = hash(receptionist);

        assertThatThrownBy(() -> passwords.change(receptionist, PASSWORD, "short12"))
                .isInstanceOf(ConstraintViolationException.class);
        assertThatThrownBy(() -> passwords.change(receptionist, PASSWORD, "x".repeat(73)))
                .isInstanceOf(ConstraintViolationException.class);
        assertThatThrownBy(() -> passwords.change(receptionist, PASSWORD, "        "))
                .isInstanceOf(ConstraintViolationException.class);

        assertThat(hash(receptionist)).isEqualTo(before);
        passwords.change(receptionist, PASSWORD, "x".repeat(72)); // the limits themselves are fine
        passwords.change(receptionist, "x".repeat(72), "y".repeat(8));
        assertThat(encoder.matches("y".repeat(8), hash(receptionist))).isTrue();
    }

    @Test
    void onlyTheCallersOwnAccountChanges() {
        String adminBefore = hash(admin);

        // The receptionist knows the admin's password (both are PASSWORD here) but there is no way to
        // name another account: the change always applies to the caller.
        passwords.change(receptionist, PASSWORD, "brand-new-pass");

        assertThat(hash(admin)).isEqualTo(adminBefore);
        assertThat(encoder.matches(PASSWORD, hash(admin))).isTrue();
    }

    @Test
    void aPrincipalWhoseAccountIsGoneOrDisabledCannotChangeAnything() {
        StaffPrincipal ghost =
                new StaffPrincipal(UUID.randomUUID(), "ghost", StaffRole.RECEPTIONIST, admin.clinicId(), null);
        assertThatThrownBy(() -> passwords.change(ghost, PASSWORD, "brand-new-pass"))
                .isInstanceOf(NotFoundException.class);

        staffAdmin.setEnabled(admin, receptionist.userId(), false);
        assertThatThrownBy(() -> passwords.change(receptionist, PASSWORD, "brand-new-pass"))
                .isInstanceOf(NotFoundException.class);
    }

    private String hash(StaffPrincipal user) {
        return jdbc.sql("select password_hash from staff_user where id = :id")
                .param("id", user.userId())
                .query(String.class)
                .single();
    }
}
