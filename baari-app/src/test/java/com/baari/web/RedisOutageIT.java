package com.baari.web;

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
import com.baari.queue.QueueDayService;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.TestPropertySource;

/**
 * What still works while Redis does not answer (ADR 0031). Redis is paused, not stopped: the worst
 * case, because connections stay open and only a time limit ends the wait. Real HTTP requests, so
 * every filter takes part.
 */
@TestPropertySource(properties = "baari.rate-limit.enabled=true")
class RedisOutageIT extends AbstractIntegrationTest {

    /** Far below the 60 s the Redis client waits by default; a request may wait for Redis twice. */
    private static final Duration PATIENCE = Duration.ofSeconds(6);

    private static final StaffPrincipal PLATFORM =
            new StaffPrincipal(UUID.randomUUID(), "platform", StaffRole.PLATFORM_ADMIN, null, null);

    @LocalServerPort
    int port;

    @Autowired
    ClinicAdminService clinicAdmin;

    @Autowired
    DoctorAdminService doctorAdmin;

    @Autowired
    QueueAdminService queueAdmin;

    @Autowired
    QueueDayService days;

    private final HttpClient http = HttpClient.newHttpClient();
    private ClinicView clinic;
    private UUID queueId;
    private boolean paused;

    @BeforeEach
    void setUp() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        clinic = clinicAdmin.createClinic(
                PLATFORM,
                new NewClinic("clinic-" + suffix, "Sharma Clinic", "Asia/Kolkata", "adm-" + suffix, "s3cret-pass"));
        StaffPrincipal admin =
                new StaffPrincipal(UUID.randomUUID(), "adm-" + suffix, StaffRole.CLINIC_ADMIN, clinic.id(), null);
        UUID doctor =
                doctorAdmin.create(admin, new DoctorDetails("Dr. Sharma", null)).id();
        queueId = queueAdmin
                .create(
                        admin,
                        "general",
                        new QueueDetails("General OPD", QueueMode.SINGLE, QrMode.STATIC, "A", Set.of(doctor)))
                .queue()
                .id();
        days.open(admin, queueId);
        // The connections to Redis exist, as in an app that has been running for a while.
        assertThat(get("/c/" + clinic.slug(), null).statusCode()).isEqualTo(200);
    }

    @AfterEach
    void bringRedisBack() {
        if (paused) {
            REDIS.getDockerClient().unpauseContainerCmd(REDIS.getContainerId()).exec();
            paused = false;
        }
    }

    private void pauseRedis() {
        REDIS.getDockerClient().pauseContainerCmd(REDIS.getContainerId()).exec();
        paused = true;
    }

    @Test
    void patientsCanStillJoinAndFollowTheirToken() throws Exception {
        pauseRedis();

        assertThat(get("/c/" + clinic.slug(), null).statusCode()).isEqualTo(200);
        assertThat(get("/j/" + clinic.slug() + "/general", null).statusCode()).isEqualTo(200);

        HttpResponse<String> joined = join();
        assertThat(joined.statusCode()).isEqualTo(201);
        String code = publicCode(joined.body());

        assertThat(get("/t/" + code, null).body()).contains("A-001");
        assertThat(get("/api/public/tokens/" + code + "/snapshot", null).body()).contains("\"position\":1");
    }

    /** Staff logins live in Redis, so staff have to wait. They are told so, and quickly. */
    @Test
    void staffAreToldToTryAgainInsteadOfWaiting() throws Exception {
        String session = loginPageSession();
        pauseRedis();

        HttpResponse<String> page = get("/staff/queues", session);
        assertThat(page.statusCode()).isEqualTo(503);
        assertThat(page.headers().firstValue("Retry-After")).isPresent();
        assertThat(page.body()).contains("try again");

        HttpResponse<String> api = get("/api/staff/queues/" + queueId + "/board", session);
        assertThat(api.statusCode()).isEqualTo(503);
        assertThat(api.headers().firstValue("Content-Type")).hasValue("application/problem+json");

        assertThat(get("/login", null).statusCode()).isEqualTo(503);
    }

    /** Somebody at the front desk looks at the patients' pages in the browser they are logged in with. */
    @Test
    void aStaffBrowserStillSeesThePatientPages() throws Exception {
        String session = loginPageSession();
        pauseRedis();

        assertThat(get("/c/" + clinic.slug(), session).statusCode()).isEqualTo(200);
        assertThat(get("/j/" + clinic.slug() + "/general", session).statusCode())
                .isEqualTo(200);
    }

    @Test
    void everythingWorksAgainWhenRedisReturns() throws Exception {
        String session = loginPageSession();
        pauseRedis();
        assertThat(get("/login", session).statusCode()).isEqualTo(503);

        bringRedisBack();

        await().atMost(Duration.ofSeconds(15))
                .untilAsserted(
                        () -> assertThat(get("/login", session).statusCode()).isEqualTo(200));
    }

    private HttpResponse<String> join() throws IOException, InterruptedException {
        String body = "{\"name\":\"Asha\",\"visitType\":\"NEW\",\"consentVersion\":\"v1\",\"idempotencyKey\":\""
                + UUID.randomUUID() + "\"}";
        return http.send(
                request("/api/public/queues/" + queueId + "/tokens")
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    /** Opening the login page stores a session; its cookie is enough to make a request look for it. */
    private String loginPageSession() throws IOException, InterruptedException {
        String cookie = get("/login", null).headers().firstValue("Set-Cookie").orElseThrow();
        return cookie.substring(0, cookie.indexOf(';'));
    }

    private HttpResponse<String> get(String path, String cookie) throws IOException, InterruptedException {
        HttpRequest.Builder request = request(path);
        if (cookie != null) {
            request.header("Cookie", cookie);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(PATIENCE);
    }

    private static String publicCode(String json) {
        Matcher matcher = Pattern.compile("\"publicCode\":\"([^\"]+)\"").matcher(json);
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }
}
