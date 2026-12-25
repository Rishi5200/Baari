package com.baari.clinic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.baari.AbstractIntegrationTest;
import com.baari.clinic.internal.ServiceQueueRepository;
import com.baari.clinic.internal.StaffUserRepository;
import com.baari.common.DuplicateException;
import com.baari.common.ForbiddenException;
import com.baari.common.InvalidRequestException;
import com.baari.common.NotFoundException;
import com.baari.common.Secrets;
import jakarta.validation.ConstraintViolationException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The admin services against real Postgres: role rules (403), tenant isolation (404) and the
 * business rules. HTTP-level checks follow once login exists. Each test rolls back.
 */
@Transactional
class ClinicAdminServicesIT extends AbstractIntegrationTest {

    private static final StaffPrincipal PLATFORM =
            new StaffPrincipal(UUID.randomUUID(), "platform", StaffRole.PLATFORM_ADMIN, null, null);

    @Autowired
    ClinicAdminService clinicAdmin;

    @Autowired
    DoctorAdminService doctorAdmin;

    @Autowired
    QueueAdminService queueAdmin;

    @Autowired
    QueueDirectory directory;

    @Autowired
    StaffAdminService staffAdmin;

    @Autowired
    StaffUserRepository staffRepository;

    @Autowired
    ServiceQueueRepository queueRepository;

    @Autowired
    PasswordEncoder passwordEncoder;

    // Clinic A with one doctor and principals for every role; clinic B with its own admin.
    ClinicView clinicA;
    ClinicView clinicB;
    StaffPrincipal adminA;
    StaffPrincipal receptionistA;
    StaffPrincipal doctorUserA;
    StaffPrincipal adminB;
    DoctorView doctorA;

