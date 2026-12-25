package com.baari.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.baari.AbstractIntegrationTest;
import com.baari.clinic.ClinicAdminService;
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
import com.baari.common.QrCode;
import com.baari.common.crypto.FieldCipher;
import com.baari.queue.IssuedToken;
import com.baari.queue.JoinRequest;
import com.baari.queue.PatientLanguage;
import com.baari.queue.QueueDayService;
import com.baari.queue.TokenActionService;
import com.baari.queue.TokenService;
import com.baari.queue.VisitType;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

/**
 * Telegram alerts from the link on the token page to the message (ADR 0022), with the real poller,
 * Postgres, Kafka and Redis, and {@link FakeTelegram} in place of Telegram.
 */
@DirtiesContext // the poller must not go on running for the other test classes
@TestPropertySource(
        properties = {
            "baari.notifications.dispatch-delay-ms=3600000",
            "baari.notifications.log-enabled=false",
            "baari.notifications.telegram.poll-seconds=1",
            "spring.kafka.listener.auto-startup=true",
            "baari.events.group-prefix=telegram-it-"
        })
class TelegramIT extends AbstractIntegrationTest {

    private static final FakeTelegram TELEGRAM = new FakeTelegram();
    private static final StaffPrincipal PLATFORM =
            new StaffPrincipal(UUID.randomUUID(), "platform", StaffRole.PLATFORM_ADMIN, null, null);

    @DynamicPropertySource
    static void telegram(DynamicPropertyRegistry registry) {
        registry.add("baari.notifications.telegram.token", () -> FakeTelegram.TOKEN);
        registry.add("baari.notifications.telegram.api-url", TELEGRAM::url);
    }

    @AfterAll
    static void close() {
        TELEGRAM.close();
    }

    @LocalServerPort
    int port;

    @Autowired
    NotificationDispatcher dispatcher;

    @Autowired
    TelegramBot bot;

    @Autowired
    TelegramApi api;

    @Autowired
    TelegramLinks links;

    @Autowired
    TelegramProperties props;

    @Autowired
    StringRedisTemplate redis;

    @Autowired
    FieldCipher cipher;

    @Autowired
    TokenService tokens;

    @Autowired
    TokenActionService actions;

    @Autowired
    QueueDayService days;

    @Autowired
    ClinicAdminService clinicAdmin;

    @Autowired
    DoctorAdminService doctorAdmin;

    @Autowired
    QueueAdminService queueAdmin;

    @Autowired
    JdbcClient jdbc;

    StaffPrincipal doctor;
    UUID queue;
    long chat;

    @BeforeEach
    void setUp() {
        // alerts left by another test must not be sent in this one
        jdbc.sql("DELETE FROM patient_channel").update();
        jdbc.sql("UPDATE notification SET status = 'SKIPPED' WHERE channel = 'TELEGRAM' AND status = 'PENDING'")
                .update();
        String slug = "tg-" + UUID.randomUUID().toString().substring(0, 8);
        ClinicView clinic = clinicAdmin.createClinic(
                PLATFORM, new NewClinic(slug, "Clinic", "Asia/Kolkata", "adm-" + slug, "s3cret-pass"));
        StaffPrincipal admin =
                new StaffPrincipal(UUID.randomUUID(), "admin", StaffRole.CLINIC_ADMIN, clinic.id(), null);
        UUID doctorId =
                doctorAdmin.create(admin, new DoctorDetails("Dr. T", null)).id();
        doctor = new StaffPrincipal(UUID.randomUUID(), "doc", StaffRole.DOCTOR, clinic.id(), doctorId);
        queue = queueAdmin
                .create(admin, "opd", new QueueDetails("OPD", QueueMode.SINGLE, QrMode.STATIC, "T", Set.of(doctorId)))
                .queue()
                .id();
        days.open(admin, queue);
        chat = ThreadLocalRandom.current().nextLong(10_000_000_000L, 99_000_000_000L); // longer than an int
    }

    @AfterEach
    void telegramWorksAgain() {
        TELEGRAM.sendError = null;
    }

    private IssuedToken join(PatientLanguage language) {
        return tokens.join(
                queue, new JoinRequest("Asha", null, VisitType.NEW, "v1", UUID.randomUUID(), null, null, language));
    }

    private void send(String text) {
        long id = TELEGRAM.receive(chat, text, "en");
        await().atMost(Duration.ofSeconds(20)).until(() -> TELEGRAM.confirmed(id));
    }

    private void link(IssuedToken token) {
        send("/start " + token.publicCode());
    }

    private void dispatchAll() {
        while (dispatcher.dispatchDue() > 0) {
            // next batch
        }
    }

    private List<Map<String, Object>> alerts(IssuedToken token, String kind) {
        return jdbc.sql("SELECT status, attempts, last_error FROM notification"
                        + " WHERE token_id = ? AND kind = ? AND channel = 'TELEGRAM'")
                .params(token.tokenId(), kind)
                .query()
                .listOfRows();
    }

    private int linksOf(IssuedToken token) {
        return jdbc.sql("SELECT count(*) FROM patient_channel WHERE token_id = ?")
                .param(token.tokenId())
                .query(Integer.class)
                .single();
    }

    private String page(IssuedToken token) throws Exception {
        try (HttpClient http = HttpClient.newHttpClient()) {
            return http.send(
                            HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/t/" + token.publicCode()))
                                    .build(),
                            HttpResponse.BodyHandlers.ofString())
                    .body();
        }
    }

