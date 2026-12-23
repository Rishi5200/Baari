package com.baari.queue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.baari.AbstractIntegrationTest;
import com.baari.clinic.ClinicAdminService;
import com.baari.clinic.ClinicSettings;
import com.baari.clinic.ClinicSettingsService;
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
import jakarta.validation.ConstraintViolationException;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Settings a clinic overrides for itself take effect in its queues, and only there (ADR 0019). */
class ClinicSettingsIT extends AbstractIntegrationTest {

    private static final StaffPrincipal PLATFORM =
            new StaffPrincipal(UUID.randomUUID(), "platform", StaffRole.PLATFORM_ADMIN, null, null);

    @Autowired
    ClinicSettingsService settings;

    @Autowired
    TokenService tokens;

    @Autowired
    TokenActionService actions;

    @Autowired
    QueueDayService days;

    @Autowired
    QueueQueryService queries;

    @Autowired
    ClinicAdminService clinicAdmin;

    @Autowired
    DoctorAdminService doctorAdmin;

    @Autowired
    QueueAdminService queueAdmin;

    @Autowired
    JdbcClient jdbc;

    private record Fixture(StaffPrincipal admin, UUID queue) {}

    Fixture mine;
    Fixture other;

    @BeforeEach
    void setUp() {
        mine = clinic();
        other = clinic();
    }

    private Fixture clinic() {
        String slug = "set-" + UUID.randomUUID().toString().substring(0, 8);
        UUID clinicId = clinicAdmin
                .createClinic(PLATFORM, new NewClinic(slug, "Clinic", "Asia/Kolkata", "adm-" + slug, "s3cret-pass"))
                .id();
        StaffPrincipal admin = new StaffPrincipal(UUID.randomUUID(), "admin", StaffRole.CLINIC_ADMIN, clinicId, null);
        UUID doctor =
                doctorAdmin.create(admin, new DoctorDetails("Dr. S", null)).id();
        UUID queue = queueAdmin
                .create(admin, "q", new QueueDetails("Q", QueueMode.SINGLE, QrMode.STATIC, "A", Set.of(doctor)))
                .queue()
                .id();
        days.open(admin, queue);
        return new Fixture(admin, queue);
    }

    private IssuedToken walkIn(Fixture clinic, Priority priority) {
        return tokens.issueWalkIn(
                clinic.admin(), clinic.queue(), new WalkInRequest("Patient", null, VisitType.NEW, priority, null));
    }

    private String stored(Fixture clinic) {
        return jdbc.sql("SELECT settings::text FROM clinic WHERE id = ?")
                .param(clinic.admin().clinicId())
                .query(String.class)
                .single();
    }

    @Test
    void onlyWhatWasChosenIsStoredAndClearingItGoesBackToThePlatform() {
        assertThat(settings.get(mine.admin())).isEqualTo(ClinicSettings.NONE);
        assertThat(stored(mine)).isEqualTo("{}");

        ClinicSettings chosen = new ClinicSettings(null, 0, null, null, null, null, null);
        settings.update(mine.admin(), chosen);
        assertThat(settings.get(mine.admin())).isEqualTo(chosen);
        assertThat(stored(mine)).isEqualTo("{\"noShowGraceMinutes\": 0}");

        settings.update(mine.admin(), ClinicSettings.NONE);
        assertThat(stored(mine)).isEqualTo("{}");
    }

    @Test
    void aSettingThisVersionDoesNotKnowIsIgnored() {
        jdbc.sql("UPDATE clinic SET settings = '{\"maxOpenTokens\": 5, \"fromTheFuture\": true}' WHERE id = ?")
                .param(mine.admin().clinicId())
                .update();
        assertThat(settings.get(mine.admin()).maxOpenTokens()).isEqualTo(5);
    }

    @Test
    void theCapOnOpenTokensAppliesToThisClinicOnly() {
        settings.update(mine.admin(), new ClinicSettings(null, null, null, null, 1, null, null));
        walkIn(mine, Priority.NORMAL);
        assertThatThrownBy(() -> walkIn(mine, Priority.NORMAL)).isInstanceOf(QueueFullException.class);

        walkIn(other, Priority.NORMAL);
        assertThat(walkIn(other, Priority.NORMAL).created()).isTrue();
    }

    @Test
    void withoutAGracePeriodACalledPatientCanBeANoShowAtOnce() {
        settings.update(mine.admin(), new ClinicSettings(null, 0, null, null, null, null, null));
        UUID called = walkIn(mine, Priority.NORMAL).tokenId();
        actions.callNext(mine.admin(), mine.queue(), null);
        assertThat(actions.noShow(mine.admin(), called, false).status()).isEqualTo(TokenStatus.NO_SHOW);

        UUID elsewhere = walkIn(other, Priority.NORMAL).tokenId();
        actions.callNext(other.admin(), other.queue(), null);
        assertThatThrownBy(() -> actions.noShow(other.admin(), elsewhere, false))
                .isInstanceOf(GraceNotElapsedException.class);
    }

    /** The order patients see and the order call-next uses must change together. */
    @Test
    void theShownOrderAndCallNextFollowTheSamePriorityLimit() {
        settings.update(mine.admin(), new ClinicSettings(null, null, null, 1, null, null, null));
        UUID normal = walkIn(mine, Priority.NORMAL).tokenId();
        UUID first = walkIn(mine, Priority.PRIORITY).tokenId();
        UUID second = walkIn(mine, Priority.PRIORITY).tokenId();

        assertThat(queries.board(mine.admin(), mine.queue()).waiting())
                .extracting(StaffTokenView::id)
                .containsExactly(first, normal, second);
        for (UUID expected : new UUID[] {first, normal, second}) {
            assertThat(actions.callNext(mine.admin(), mine.queue(), null).id()).isEqualTo(expected);
        }
    }

    @Test
    void valuesOutsideTheLimitsAreRefusedAndNothingIsSaved() {
        assertThatThrownBy(() ->
                        settings.update(mine.admin(), new ClinicSettings(null, null, null, null, 100_000, null, null)))
                .isInstanceOf(ConstraintViolationException.class);
        assertThat(stored(mine)).isEqualTo("{}");
    }

    @Test
    void onlyTheClinicAdminMaySeeOrChangeThem() {
        for (StaffRole role : new StaffRole[] {StaffRole.RECEPTIONIST, StaffRole.DOCTOR}) {
            StaffPrincipal caller = new StaffPrincipal(
                    UUID.randomUUID(), "u", role, mine.admin().clinicId(), null);
            assertThatThrownBy(() -> settings.get(caller)).isInstanceOf(ForbiddenException.class);
            assertThatThrownBy(() -> settings.update(caller, ClinicSettings.NONE))
                    .isInstanceOf(ForbiddenException.class);
        }
    }
}