    private static String unique(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    private ClinicView newClinic(String adminUsername) {
        return clinicAdmin.createClinic(
                PLATFORM, new NewClinic(unique("clinic"), "Clinic", "Asia/Kolkata", adminUsername, "s3cret-pass"));
    }

    private static StaffPrincipal principal(StaffRole role, UUID clinicId, UUID doctorId) {
        return new StaffPrincipal(UUID.randomUUID(), "u", role, clinicId, doctorId);
    }

    private static QueueDetails pool(Set<UUID> doctorIds) {
        return new QueueDetails("General", QueueMode.POOL, QrMode.STATIC, "A", doctorIds);
    }

    @BeforeEach
    void setUp() {
        clinicA = newClinic(unique("admin-a"));
        clinicB = newClinic(unique("admin-b"));
        adminA = principal(StaffRole.CLINIC_ADMIN, clinicA.id(), null);
        adminB = principal(StaffRole.CLINIC_ADMIN, clinicB.id(), null);
        doctorA = doctorAdmin.create(adminA, new DoctorDetails("Dr. Sharma", "Room 1"));
        receptionistA = principal(StaffRole.RECEPTIONIST, clinicA.id(), null);
        doctorUserA = principal(StaffRole.DOCTOR, clinicA.id(), doctorA.id());
    }

    @Nested
    class Clinics {

        @Test
        void createClinicAlsoCreatesHashedClinicAdmin() {
            String username = unique("owner");
            ClinicView clinic = newClinic(username);

            var admin = staffRepository.findByUsername(username).orElseThrow();
            assertThat(admin.getClinicId()).isEqualTo(clinic.id());
            assertThat(admin.getRole()).isEqualTo(StaffRole.CLINIC_ADMIN);
            assertThat(admin.getPasswordHash()).isNotEqualTo("s3cret-pass").startsWith("$2");
            assertThat(passwordEncoder.matches("s3cret-pass", admin.getPasswordHash()))
                    .isTrue();
        }

        @Test
        void onlyPlatformAdminCreatesClinics() {
            var request = new NewClinic(unique("c"), "C", "Asia/Kolkata", unique("x"), "s3cret-pass");

            assertThatThrownBy(() -> clinicAdmin.createClinic(adminA, request)).isInstanceOf(ForbiddenException.class);
            assertThatThrownBy(() -> clinicAdmin.listClinics(receptionistA)).isInstanceOf(ForbiddenException.class);
        }

        @Test
        void rejectsDuplicateSlugUnknownZoneAndBadInput() {
            assertThatThrownBy(() -> clinicAdmin.createClinic(
                            PLATFORM, new NewClinic(clinicA.slug(), "C", "Asia/Kolkata", unique("x"), "s3cret-pass")))
                    .isInstanceOf(DuplicateException.class);
            assertThatThrownBy(() -> clinicAdmin.createClinic(
                            PLATFORM, new NewClinic(unique("c"), "C", "Mars/Olympus", unique("x"), "s3cret-pass")))
                    .isInstanceOf(InvalidRequestException.class);
            // Bean Validation runs on the service itself, not only in controllers.
            assertThatThrownBy(() -> clinicAdmin.createClinic(
                            PLATFORM, new NewClinic("Not A Slug", "C", "Asia/Kolkata", unique("x"), "short")))
                    .isInstanceOf(ConstraintViolationException.class);
        }

        @Test
        void staffSeeOnlyTheirOwnClinic() {
            assertThat(clinicAdmin.myClinic(receptionistA).id()).isEqualTo(clinicA.id());
            assertThat(clinicAdmin.myClinic(adminB).id()).isEqualTo(clinicB.id());
        }
    }

    @Nested
    class RoleRules {

        @Test
        void theFrontDeskManagesDoctorsAndQueues() {
            var added = doctorAdmin.create(receptionistA, new DoctorDetails("Dr. New", null));
            doctorAdmin.update(receptionistA, added.id(), new DoctorDetails("Dr. Newer", "Room 9"));
            doctorAdmin.setActive(receptionistA, added.id(), false);
            var queue = queueAdmin
                    .create(receptionistA, "evening", pool(Set.of(doctorA.id())))
                    .queue();
            queueAdmin.update(receptionistA, queue.id(), pool(Set.of()));

            assertThat(doctorAdmin.get(adminA, added.id()).name()).isEqualTo("Dr. Newer");
            assertThat(doctorAdmin.get(adminA, added.id()).active()).isFalse();
            assertThat(queueAdmin.get(adminA, queue.id()).doctorIds()).isEmpty();
        }

        @Test
        void doctorsAndThePlatformAdminCannotManageDoctors() {
            var details = new DoctorDetails("Dr. New", null);
            for (StaffPrincipal p : new StaffPrincipal[] {doctorUserA, PLATFORM}) {
                assertThatThrownBy(() -> doctorAdmin.create(p, details)).isInstanceOf(ForbiddenException.class);
                assertThatThrownBy(() -> doctorAdmin.update(p, doctorA.id(), details))
                        .isInstanceOf(ForbiddenException.class);
                assertThatThrownBy(() -> doctorAdmin.setActive(p, doctorA.id(), false))
                        .isInstanceOf(ForbiddenException.class);
            }
        }

        @Test
        void receptionistAndDoctorCannotManageStaff() {
            var request = new NewStaffUser(unique("rec"), "s3cret-pass", StaffRole.RECEPTIONIST, null);
            for (StaffPrincipal p : new StaffPrincipal[] {receptionistA, doctorUserA, PLATFORM}) {
                assertThatThrownBy(() -> staffAdmin.create(p, request)).isInstanceOf(ForbiddenException.class);
                assertThatThrownBy(() -> staffAdmin.list(p)).isInstanceOf(ForbiddenException.class);
            }
        }

        @Test
        void doctorsAndThePlatformAdminCannotManageQueues() {
            UUID queueA =
                    queueAdmin.create(adminA, "general", pool(Set.of())).queue().id();
            for (StaffPrincipal p : new StaffPrincipal[] {doctorUserA, PLATFORM}) {
                assertThatThrownBy(() -> queueAdmin.create(p, unique("q"), pool(Set.of())))
                        .isInstanceOf(ForbiddenException.class);
                assertThatThrownBy(() -> queueAdmin.update(p, queueA, pool(Set.of())))
                        .isInstanceOf(ForbiddenException.class);
                assertThatThrownBy(() -> queueAdmin.setActive(p, queueA, false)).isInstanceOf(ForbiddenException.class);
                assertThatThrownBy(() -> queueAdmin.renewDisplayKey(p, queueA)).isInstanceOf(ForbiddenException.class);
            }
        }

        @Test
        void onlyTheClinicAdminChangesTheClinicsDetails() {
            var details = new ClinicDetails("New name", " Sector 22 ", "");
            for (StaffPrincipal p : new StaffPrincipal[] {receptionistA, doctorUserA, PLATFORM}) {
                assertThatThrownBy(() -> clinicAdmin.updateMyClinic(p, details)).isInstanceOf(ForbiddenException.class);
            }

            clinicAdmin.updateMyClinic(adminA, details);

            assertThat(clinicAdmin.myClinic(adminA))
                    .extracting(ClinicView::name, ClinicView::address, ClinicView::phone)
                    .containsExactly("New name", "Sector 22", null);
            assertThat(clinicAdmin.myClinic(adminB).name()).isEqualTo("Clinic");
        }

        @Test
        void allClinicStaffCanReadDoctorsAndQueues() {
            queueAdmin.create(adminA, "general", pool(Set.of(doctorA.id())));

            for (StaffPrincipal p : new StaffPrincipal[] {adminA, receptionistA, doctorUserA}) {
                assertThat(doctorAdmin.list(p)).extracting(DoctorView::id).containsExactly(doctorA.id());
                assertThat(queueAdmin.list(p))
                        .extracting(ServiceQueueView::slug)
                        .containsExactly("general");
            }
        }
    }

    @Nested
    class Profiles {

        @Test
        void profileHoursAndDaysOffAreStoredAndCanBeClearedAgain() {
            var hours = new WorkingHours(
                    List.of(new WorkingHours.Session(DayOfWeek.MONDAY, LocalTime.of(9, 30), LocalTime.of(13, 30))));
            var profile = new DoctorProfile("Child specialist", "DCH", List.of("Fever", "Vaccination"), "Kind.", 500);
            var off = new DaysOff(LocalDate.of(2026, 12, 26), LocalDate.of(2026, 12, 28));

            doctorAdmin.update(adminA, doctorA.id(), new DoctorDetails("Dr. Gill", null, hours, profile, off));
            DoctorView saved = doctorAdmin.get(adminA, doctorA.id());
            assertThat(saved.profile()).isEqualTo(profile);
            assertThat(saved.hours()).isEqualTo(hours);
            assertThat(saved.daysOff()).isEqualTo(off);

            doctorAdmin.update(adminA, doctorA.id(), new DoctorDetails("Dr. Gill", null));
            assertThat(doctorAdmin.get(adminA, doctorA.id()).profile()).isEqualTo(DoctorProfile.NONE);
            assertThat(doctorAdmin.get(adminA, doctorA.id()).daysOff()).isNull();
        }

        @Test
        void aProfileOutsideTheLimitsIsRefused() {
            var free = new DoctorProfile(null, null, List.of(), null, -1);
            var essay = new DoctorProfile(null, null, List.of(), "x".repeat(401), null);
            for (DoctorProfile wrong : List.of(free, essay)) {
                assertThatThrownBy(() -> doctorAdmin.create(
                                adminA, new DoctorDetails("Dr. X", null, WorkingHours.NONE, wrong, null)))
                        .isInstanceOf(ConstraintViolationException.class);
            }
        }
    }

    @Nested
    class TenantIsolation {

        @Test
        void otherClinicsDoctorIsNotFound() {
            assertThatThrownBy(() -> doctorAdmin.get(adminB, doctorA.id())).isInstanceOf(NotFoundException.class);
            assertThatThrownBy(() -> doctorAdmin.update(adminB, doctorA.id(), new DoctorDetails("Hijacked", null)))
                    .isInstanceOf(NotFoundException.class);
            assertThatThrownBy(() -> doctorAdmin.setActive(adminB, doctorA.id(), false))
                    .isInstanceOf(NotFoundException.class);
            assertThat(doctorAdmin.list(adminB)).isEmpty();
        }

        @Test
        void otherClinicsQueueIsNotFound() {
            UUID queueA =
                    queueAdmin.create(adminA, "general", pool(Set.of())).queue().id();

            assertThatThrownBy(() -> queueAdmin.get(adminB, queueA)).isInstanceOf(NotFoundException.class);
            assertThatThrownBy(() -> queueAdmin.update(adminB, queueA, pool(Set.of())))
                    .isInstanceOf(NotFoundException.class);
            assertThatThrownBy(() -> queueAdmin.setActive(adminB, queueA, false))
                    .isInstanceOf(NotFoundException.class);
            assertThatThrownBy(() -> queueAdmin.renewDisplayKey(adminB, queueA)).isInstanceOf(NotFoundException.class);
            assertThat(queueAdmin.list(adminB)).isEmpty();
        }

        @Test
        void otherClinicsStaffUserIsNotFound() {
            UUID userA = staffAdmin
                    .create(adminA, new NewStaffUser(unique("rec"), "s3cret-pass", StaffRole.RECEPTIONIST, null))
                    .id();

            assertThatThrownBy(() -> staffAdmin.get(adminB, userA)).isInstanceOf(NotFoundException.class);
            assertThatThrownBy(() -> staffAdmin.setEnabled(adminB, userA, false))
                    .isInstanceOf(NotFoundException.class);
            assertThatThrownBy(() -> staffAdmin.resetPassword(adminB, userA, "new-pass-123"))
                    .isInstanceOf(NotFoundException.class);
            assertThatThrownBy(() -> staffAdmin.changeRole(adminB, userA, StaffRole.CLINIC_ADMIN, null))
                    .isInstanceOf(NotFoundException.class);
        }

        @Test
        void cannotLinkAnotherClinicsDoctor() {
            assertThatThrownBy(() -> queueAdmin.create(adminB, "general", pool(Set.of(doctorA.id()))))
                    .isInstanceOf(NotFoundException.class);
            assertThatThrownBy(() -> staffAdmin.create(
                            adminB, new NewStaffUser(unique("doc"), "s3cret-pass", StaffRole.DOCTOR, doctorA.id())))
                    .isInstanceOf(NotFoundException.class);
        }
    }

    @Nested
    class Queues {

        @Test
        void displayKeyIsReturnedOnceAndOnlyItsHashIsStored() {
            CreatedQueue created = queueAdmin.create(adminA, "dr-sharma", pool(Set.of(doctorA.id())));

            var stored = queueRepository.findById(created.queue().id()).orElseThrow();
            assertThat(stored.getDisplayKeyHash())
                    .isEqualTo(Secrets.sha256Hex(created.displayKey()))
                    .isNotEqualTo(created.displayKey());
            assertThat(stored.getQrSecret()).hasSize(32);
            assertThat(created.queue().doctorIds()).containsExactly(doctorA.id());
        }

        @Test
        void aNewDisplayKeyReplacesTheOldOne() {
            CreatedQueue created = queueAdmin.create(adminA, "general", pool(Set.of()));
            UUID id = created.queue().id();

            CreatedQueue renewed = queueAdmin.renewDisplayKey(adminA, id);

            assertThat(directory.displayKeyMatches(id, created.displayKey())).isFalse();
            assertThat(directory.displayKeyMatches(id, renewed.displayKey())).isTrue();
        }

        @Test
        void singleQueueHasAtMostOneDoctor() {
            DoctorView second = doctorAdmin.create(adminA, new DoctorDetails("Dr. Kaur", null));
            var details =
                    new QueueDetails("Dr", QueueMode.SINGLE, QrMode.STATIC, "A", Set.of(doctorA.id(), second.id()));

            assertThatThrownBy(() -> queueAdmin.create(adminA, "dr", details))
                    .isInstanceOf(InvalidRequestException.class);
        }

        @Test
        void slugIsUniqueWithinClinic() {
            queueAdmin.create(adminA, "general", pool(Set.of()));

            assertThatThrownBy(() -> queueAdmin.create(adminA, "general", pool(Set.of())))
                    .isInstanceOf(DuplicateException.class);
            queueAdmin.create(adminB, "general", pool(Set.of())); // other clinic: fine
        }

        /**
         * A double click on "Add queue": one queue, and a plain answer for the others. Not rolled back
         * like the other tests, because the parallel requests must see the clinic.
         */
        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        void theSameNewQueueSentSeveralTimesAtOnceIsCreatedOnce() throws Exception {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<CreatedQueue>> answers = new ArrayList<>();
            try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
                for (int i = 0; i < 8; i++) {
                    answers.add(executor.submit(() -> {
                        start.await();
                        return queueAdmin.create(adminA, "race", pool(Set.of()));
                    }));
                }
                start.countDown();
            }

            assertThat(answers)
                    .filteredOn(a -> a.state() == Future.State.SUCCESS)
                    .hasSize(1);
            assertThat(answers)
                    .filteredOn(a -> a.state() == Future.State.FAILED)
                    .hasSize(7)
                    .allSatisfy(a -> assertThat(a.exceptionNow()).isInstanceOf(DuplicateException.class));
        }

        @Test
        void updateReplacesDetailsAndDoctors() {
            UUID id = queueAdmin
                    .create(adminA, "general", pool(Set.of(doctorA.id())))
                    .queue()
                    .id();

            ServiceQueueView updated = queueAdmin.update(
                    adminA, id, new QueueDetails("Walk-ins", QueueMode.POOL, QrMode.ROTATING, "B", Set.of()));

            assertThat(updated.name()).isEqualTo("Walk-ins");
            assertThat(updated.qrMode()).isEqualTo(QrMode.ROTATING);
            assertThat(updated.displayCodePrefix()).isEqualTo("B");
            assertThat(updated.doctorIds()).isEmpty();
        }
    }

