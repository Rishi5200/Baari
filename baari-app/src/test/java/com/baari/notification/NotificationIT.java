package com.baari.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.baari.AbstractIntegrationTest;
import com.baari.clinic.ClinicAdminService;
import com.baari.clinic.ClinicSettings;
import com.baari.clinic.ClinicSettingsService;
import com.baari.clinic.ClinicView;
import com.baari.clinic.DoctorAdminService;
import com.baari.clinic.DoctorDetails;
import com.baari.clinic.NewClinic;
import com.baari.clinic.QrMode;
import com.baari.clinic.QueueAdminService;
import com.baari.clinic.QueueDetails;
import com.baari.clinic.QueueMode;
import com.baari.clinic.StaffPrincipal;
import com.baari.clinic.StaffRole;
import com.baari.clinic.WorkingHours;
import com.baari.events.EventHeaders;
import com.baari.events.EventTopics;
import com.baari.queue.IssuedToken;
import com.baari.queue.JoinRequest;
import com.baari.queue.PatientLanguage;
import com.baari.queue.Priority;
import com.baari.queue.QueueDayService;
import com.baari.queue.TokenActionService;
import com.baari.queue.TokenService;
import com.baari.queue.VisitType;
import com.baari.queue.WalkInRequest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.TestPropertySource;

/**
 * Notification planning and dispatch against real Postgres and Kafka (PLAN §11.3, §11.4, §12
 * Phase 5). The scheduled dispatcher is turned off so tests decide when a batch is sent; planning
 * still runs from the real Kafka events. A recording channel stands in for a messaging service.
 */
@Import(NotificationIT.TestChannelConfig.class)
@TestPropertySource(
        properties = {
            "baari.notifications.dispatch-delay-ms=3600000",
            "baari.notifications.log-enabled=false",
            "spring.kafka.listener.auto-startup=true",
            "baari.events.group-prefix=notification-it-"
        })
class NotificationIT extends AbstractIntegrationTest {

    private static final StaffPrincipal PLATFORM =
            new StaffPrincipal(UUID.randomUUID(), "platform", StaffRole.PLATFORM_ADMIN, null, null);

    /** Records what it sends, and can be told to fail for a given token. */
    static class RecordingChannel implements NotificationChannel {
        final List<String> sent = new CopyOnWriteArrayList<>();
        final Map<UUID, AtomicInteger> failuresLeft = new ConcurrentHashMap<>();

        @Override
        public String name() {
            return "TEST";
        }

        @Override
        public boolean canReach(UUID tokenId) {
            return true;
        }

        @Override
        public void send(UUID tokenId, String text) {
            AtomicInteger left = failuresLeft.get(tokenId);
            if (left != null && left.getAndUpdate(n -> Math.max(0, n - 1)) > 0) {
                throw new IllegalStateException("channel is down");
            }
            sent.add(tokenId + "|" + text);
        }

        List<String> sentTo(UUID tokenId) {
            return sent.stream()
                    .filter(s -> s.startsWith(tokenId + "|"))
                    .map(s -> s.substring(s.indexOf('|') + 1))
                    .toList();
        }
    }

    @TestConfiguration
    static class TestChannelConfig {
        @Bean
        RecordingChannel recordingChannel() {
            return new RecordingChannel();
        }
    }

    @Autowired
    RecordingChannel channel;

    @Autowired
    NotificationDispatcher dispatcher;

    @Autowired
    NotificationPlanner planner;

    @Autowired
    TokenService tokens;

    @Autowired
    TokenActionService actions;

    @Autowired
    QueueDayService days;

    @Autowired
    ClinicAdminService clinicAdmin;

    @Autowired
    ClinicSettingsService settings;

    @Autowired
    DoctorAdminService doctorAdmin;

    @Autowired
    QueueAdminService queueAdmin;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    KafkaTemplate<String, String> kafka;

    StaffPrincipal admin;
    StaffPrincipal receptionist;
    StaffPrincipal doctor;
    UUID queue;

    @BeforeEach
    void setUp() {
        ClinicView clinic = clinicAdmin.createClinic(
                PLATFORM,
                new NewClinic(
                        "clinic-" + UUID.randomUUID().toString().substring(0, 8),
                        "Clinic",
                        "Asia/Kolkata",
                        "admin-" + UUID.randomUUID().toString().substring(0, 8),
                        "s3cret-pass"));
        admin = new StaffPrincipal(UUID.randomUUID(), "admin", StaffRole.CLINIC_ADMIN, clinic.id(), null);
        receptionist = new StaffPrincipal(UUID.randomUUID(), "rec", StaffRole.RECEPTIONIST, clinic.id(), null);
        UUID doctorId =
                doctorAdmin.create(admin, new DoctorDetails("Dr. Sharma", null)).id();
        doctor = new StaffPrincipal(UUID.randomUUID(), "doc", StaffRole.DOCTOR, clinic.id(), doctorId);
        queue = queueAdmin
                .create(
                        admin,
                        "dr-sharma",
                        new QueueDetails("Dr. Sharma", QueueMode.SINGLE, QrMode.STATIC, "A", Set.of(doctorId)))
                .queue()
                .id();
        days.open(admin, queue);
    }

