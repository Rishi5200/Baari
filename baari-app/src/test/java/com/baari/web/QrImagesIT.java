package com.baari.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.baari.AbstractIntegrationTest;
import com.baari.clinic.ClinicAdminService;
import com.baari.clinic.ClinicView;
import com.baari.clinic.CreatedQueue;
import com.baari.clinic.DoctorAdminService;
import com.baari.clinic.DoctorDetails;
import com.baari.clinic.NewClinic;
import com.baari.clinic.QrMode;
import com.baari.clinic.QueueAdminService;
import com.baari.clinic.QueueDetails;
import com.baari.clinic.QueueMode;
import com.baari.clinic.RotatingQr;
import com.baari.clinic.StaffPrincipal;
import com.baari.clinic.StaffRole;
import com.baari.common.MutableClock;
import com.baari.common.QrDecoding;
import com.baari.identity.internal.StaffUserDetails;
import com.baari.queue.DisplayJoinLink;
import com.baari.queue.QueueQueryService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * The QR codes on the door poster and the waiting-room TV (ADR 0017), read back with ZXing's own
 * decoder: each must hold exactly the link the page prints, and the TV's must follow the rotation.
 */
@AutoConfigureMockMvc
class QrImagesIT extends AbstractIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-10-01T04:30:00Z"); // 10:00 in India
    private static final MutableClock CLOCK = MutableClock.at(NOW);
    private static final StaffPrincipal PLATFORM =
            new StaffPrincipal(UUID.randomUUID(), "platform", StaffRole.PLATFORM_ADMIN, null, null);
    /** MockMvc's requests come from this origin, so it is the host the pages put in front of links. */
    private static final String BASE = "http://localhost";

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
    QueueQueryService queries;

    ClinicView clinic;
    StaffPrincipal admin;
    UUID rotating;
    String rotatingKey;
    UUID staticQueue;
    String staticKey;

    @BeforeEach
    void setUp() {
        CLOCK.set(NOW);
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        clinic = clinicAdmin.createClinic(
                PLATFORM, new NewClinic("qr-" + suffix, "QR Clinic", "Asia/Kolkata", "adm-" + suffix, "s3cret-pass"));
        admin = new StaffPrincipal(UUID.randomUUID(), "adm-" + suffix, StaffRole.CLINIC_ADMIN, clinic.id(), null);
        UUID doctor =
                doctorAdmin.create(admin, new DoctorDetails("Dr. Q", null)).id();
        CreatedQueue tv = queueAdmin.create(
                admin, "tv", new QueueDetails("TV queue", QueueMode.SINGLE, QrMode.ROTATING, "R", Set.of(doctor)));
        rotating = tv.queue().id();
        rotatingKey = tv.displayKey();
        CreatedQueue door = queueAdmin.create(
                admin, "door", new QueueDetails("Door queue", QueueMode.SINGLE, QrMode.STATIC, "S", Set.of(doctor)));
        staticQueue = door.queue().id();
        staticKey = door.displayKey();
    }

    @Test
    void thePosterQrCodeDecodesToExactlyTheJoinLinkItPrints() throws Exception {
        String joinUrl = BASE + "/j/" + clinic.slug() + "/door";

        String html = mvc.perform(
                        get("/admin/queues/" + staticQueue + "/poster").with(as(admin)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(joinUrl)))
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertThat(QrDecoding.decodeSvg(inlineSvg(html))).isEqualTo(joinUrl);
    }

    @Test
    void theTvPageShowsTheQrImageForTheCurrentWindow() throws Exception {
        long window = RotatingQr.window(NOW);

        mvc.perform(get("/display/" + rotating).param("key", rotatingKey))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("id=\"join-qr\"")))
                .andExpect(content().string(containsString("/api/display/queues/" + rotating + "/join-qr.svg?key=")))
                .andExpect(content().string(containsString("&amp;w=" + window)))
                .andExpect(content().string(containsString("data-window=\"" + window + "\"")))
                .andExpect(content().string(containsString("QR code to join the queue")));
    }

    @Test
    void theTvQrImageHoldsTheSameLinkAsTheTextAndChangesWhenTheWindowRotates() throws Exception {
        DisplayJoinLink first = queries.displayJoinLink(rotating, rotatingKey).orElseThrow();
        String firstDecoded = QrDecoding.decodeSvg(tvQr());
        assertThat(firstDecoded).isEqualTo(BASE + first.path());

        CLOCK.advance(Duration.ofSeconds(60));

        DisplayJoinLink second = queries.displayJoinLink(rotating, rotatingKey).orElseThrow();
        String secondDecoded = QrDecoding.decodeSvg(tvQr());
        assertThat(second.window()).isEqualTo(first.window() + 1);
        assertThat(secondDecoded).isEqualTo(BASE + second.path()).isNotEqualTo(firstDecoded);
        assertThat(secondDecoded).contains("?t=" + second.window() + "&sig=");
    }

    @Test
    void theTvQrImageNeedsTheKeyAndExistsOnlyForRotatingQueues() throws Exception {
        mvc.perform(get("/api/display/queues/" + rotating + "/join-qr.svg").param("key", "wrong"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/display/queues/" + rotating + "/join-qr.svg").param("key", staticKey))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/display/queues/" + staticQueue + "/join-qr.svg").param("key", staticKey))
                .andExpect(status().isNotFound());
        // A static queue's TV has no join section at all: its code is the printed poster.
        mvc.perform(get("/display/" + staticQueue).param("key", staticKey))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("join-qr"))));
    }

    private String tvQr() throws Exception {
        return mvc.perform(get("/api/display/queues/" + rotating + "/join-qr.svg")
                        .param("key", rotatingKey)
                        .param("w", "1"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", containsString("image/svg+xml")))
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andReturn()
                .getResponse()
                .getContentAsString();
    }

    private static String inlineSvg(String html) {
        int start = html.indexOf("<svg ");
        int end = html.indexOf("</svg>", start);
        assertThat(start).as("inline <svg> on the page").isNotNegative();
        return html.substring(start, end + "</svg>".length());
    }

    private static RequestPostProcessor as(StaffPrincipal p) {
        return user(new StaffUserDetails(p, null, true, false));
    }
}