    @Nested
    class Staff {

        @Test
        void clinicAdminCannotGrantPlatformAdmin() {
            assertThatThrownBy(() -> staffAdmin.create(
                            adminA, new NewStaffUser(unique("evil"), "s3cret-pass", StaffRole.PLATFORM_ADMIN, null)))
                    .isInstanceOf(ForbiddenException.class);
        }

        @Test
        void doctorLoginMustLinkToDoctorAndOthersMustNot() {
            assertThatThrownBy(() -> staffAdmin.create(
                            adminA, new NewStaffUser(unique("doc"), "s3cret-pass", StaffRole.DOCTOR, null)))
                    .isInstanceOf(InvalidRequestException.class);
            assertThatThrownBy(() -> staffAdmin.create(
                            adminA,
                            new NewStaffUser(unique("rec"), "s3cret-pass", StaffRole.RECEPTIONIST, doctorA.id())))
                    .isInstanceOf(InvalidRequestException.class);

            StaffUserView doc = staffAdmin.create(
                    adminA, new NewStaffUser(unique("doc"), "s3cret-pass", StaffRole.DOCTOR, doctorA.id()));
            assertThat(doc.doctorId()).isEqualTo(doctorA.id());
        }

        @Test
        void usernameIsUniqueAcrossClinics() {
            String username = unique("rec");
            staffAdmin.create(adminA, new NewStaffUser(username, "s3cret-pass", StaffRole.RECEPTIONIST, null));

            assertThatThrownBy(() -> staffAdmin.create(
                            adminB, new NewStaffUser(username, "s3cret-pass", StaffRole.RECEPTIONIST, null)))
                    .isInstanceOf(DuplicateException.class);
        }

