package com.baari.notification;

import com.baari.clinic.ClinicSettings;
import com.baari.clinic.QueueDirectory;
import com.baari.common.Ids;
import com.baari.eta.EtaService;
import com.baari.eta.TokenEstimate;
import com.baari.events.EventHeaders;
import com.baari.events.EventTopics;
import com.baari.events.ProcessedEvents;
import com.baari.queue.QueueQueryService;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Turns queue events into notification rows (PLAN §11.3, ADR 0011). It reacts to a Kafka event,
 * works out who should now be told something, and inserts {@code PENDING} rows; sending is the
 * dispatcher's job. {@code UNIQUE (token_id, kind, channel)} makes planning idempotent, and the
 * {@code processed_event} claim stops a redelivered event from being handled twice.
 *
 * <ul>
 *   <li>{@code TokenCalled}: the patient is told it is their turn.
 *   <li>{@code QueueDayClosed}: patients still open are told the queue has closed, unless the system
 *       closed a forgotten day.
 *   <li>any other event: positions may have moved, so everyone within {@code notifyAheadCount} who
 *       has not been told yet gets a "come back" message.
 * </ul>
 */
@Component
class NotificationPlanner {

    private static final String NAME = "notification-planner";

    /** How long before the doctor's start time early joiners are told to come back. */
    static final Duration LEAD_BEFORE_DOCTOR = Duration.ofMinutes(20);

    /** The consumer name used for dedup; also the Kafka group (a prefix lets tests keep contexts apart). */
    private final String consumer;

    private final ProcessedEvents processed;
    private final QueueQueryService queues;
    private final EtaService eta;
    private final QueueDirectory directory;
    private final List<NotificationChannel> channels;
    private final NotificationProperties props;
    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final JsonMapper json;
    private final Clock clock;

    NotificationPlanner(
            ProcessedEvents processed,
            QueueQueryService queues,
            EtaService eta,
            QueueDirectory directory,
            List<NotificationChannel> channels,
            NotificationProperties props,
            JdbcClient jdbc,
            TransactionTemplate tx,
            JsonMapper json,
            Clock clock,
            @Value("${baari.events.group-prefix:}") String groupPrefix) {
        this.consumer = groupPrefix + NAME;
        this.processed = processed;
        this.queues = queues;
        this.eta = eta;
        this.directory = directory;
        this.channels = channels;
        this.props = props;
        this.jdbc = jdbc;
        this.tx = tx;
        this.json = json;
        this.clock = clock;
    }

    @KafkaListener(topics = EventTopics.QUEUE_EVENTS, groupId = "${baari.events.group-prefix:}" + NAME)
    void on(
            @Payload String payload,
            @Header(EventHeaders.EVENT_ID) byte[] eventId,
            @Header(EventHeaders.EVENT_TYPE) byte[] eventType) {
        UUID id = UUID.fromString(new String(eventId, StandardCharsets.UTF_8));
        String type = new String(eventType, StandardCharsets.UTF_8);
        tx.executeWithoutResult(status -> {
            if (processed.claim(consumer, id)) {
                plan(type, json.readTree(payload));
            }
        });
    }

    /** The dedup consumer name of this instance's planner. */
    String consumerName() {
        return consumer;
    }

    private void plan(String type, JsonNode event) {
        switch (type) {
            case "TokenCalled" -> {
                planFor(UUID.fromString(event.get("tokenId").asString()), NotificationKind.CALLED);
                // calling someone also moves everyone else up
                planNearTurn(UUID.fromString(event.get("queueDayId").asString()));
            }
            case "QueueDayClosed" -> {
                // A day the system closed at night was over long ago: nobody wants to hear of it then.
                if (!event.path("automatic").asBoolean(false)) {
                    queues.expiredTokenIds(
                                    UUID.fromString(event.get("queueDayId").asString()))
                            .forEach(token -> planFor(token, NotificationKind.QUEUE_CLOSED));
                }
            }
            case "QueueDayOpened", "QueueDayPaused", "QueueDayResumed" -> {
                // no patient-facing message; positions did not change
            }
            default -> planNearTurn(UUID.fromString(event.get("queueDayId").asString()));
        }
    }

    /**
     * For a patient who has only now linked a channel: a "come back" that was due before the link, or
     * is due shortly before the doctor starts, would otherwise wait for the next change in the queue.
     */
    void planNearTurnFor(UUID queueDayId, UUID tokenId) {
        planNearTurn(queueDayId, tokenId::equals);
    }

    private void planNearTurn(UUID queueDayId) {
        planNearTurn(queueDayId, tokenId -> true);
    }

    private void planNearTurn(UUID queueDayId, Predicate<UUID> wanted) {
        queues.queueIdOfDay(queueDayId).ifPresent(queueId -> {
            int ahead = directory
                    .find(queueId)
                    .map(info -> ClinicSettings.or(info.settings().notifyAheadCount(), props.notifyAheadCount()))
                    .orElse(props.notifyAheadCount());
            Map<UUID, TokenEstimate> estimates = eta.estimates(queueId);
            // Before the doctor comes, being near the front is no reason to hurry back. The alert is
            // sent only once, so it is planned for shortly before the start (ADR 0020).
            Instant now = clock.instant();
            Instant due = eta.doctorArrival(queueId)
                    .map(at -> at.minus(LEAD_BEFORE_DOCTOR))
                    .filter(at -> at.isAfter(now))
                    .orElse(now);
            estimates.forEach((tokenId, estimate) -> {
                if (estimate.position() <= ahead && wanted.test(tokenId)) {
                    planFor(tokenId, NotificationKind.NEAR_TURN, due);
                }
            });
        });
    }

    private void planFor(UUID tokenId, NotificationKind kind) {
        planFor(tokenId, kind, clock.instant());
    }

    /**
     * One PENDING row per channel that can reach the token. A row that exists is left alone, except
     * that an unsent one is brought forward when it is now due sooner (the doctor began early).
     */
    private void planFor(UUID tokenId, NotificationKind kind, Instant dueAt) {
        OffsetDateTime now = OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        OffsetDateTime due = OffsetDateTime.ofInstant(dueAt, ZoneOffset.UTC);
        for (NotificationChannel channel : channels) {
            if (!channel.canReach(tokenId)) {
                continue;
            }
            jdbc.sql("""
                            INSERT INTO notification (id, token_id, kind, channel, status, next_attempt_at, created_at)
                            VALUES (:id, :tokenId, :kind, :channel, 'PENDING', :due, :now)
                            ON CONFLICT (token_id, kind, channel) DO UPDATE
                                SET next_attempt_at = EXCLUDED.next_attempt_at
                              WHERE notification.status = 'PENDING' AND notification.attempts = 0
                                AND notification.next_attempt_at > EXCLUDED.next_attempt_at
                            """)
                    .param("id", Ids.newId())
                    .param("tokenId", tokenId)
                    .param("kind", kind.name())
                    .param("channel", channel.name())
                    .param("due", due)
                    .param("now", now)
                    .update();
        }
    }
}