    private IssuedToken walkIn() {
        return tokens.issueWalkIn(
                receptionist, queue, new WalkInRequest("Patient", null, VisitType.NEW, Priority.NORMAL, null));
    }

    private int rows(UUID tokenId, String kind) {
        return jdbc.sql("SELECT count(*) FROM notification WHERE token_id = ? AND kind = ? AND channel = 'TEST'")
                .param(tokenId)
                .param(kind)
                .query(Integer.class)
                .single();
    }

    private String status(UUID tokenId, String kind) {
        return jdbc.sql("SELECT status FROM notification WHERE token_id = ? AND kind = ? AND channel = 'TEST'")
                .param(tokenId)
                .param(kind)
                .query(String.class)
                .single();
    }

    /**
     * Sends everything due, batch after batch. The planner's consumer group starts at the beginning
     * of the topic, so in a full build it first plans rows for the events of every earlier test
     * class; one batch may hold only those. A retried row is due again only after its backoff, so
     * draining never makes extra attempts. An empty batch is not the end: the planner locks a row it
     * plans again for a moment, and the dispatcher passes over locked rows.
     */
    private void dispatchAll() {
        await().atMost(Duration.ofSeconds(30)).until(() -> {
            while (dispatcher.dispatchDue() > 0) {
                // next batch
            }
            return dueRows() == 0;
        });
    }

    private int dueRows() {
        return jdbc.sql("""
                        SELECT count(*) FROM notification
                         WHERE channel = 'TEST' AND status = 'PENDING' AND next_attempt_at <= ?
                        """)
                .param(OffsetDateTime.now(ZoneOffset.UTC))
                .query(Integer.class)
                .single();
    }

    private void awaitPlanned(UUID tokenId, String kind) {
        await().atMost(Duration.ofSeconds(30)).until(() -> rows(tokenId, kind) == 1);
    }

    @Test
    void patientsWithinThreePlacesAreToldToComeBackAndTheCalledPatientIsToldItIsTheirTurn() {
        IssuedToken first = walkIn();
        IssuedToken second = walkIn();
        IssuedToken third = walkIn();
        IssuedToken fourth = walkIn();

        awaitPlanned(first.tokenId(), "NEAR_TURN");
        awaitPlanned(second.tokenId(), "NEAR_TURN");
        awaitPlanned(third.tokenId(), "NEAR_TURN");
        assertThat(rows(fourth.tokenId(), "NEAR_TURN"))
                .as("fourth is 4th in line")
                .isZero();

        dispatchAll();
        assertThat(channel.sentTo(first.tokenId())).singleElement().satisfies(text -> {
            assertThat(text).contains(first.displayCode());
            assertThat(text).contains("0 patients ahead");
            assertThat(text).contains("Please return to the clinic");
        });
        assertThat(channel.sentTo(third.tokenId()))
                .singleElement()
                .satisfies(text -> assertThat(text).contains("2 patients ahead"));

        actions.callNext(doctor, queue, null);
        awaitPlanned(first.tokenId(), "CALLED");
        awaitPlanned(fourth.tokenId(), "NEAR_TURN"); // the line moved up
        dispatchAll();

        assertThat(channel.sentTo(first.tokenId())).anyMatch(t -> t.contains("it is your turn"));
        assertThat(status(first.tokenId(), "CALLED")).isEqualTo("SENT");
        assertThat(channel.sentTo(fourth.tokenId()))
                .singleElement()
                .satisfies(text -> assertThat(text).contains(fourth.displayCode()));
    }

    @Test
    void aComeBackMessageIsSkippedWhenThePatientIsNoLongerWaiting() {
        IssuedToken first = walkIn();
        IssuedToken second = walkIn();
        awaitPlanned(first.tokenId(), "NEAR_TURN");
        awaitPlanned(second.tokenId(), "NEAR_TURN");

        actions.cancel(receptionist, first.tokenId());
        dispatchAll();

        assertThat(status(first.tokenId(), "NEAR_TURN")).isEqualTo("SKIPPED");
        assertThat(channel.sentTo(first.tokenId())).isEmpty();
        assertThat(status(second.tokenId(), "NEAR_TURN")).isEqualTo("SENT");
    }