    @Test
    void aLinkedPatientIsToldToComeBackAndThenThatItIsTheirTurn() {
        IssuedToken token = join(PatientLanguage.EN);
        link(token);
        assertThat(TELEGRAM.sentTo(chat))
                .singleElement()
                .satisfies(t -> assertThat(t).contains("You will get alerts", token.displayCode()));

        // First in line before the link, and nothing in the queue changes after it.
        dispatchAll();
        assertThat(TELEGRAM.sentTo(chat))
                .hasSize(2)
                .last()
                .satisfies(t -> assertThat(t).contains("Please return to the clinic"));

        actions.callNext(doctor, queue, null);
        await().atMost(Duration.ofSeconds(30))
                .until(() -> !alerts(token, "CALLED").isEmpty());
        dispatchAll();
        assertThat(TELEGRAM.sentTo(chat))
                .hasSize(3)
                .last()
                .satisfies(t -> assertThat(t).contains("it is your turn"));
    }

    @Test
    void theChatNumberIsStoredEncryptedAndLinkingTwiceKeepsOneLink() {
        IssuedToken token = join(PatientLanguage.EN);
        link(token);
        link(token);

        assertThat(linksOf(token)).isEqualTo(1);
        byte[] stored = jdbc.sql("SELECT telegram_chat_id_enc FROM patient_channel WHERE token_id = ?")
                .param(token.tokenId())
                .query((rs, n) -> rs.getBytes(1))
                .single();
        assertThat(new String(stored, StandardCharsets.ISO_8859_1)).doesNotContain(Long.toString(chat));
        assertThat(cipher.decrypt(stored)).isEqualTo(Long.toString(chat));
        assertThat(alerts(token, "NEAR_TURN")).hasSize(1);
    }

    @Test
    void anyOtherMessageIsIgnoredAndAnUnknownCodeGetsHelp() {
        send("hello");
        assertThat(TELEGRAM.sentTo(chat)).isEmpty();
        long other = TELEGRAM.receiveOther();
        await().atMost(Duration.ofSeconds(20)).until(() -> TELEGRAM.confirmed(other));

        send("/start doesnotexist0000000000");
        send("/start");
        assertThat(TELEGRAM.sentTo(chat)).hasSize(2).allMatch(t -> t.contains("open your token page"));
    }

    @Test
    void aFinishedTokenIsNotLinked() {
        IssuedToken token = join(PatientLanguage.EN);
        actions.cancelByPatient(token.publicCode());
        link(token);
        assertThat(TELEGRAM.sentTo(chat))
                .singleElement()
                .satisfies(t -> assertThat(t).contains("finished"));
        assertThat(linksOf(token)).isZero();
    }

    @Test
    void aPatientWhoLinksAfterBeingCalledIsToldSoAtOnceInTheirLanguage() {
        IssuedToken token = join(PatientLanguage.HI);
        actions.callNext(doctor, queue, null);
        link(token);
        assertThat(TELEGRAM.sentTo(chat))
                .singleElement()
                .satisfies(t -> assertThat(t).contains("आपकी बारी आ गई है"));
    }

    @Test
    void whenTelegramIsDownOneAlertIsTriedAndTheOthersWaitUntouched() {
        IssuedToken first = join(PatientLanguage.EN);
        IssuedToken second = join(PatientLanguage.EN);
        link(first);
        link(second);
        TELEGRAM.sendError = "{\"ok\":false,\"error_code\":502,\"description\":\"Bad Gateway\"}";
        long before = TELEGRAM.sendAttempts.get();

        dispatcher.dispatchDue();

        assertThat(TELEGRAM.sendAttempts.get() - before).isEqualTo(1);
        List<Map<String, Object>> rows = List.of(
                alerts(first, "NEAR_TURN").getFirst(),
                alerts(second, "NEAR_TURN").getFirst());
        assertThat(rows).allMatch(r -> r.get("status").equals("PENDING"));
        assertThat(rows).extracting(r -> r.get("attempts")).containsExactlyInAnyOrder(0, 1);

        TELEGRAM.sendError = null;
        jdbc.sql("UPDATE notification SET next_attempt_at = now() - interval '1 second' WHERE token_id IN (?, ?)")
                .params(first.tokenId(), second.tokenId())
                .update();
        dispatchAll();
        assertThat(alerts(first, "NEAR_TURN").getFirst().get("status")).isEqualTo("SENT");
        assertThat(alerts(second, "NEAR_TURN").getFirst().get("status")).isEqualTo("SENT");
    }

    @Test
    void theTokenPageLinksToTheBotWhileTheTokenIsOpen() throws Exception {
        await().atMost(Duration.ofSeconds(20)).until(() -> bot.username().isPresent());
        IssuedToken token = join(PatientLanguage.EN);
        assertThat(page(token))
                .contains("https://t.me/baari_test_bot?start=" + token.publicCode())
                .doesNotContain("class=\"telegram\" hidden")
                // the same link as a code to scan, for people reading the page on a computer
                .contains(QrCode.encode("https://t.me/baari_test_bot?start=" + token.publicCode())
                        .toSvg());

        actions.cancelByPatient(token.publicCode());
        assertThat(page(token)).contains("class=\"telegram\" hidden");
    }

    @Test
    void onlyOneInstanceAsksTelegramUntilItStops() {
        TelegramBot second = new TelegramBot(props, api, links, redis);
        await().atMost(Duration.ofSeconds(20)).until(() -> redis.hasKey(TelegramBot.LEASE_KEY));
        assertThat(second.holdLease()).isFalse();

        bot.stop();
        assertThat(second.holdLease()).as("free at once after a clean stop").isTrue();
        assertThat(second.holdLease()).as("extends its own").isTrue();

        redis.delete(TelegramBot.LEASE_KEY);
        bot.start();
    }
}
