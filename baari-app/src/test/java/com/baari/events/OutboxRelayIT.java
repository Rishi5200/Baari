package com.baari.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.baari.AbstractIntegrationTest;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The outbox relay, consumer dedup and the dead-letter topic against real Kafka (PLAN §12 Phase 5).
 * The relay runs on its normal schedule; tests insert outbox rows directly and watch the topic.
 */
@Import({OutboxRelayIT.SideEffectConsumer.class, OutboxRelayIT.Ticker.class})
@TestPropertySource(properties = {"spring.kafka.listener.auto-startup=true", "baari.events.group-prefix=relay-it-"})
class OutboxRelayIT extends AbstractIntegrationTest {

    @Autowired
    JdbcClient jdbc;

    @Autowired
    ConsumerFactory<String, String> consumerFactory;

    @Autowired
    KafkaTemplate<String, String> kafka;

    @Autowired
    SideEffectConsumer sideEffects;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    ProcessedEvents processed;

    @Autowired
    Ticker ticker;

    private UUID insertOutbox(String payload) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO outbox_event (id, aggregate_type, aggregate_id, partition_key, event_type, payload, created_at)
                        VALUES (:id, 'QueueDay', :agg, CAST(:agg AS text), 'TestEvent', CAST(:payload AS jsonb), :at)
                        """)
                .param("id", id)
                .param("agg", UUID.randomUUID())
                .param("payload", payload)
                .param("at", OffsetDateTime.now(ZoneOffset.UTC))
                .update();
        return id;
    }

    private boolean published(UUID id) {
        return jdbc.sql("SELECT published_at IS NOT NULL FROM outbox_event WHERE id = :id")
                .param("id", id)
                .query(Boolean.class)
                .single();
    }

    /** Reads a whole topic from its start and returns the event ids seen, in order. */
    private List<String> eventIdsOn(String topic) {
        List<String> ids = new ArrayList<>();
        try (Consumer<String, String> consumer = consumerFactory.createConsumer("reader-" + UUID.randomUUID(), "")) {
            consumer.subscribe(List.of(topic));
            long stop = System.nanoTime() + Duration.ofSeconds(8).toNanos();
            while (System.nanoTime() < stop) {
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(300))) {
                    ids.add(new String(
                            record.headers().lastHeader(EventHeaders.EVENT_ID).value(), StandardCharsets.UTF_8));
                }
            }
        }
        return ids;
    }

    @Test
    void aCommittedOutboxRowReachesTheTopicWithItsIdAndType() {
        UUID id = insertOutbox("{\"hello\":\"world\"}");

        await().atMost(Duration.ofSeconds(15)).until(() -> published(id));

        assertThat(eventIdsOn(EventTopics.QUEUE_EVENTS)).contains(id.toString());
    }

    @Test
    void rowsWrittenWhileKafkaIsDownAreDeliveredWhenItReturns() {
        List<UUID> ids = new ArrayList<>();
        KAFKA.getDockerClient().pauseContainerCmd(KAFKA.getContainerId()).exec();
        try {
            for (int i = 0; i < 5; i++) {
                ids.add(insertOutbox("{\"n\":" + i + "}"));
            }
            // The relay tries, fails and keeps the rows; nothing is lost and nothing is marked sent.
            await().atMost(Duration.ofSeconds(30))
                    .untilAsserted(() -> assertThat(jdbc.sql("""
                                    SELECT count(*) FROM outbox_event WHERE id IN (:ids) AND attempts > 0
                                    """)
                                    .param("ids", ids)
                                    .query(Integer.class)
                                    .single())
                            .isPositive());
            assertThat(ids).noneMatch(this::published);
        } finally {
            KAFKA.getDockerClient().unpauseContainerCmd(KAFKA.getContainerId()).exec();
        }

        await().atMost(Duration.ofSeconds(60)).until(() -> ids.stream().allMatch(this::published));

        List<String> onTopic = eventIdsOn(EventTopics.QUEUE_EVENTS);
        assertThat(onTopic).containsAll(ids.stream().map(UUID::toString).toList());
        // Whatever the topic holds, the consumer's side effect happened once per event.
        await().atMost(Duration.ofSeconds(20))
                .untilAsserted(() -> ids.forEach(id -> assertThat(sideEffects.count(id))
                        .as("side effects for %s", id)
                        .isEqualTo(1)));
    }

    /** A relay of its own, with a fake Kafka: what a second app instance would run. */
    private OutboxRelay relayWith(KafkaTemplate<String, String> fakeKafka) {
        return new OutboxRelay(jdbc, tx, fakeKafka, Clock.systemUTC(), new SimpleMeterRegistry());
    }

    @SuppressWarnings("unchecked")
    private static KafkaTemplate<String, String> fakeKafka() {
        return mock(KafkaTemplate.class);
    }

    private static UUID idOf(ProducerRecord<String, String> record) {
        return UUID.fromString(
                new String(record.headers().lastHeader(EventHeaders.EVENT_ID).value(), StandardCharsets.UTF_8));
    }

    /** Waits for the relay lock, so the relays of other Spring contexts stay out until the rollback. */
    private void holdRelayLock() {
        jdbc.sql("SELECT 1 FROM pg_advisory_xact_lock(:key)")
                .param("key", OutboxRelay.RELAY_LOCK)
                .query(Integer.class)
                .single();
    }

    /**
     * With more than a batch waiting and Kafka away, a run must end after the first failed send. It
     * once went round and round, which kept every other scheduled job from running.
     */
    @Test
    void aBigBacklogDoesNotKeepTheRelayBusyWhileKafkaIsDown() {
        KafkaTemplate<String, String> down = fakeKafka();
        when(down.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("Kafka is down")));
        OutboxRelay relay = relayWith(down);

        // Rolled back, so no other relay ever sees these rows.
        tx.executeWithoutResult(status -> {
            holdRelayLock();
            for (int i = 0; i < 120; i++) {
                insertOutbox("{\"n\":" + i + "}");
            }

            assertThat(relay.relayBatch()).as("rows sent").isZero();
            status.setRollbackOnly();
        });

        verify(down, times(1)).send(any(ProducerRecord.class));
    }

    @Test
    void rowsAreSentInTheOrderTheyWereWrittenEvenIfTheirTimesDisagree() {
        KafkaTemplate<String, String> up = fakeKafka();
        List<UUID> sent = new ArrayList<>();
        when(up.send(any(ProducerRecord.class))).thenAnswer(call -> {
            sent.add(idOf(call.getArgument(0)));
            return CompletableFuture.completedFuture(null);
        });
        OutboxRelay relay = relayWith(up);
        List<UUID> written = new ArrayList<>();

        tx.executeWithoutResult(status -> {
            holdRelayLock();
            for (int i = 0; i < 3; i++) {
                UUID id = insertOutbox("{}");
                jdbc.sql("UPDATE outbox_event SET created_at = created_at - make_interval(mins => :i) WHERE id = :id")
                        .param("i", i)
                        .param("id", id)
                        .update();
                written.add(id);
            }
            while (relay.relayBatch() == 100) {
                // rows of other tests may be waiting before ours
            }
            status.setRollbackOnly();
        });

        assertThat(sent).containsSubsequence(written);
    }

    /** Two instances: while one waits for Kafka with a row, the other must not send a later one. */
    @Test
    void aSecondRelaySendsNothingWhileTheFirstIsStillSending() throws Exception {
        CountDownLatch sending = new CountDownLatch(1);
        CountDownLatch answer = new CountDownLatch(1);
        KafkaTemplate<String, String> slow = fakeKafka();
        when(slow.send(any(ProducerRecord.class))).thenAnswer(call -> {
            sending.countDown();
            answer.await();
            return CompletableFuture.completedFuture(null);
        });
        KafkaTemplate<String, String> other = fakeKafka();
        OutboxRelay first = relayWith(slow);
        OutboxRelay second = relayWith(other);

        Thread sender = Thread.ofVirtual()
                .start(() -> tx.executeWithoutResult(status -> {
                    holdRelayLock();
                    insertOutbox("{}");
                    first.relayBatch();
                    status.setRollbackOnly();
                }));
        try {
            assertThat(sending.await(30, TimeUnit.SECONDS)).isTrue();
            UUID later = insertOutbox("{}");

            assertThat(second.relayBatch()).isZero();
            verify(other, never()).send(any(ProducerRecord.class));
            assertThat(published(later)).isFalse();

            answer.countDown();
            await().atMost(Duration.ofSeconds(15)).until(() -> published(later));
        } finally {
            answer.countDown();
            sender.join();
        }
    }

    /** A dead Kafka must only delay events, not the other jobs that share the scheduler's thread. */
    @Test
    void otherScheduledJobsKeepRunningWhileKafkaIsDown() throws Exception {
        KAFKA.getDockerClient().pauseContainerCmd(KAFKA.getContainerId()).exec();
        try {
            UUID id = insertOutbox("{}");
            Thread.sleep(1000); // the relay is now waiting for Kafka
            int before = ticker.ticks.get();
            Thread.sleep(3000);
            assertThat(published(id)).isFalse();
            assertThat(ticker.ticks.get() - before)
                    .as("runs of a 100 ms job in 3 s")
                    .isGreaterThan(10);
        } finally {
            KAFKA.getDockerClient().unpauseContainerCmd(KAFKA.getContainerId()).exec();
        }
    }

    @Test
    void oldClaimsAreForgottenAndRecentOnesKept() {
        UUID old = UUID.randomUUID();
        UUID recent = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        for (var claim :
                Map.of(old, now.minusDays(31), recent, now.minusDays(8)).entrySet()) {
            jdbc.sql("INSERT INTO processed_event (consumer, event_id, processed_at) VALUES ('cleanup-it', :id, :at)")
                    .param("id", claim.getKey())
                    .param("at", claim.getValue())
                    .update();
        }

        processed.cleanup();

        assertThat(jdbc.sql("SELECT event_id FROM processed_event WHERE consumer = 'cleanup-it'")
                        .query(UUID.class)
                        .list())
                .contains(recent)
                .doesNotContain(old);
    }

    @Test
    void theSameEventDeliveredTwiceHasItsSideEffectOnce() {
        UUID id = UUID.randomUUID();
        for (int i = 0; i < 2; i++) {
            ProducerRecord<String, String> record =
                    new ProducerRecord<>(EventTopics.QUEUE_EVENTS, "dup-key", "{\"dup\":true}");
            record.headers().add(EventHeaders.EVENT_ID, id.toString().getBytes(StandardCharsets.UTF_8));
            record.headers().add(EventHeaders.EVENT_TYPE, "TestEvent".getBytes(StandardCharsets.UTF_8));
            kafka.send(record).join();
        }

        await().atMost(Duration.ofSeconds(20)).until(() -> sideEffects.count(id) >= 1);
        await().during(Duration.ofSeconds(3))
                .atMost(Duration.ofSeconds(6))
                .untilAsserted(() -> assertThat(sideEffects.count(id)).isEqualTo(1));
        assertThat(sideEffects.seen(id))
                .as("both deliveries reached the consumer")
                .isEqualTo(2);
    }

    @Test
    void aPoisonMessageIsParkedOnTheDeadLetterTopicAfterRetries() {
        UUID id = UUID.randomUUID();
        ProducerRecord<String, String> record =
                new ProducerRecord<>(EventTopics.QUEUE_EVENTS, "poison-key", "{\"poison\":true}");
        record.headers().add(EventHeaders.EVENT_ID, id.toString().getBytes(StandardCharsets.UTF_8));
        record.headers().add(EventHeaders.EVENT_TYPE, "TestEvent".getBytes(StandardCharsets.UTF_8));
        kafka.send(record).join();

        await().atMost(Duration.ofSeconds(30))
                .until(() -> eventIdsOn(EventTopics.QUEUE_EVENTS_DLT).contains(id.toString()));

        assertThat(sideEffects.seen(id)).as("tried the first time and retried").isGreaterThanOrEqualTo(3);
        assertThat(sideEffects.count(id)).isZero();
    }

    /** Some other scheduled job of the app. */
    @TestConfiguration
    static class Ticker {

        private final AtomicInteger ticks = new AtomicInteger();

        @Scheduled(fixedDelay = 100)
        void tick() {
            ticks.incrementAndGet();
        }
    }

    /** A stand-in consumer: claims the event, then "does" a side effect (a counter). Fails on poison. */
    @TestConfiguration
    static class SideEffectConsumer {

        private final Map<UUID, AtomicInteger> effects = new ConcurrentHashMap<>();
        private final Map<UUID, AtomicInteger> deliveries = new ConcurrentHashMap<>();

        @Autowired
        ProcessedEvents processed;

        @Autowired
        TransactionTemplate tx;

        int count(UUID id) {
            return effects.getOrDefault(id, new AtomicInteger()).get();
        }

        int seen(UUID id) {
            return deliveries.getOrDefault(id, new AtomicInteger()).get();
        }

        @KafkaListener(topics = EventTopics.QUEUE_EVENTS, groupId = "relay-it")
        void on(@Payload String payload, @Header(EventHeaders.EVENT_ID) byte[] idBytes) {
            UUID id = UUID.fromString(new String(idBytes, StandardCharsets.UTF_8));
            deliveries.computeIfAbsent(id, k -> new AtomicInteger()).incrementAndGet();
            tx.executeWithoutResult(status -> {
                if (!processed.claim("relay-it", id)) {
                    return;
                }
                if (payload.contains("poison")) {
                    throw new IllegalStateException("cannot handle this one");
                }
                effects.computeIfAbsent(id, k -> new AtomicInteger()).incrementAndGet();
            });
        }
    }
}