    @Test
    void aFailingChannelIsRetriedWithBackoffAndMarkedFailedAfterFiveAttempts() {
        IssuedToken only = walkIn();
        channel.failuresLeft.put(only.tokenId(), new AtomicInteger(5));
        awaitPlanned(only.tokenId(), "NEAR_TURN");

        dispatchAll();

        assertThat(status(only.tokenId(), "NEAR_TURN")).isEqualTo("PENDING");
        assertThat(jdbc.sql("""
                                SELECT attempts = 1 AND next_attempt_at > now() + interval '20 seconds' AND last_error IS NOT NULL
                                  FROM notification WHERE token_id = ? AND kind = 'NEAR_TURN' AND channel = 'TEST'
                                """).param(only.tokenId()).query(Boolean.class).single())
                .as("one attempt, retry about 30 s later, error kept")
                .isTrue();

        for (int attempt = 2; attempt <= 5; attempt++) {
            makeDueNow(only.tokenId());
            dispatchAll();
        }

        assertThat(status(only.tokenId(), "NEAR_TURN")).isEqualTo("FAILED");
        assertThat(jdbc.sql(
                                "SELECT attempts FROM notification WHERE token_id = ? AND kind = 'NEAR_TURN' AND channel = 'TEST'")
                        .param(only.tokenId())
                        .query(Integer.class)
                        .single())
                .isEqualTo(5);
        assertThat(channel.sentTo(only.tokenId())).isEmpty();
    }

    @Test
    void aFailureThatClearsUpIsDeliveredOnTheRetry() {
        IssuedToken only = walkIn();
        channel.failuresLeft.put(only.tokenId(), new AtomicInteger(1));
        awaitPlanned(only.tokenId(), "NEAR_TURN");

        dispatchAll();
        assertThat(status(only.tokenId(), "NEAR_TURN")).isEqualTo("PENDING");
        makeDueNow(only.tokenId());
        dispatchAll();

        assertThat(status(only.tokenId(), "NEAR_TURN")).isEqualTo("SENT");
        assertThat(channel.sentTo(only.tokenId())).hasSize(1);
    }

    @Test
    void theSameEventDeliveredTwiceCreatesAndSendsOneNotification() {
        IssuedToken first = walkIn();
        actions.callNext(doctor, queue, null);
        awaitPlanned(first.tokenId(), "CALLED");

        UUID eventId = jdbc.sql("""
                                SELECT id FROM outbox_event
                                 WHERE event_type = 'TokenCalled' AND payload->>'tokenId' = ?
                                """)
                .param(first.tokenId().toString())
                .query(UUID.class)
                .single();
        String payload = jdbc.sql("SELECT CAST(payload AS text) FROM outbox_event WHERE id = ?")
                .param(eventId)
                .query(String.class)
                .single();
        ProducerRecord<String, String> again = new ProducerRecord<>(EventTopics.QUEUE_EVENTS, "again", payload);
        again.headers().add(EventHeaders.EVENT_ID, eventId.toString().getBytes(StandardCharsets.UTF_8));
        again.headers().add(EventHeaders.EVENT_TYPE, "TokenCalled".getBytes(StandardCharsets.UTF_8));
        kafka.send(again).join();
        // A later event proves the planner got past the duplicate.
        IssuedToken later = walkIn();
        awaitPlanned(later.tokenId(), "NEAR_TURN");

        dispatchAll();

        assertThat(rows(first.tokenId(), "CALLED")).isEqualTo(1);
        assertThat(channel.sentTo(first.tokenId()).stream().filter(t -> t.contains("it is your turn")))
                .hasSize(1);
        assertThat(jdbc.sql("SELECT count(*) FROM processed_event WHERE consumer = ? AND event_id = ?")
                        .param(planner.consumerName())
                        .param(eventId)
                        .query(Integer.class)
                        .single())
                .isEqualTo(1);
    }

    @Test
    void patientsStillOpenWhenTheDayClosesAreToldTheQueueHasClosed() {
        IssuedToken waiting = walkIn();
        awaitPlanned(waiting.tokenId(), "NEAR_TURN");
        dispatchAll();
        StaffPrincipal admin =
                new StaffPrincipal(UUID.randomUUID(), "admin", StaffRole.CLINIC_ADMIN, receptionist.clinicId(), null);

        days.close(admin, queue);
        awaitPlanned(waiting.tokenId(), "QUEUE_CLOSED");
        dispatchAll();

        assertThat(channel.sentTo(waiting.tokenId())).anyMatch(t -> t.contains("queue has closed"));
    }

    /** The system closes a forgotten day in the night, long after the patient went home. */
    @Test
    void nobodyIsToldWhenTheSystemClosesAForgottenDay() {
        IssuedToken waiting = walkIn();
        UUID dayId = days.today(admin, queue).orElseThrow().id();
        jdbc.sql("UPDATE queue_day SET service_date = service_date - 2 WHERE id = ?")
                .param(dayId)
                .update();

        assertThat(days.closeIfForgotten(dayId)).isTrue();

        await().atMost(Duration.ofSeconds(30)).until(() -> closingWasPlanned(dayId));
        assertThat(rows(waiting.tokenId(), "QUEUE_CLOSED")).isZero();
    }