        @Test
        void changeRoleDisableAndResetPassword() {
            UUID id = staffAdmin
                    .create(adminA, new NewStaffUser(unique("rec"), "s3cret-pass", StaffRole.RECEPTIONIST, null))
                    .id();

            assertThat(staffAdmin
                            .changeRole(adminA, id, StaffRole.DOCTOR, doctorA.id())
                            .role())
                    .isEqualTo(StaffRole.DOCTOR);
            assertThat(staffAdmin.setEnabled(adminA, id, false).enabled()).isFalse();

            staffAdmin.resetPassword(adminA, id, "brand-new-pass");
            assertThat(passwordEncoder.matches(
                            "brand-new-pass",
                            staffRepository.findById(id).orElseThrow().getPasswordHash()))
                    .isTrue();
        }

        // --- last-admin guard (ADR 0009 item 1) ---

        private UUID onlyAdminOfClinicA() {
            return staffAdmin.list(adminA).stream()
                    .filter(u -> u.role() == StaffRole.CLINIC_ADMIN)
                    .findFirst()
                    .orElseThrow()
                    .id();
        }

        @Test
        void theLastActiveAdminCanBeNeitherDisabledNorDemoted() {
            UUID only = onlyAdminOfClinicA();

            assertThatThrownBy(() -> staffAdmin.setEnabled(adminA, only, false))
                    .isInstanceOf(LastAdminException.class)
                    .hasMessageContaining("last active admin");
            assertThatThrownBy(() -> staffAdmin.changeRole(adminA, only, StaffRole.RECEPTIONIST, null))
                    .isInstanceOf(LastAdminException.class);
            assertThat(staffRepository.findById(only).orElseThrow().isEnabled()).isTrue();
        }

        @Test
        void withASecondAdminTheFirstCanBeDisabledButNobodyCanLockThemselvesOut() {
            UUID first = onlyAdminOfClinicA();
            UUID second = staffAdmin
                    .create(adminA, new NewStaffUser(unique("adm"), "s3cret-pass", StaffRole.CLINIC_ADMIN, null))
                    .id();
            StaffPrincipal secondHimself =
                    new StaffPrincipal(second, "second", StaffRole.CLINIC_ADMIN, clinicA.id(), null);

            assertThatThrownBy(() -> staffAdmin.setEnabled(secondHimself, second, false))
                    .isInstanceOf(LastAdminException.class)
                    .hasMessageContaining("your own");
            assertThat(staffAdmin.setEnabled(secondHimself, first, false).enabled())
                    .isFalse();
            // now the second is the last one again
            assertThatThrownBy(() -> staffAdmin.changeRole(adminA, second, StaffRole.RECEPTIONIST, null))
                    .isInstanceOf(LastAdminException.class);
        }
    }
}
