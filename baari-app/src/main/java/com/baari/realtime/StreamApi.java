package com.baari.realtime;

import com.baari.clinic.StaffPrincipal;
import com.baari.common.ForbiddenException;
import com.baari.eta.DisplayBoardView;
import com.baari.eta.EtaService;
import com.baari.eta.PatientTokenView;
import com.baari.eta.StaffBoardView;
import com.baari.queue.QueueQueryService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * The three live streams (PLAN §10.1). Each sends complete {@code snapshot} events: first
 * immediately, then after every change to the queue. Commands are ordinary POSTs elsewhere.
 *
 * <p>Each stream has a twin that answers once with the same snapshot, for networks and browsers
 * where a stream doesn't get through; the pages then ask every 15 s (ADR 0028).
 *
 * <p>Access is the same as for the matching plain GET: the patient's public code, the staff
 * session (clinic and role checked by the board query), or the TV display key.
 */
@RestController
class StreamApi {

    private final SseHub hub;
    private final QueueQueryService queries;
    private final EtaService eta;
    private final SessionRepository<? extends Session> sessions;

    StreamApi(SseHub hub, QueueQueryService queries, EtaService eta, SessionRepository<? extends Session> sessions) {
        this.sessions = sessions;
        this.eta = eta;
        this.hub = hub;
        this.queries = queries;
    }

    @GetMapping(path = "/api/public/tokens/{publicCode}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter patient(@PathVariable String publicCode, HttpServletResponse response) {
        noBuffering(response);
        UUID queueId = queries.queueIdOfToken(publicCode);
        return hub.subscribe(queueId, "patient", publicCode, () -> eta.patientView(publicCode));
    }

    @GetMapping("/api/public/tokens/{publicCode}/snapshot")
    PatientTokenView patientOnce(@PathVariable String publicCode) {
        return eta.patientView(publicCode);
    }

    @GetMapping(path = "/api/staff/queues/{queueId}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter staff(
            StaffPrincipal caller,
            @PathVariable UUID queueId,
            HttpServletRequest request,
            HttpServletResponse response) {
        noBuffering(response);
        HttpSession session = request.getSession(false);
        String sessionId = session == null ? null : session.getId();
        return hub.subscribe(queueId, "staff", () -> {
            requireLiveSession(sessionId);
            return eta.staffBoard(caller, queueId);
        });
    }

    @GetMapping("/api/staff/queues/{queueId}/snapshot")
    StaffBoardView staffOnce(StaffPrincipal caller, @PathVariable UUID queueId) {
        return eta.staffBoard(caller, queueId);
    }

    /**
     * A stream outlives the request that opened it, so it must notice by itself that the login has
     * ended (logged out, disabled, role changed). Checked for every snapshot, which is at least once a
     * minute; the hub closes the stream when this throws.
     */
    private void requireLiveSession(String sessionId) {
        if (sessionId != null && sessions.findById(sessionId) == null) {
            throw new ForbiddenException();
        }
    }

    @GetMapping(path = "/api/display/queues/{queueId}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter display(@PathVariable UUID queueId, @RequestParam String key, HttpServletResponse response) {
        noBuffering(response);
        response.setHeader("Referrer-Policy", "no-referrer");
        return hub.subscribe(queueId, "display", () -> eta.displayBoard(queueId, key));
    }

    @GetMapping("/api/display/queues/{queueId}/snapshot")
    DisplayBoardView displayOnce(@PathVariable UUID queueId, @RequestParam String key, HttpServletResponse response) {
        response.setHeader("Referrer-Policy", "no-referrer");
        return eta.displayBoard(queueId, key);
    }

    /** Tells reverse proxies (nginx; Caddy ignores it) not to hold the stream back in a buffer. */
    private static void noBuffering(HttpServletResponse response) {
        response.setHeader("X-Accel-Buffering", "no");
        response.setHeader("Cache-Control", "no-cache");
    }
}