    private boolean closingWasPlanned(UUID dayId) {
        return jdbc.sql("""
                        SELECT count(*) FROM processed_event p JOIN outbox_event o ON o.id = p.event_id
                         WHERE p.consumer = ? AND o.aggregate_id = ? AND o.event_type = 'QueueDayClosed'
                        """)
                        .param(planner.consumerName())
                        .param(dayId)
                        .query(Integer.class)
                        .single()
                == 1;
    }

    @Test
    void aPatientWhoJoinedInHindiGetsEveryAlertInHindi() {
        IssuedToken token = tokens.join(
                queue,
                new JoinRequest("Asha", null, VisitType.NEW, "v1", UUID.randomUUID(), null, null, PatientLanguage.HI));
        IssuedToken english = walkIn();
        awaitPlanned(token.tokenId(), "NEAR_TURN");
        awaitPlanned(english.tokenId(), "NEAR_TURN");
        dispatchAll();
        assertThat(channel.sentTo(token.tokenId()))
                .singleElement()
                .satisfies(text -> assertThat(text)
                        .contains(token.displayCode(), "कृपया क्लिनिक लौट आएँ", "कुछ ही मिनट")
                        .doesNotContain("Please"));
        assertThat(channel.sentTo(english.tokenId()))
                .singleElement()
                .satisfies(text -> assertThat(text).contains("Please return to the clinic"));

        actions.callNext(doctor, queue, null);
        awaitPlanned(token.tokenId(), "CALLED");
        dispatchAll();
        assertThat(channel.sentTo(token.tokenId())).anyMatch(t -> t.contains("आपकी बारी आ गई है"));
    }

    @Test
    void theClinicDecidesHowEarlyPatientsAreToldToComeBack() {
        settings.update(admin, new ClinicSettings(null, null, null, null, null, null, 1));
        IssuedToken first = walkIn();
        IssuedToken second = walkIn();
        IssuedToken third = walkIn();
        awaitPlanned(first.tokenId(), "NEAR_TURN");

        // the second patient's alert, planned from a later event, proves the joins were handled
        actions.callNext(doctor, queue, null);
        awaitPlanned(second.tokenId(), "NEAR_TURN");
        assertThat(rows(third.tokenId(), "NEAR_TURN")).isZero();
    }

    /** Runs on the real clock, so the doctor's session of today is set around the present time. */
    @Test
    void earlyJoinersAreToldToComeBackShortlyBeforeTheDoctorStartsOrWhenTheDoctorBeginsEarly() {
        ZonedDateTime now = ZonedDateTime.now(ZoneId.of("Asia/Kolkata"));
        assumeTrue(now.getHour() < 21, "needs a start time later today");
        LocalTime start = now.toLocalTime().plusHours(2).truncatedTo(ChronoUnit.MINUTES);
        doctorAdmin.update(
                admin,
                doctor.doctorId(),
                new DoctorDetails(
                        "Dr. Sharma",
                        null,
                        new WorkingHours(
                                List.of(new WorkingHours.Session(now.getDayOfWeek(), start, start.plusMinutes(30))))));
        IssuedToken first = walkIn();
        IssuedToken second = walkIn();
        awaitPlanned(first.tokenId(), "NEAR_TURN");
        awaitPlanned(second.tokenId(), "NEAR_TURN");

        dispatchAll();
        assertThat(channel.sentTo(second.tokenId())).isEmpty();
        assertThat(dueAt(second.tokenId()))
                .isEqualTo(now.with(start).minusMinutes(20).toInstant());

        actions.callNext(doctor, queue, null); // two hours early
        await().atMost(Duration.ofSeconds(30))
                .until(() -> !dueAt(second.tokenId()).isAfter(Instant.now()));
        dispatchAll();
        assertThat(channel.sentTo(second.tokenId())).hasSize(1);
        assertThat(status(first.tokenId(), "NEAR_TURN")).isNotEqualTo("SENT");
    }

    private Instant dueAt(UUID tokenId) {
        return jdbc.sql("SELECT next_attempt_at FROM notification"
                        + " WHERE token_id = ? AND kind = 'NEAR_TURN' AND channel = 'TEST'")
                .param(tokenId)
                .query(OffsetDateTime.class)
                .single()
                .toInstant();
    }

    private void makeDueNow(UUID tokenId) {
        jdbc.sql("UPDATE notification SET next_attempt_at = now() - interval '1 second' WHERE token_id = ?")
                .param(tokenId)
                .update();
    }
}
