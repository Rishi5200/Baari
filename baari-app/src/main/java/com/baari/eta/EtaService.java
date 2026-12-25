package com.baari.eta;

import com.baari.clinic.ClinicSettings;
import com.baari.clinic.DoctorView;
import com.baari.clinic.PublicQueue;
import com.baari.clinic.QueueDirectory;
import com.baari.clinic.QueueMode;
import com.baari.clinic.StaffPrincipal;
import com.baari.queue.Board;
import com.baari.queue.DisplayBoard;
import com.baari.queue.Priority;
import com.baari.queue.PublicQueueView;
import com.baari.queue.PublicTokenView;
import com.baari.queue.QueueDayStatus;
import com.baari.queue.QueueLiveState;
import com.baari.queue.QueueLiveState.LiveToken;
import com.baari.queue.QueueQueryService;
import com.baari.queue.QueueSnapshot;
import com.baari.queue.ServiceHistory;
import com.baari.queue.ServiceSample;
import com.baari.queue.TokenEvents.ConsultCompleted;
import com.baari.queue.TokenLocator;
import com.baari.queue.TokenStatus;
import com.baari.queue.TokenView;
import com.baari.queue.VisitType;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Wait-time estimates (PLAN §8.2). Reads the queue's state, picks the estimator (rolling
 * statistics once the clinic has enough finished consultations, the default length before that),
 * runs {@link QueueProjector}, and for patients smooths and rounds the result.
 *
 * <p>Caching (ADR 0010): the projection of a queue is reused while the queue's event sequence number
 * is unchanged and it is younger than {@code projectionCacheSeconds}, so many open token pages cost
 * one projection per change. The last range shown to each patient is kept in memory, per instance.
 */
@Service
public class EtaService {

    /** How long a clinic's consultation history is reused when nothing has finished in between. */
    private static final Duration HISTORY_TTL = Duration.ofMinutes(1);

    private final QueueQueryService queues;
    private final ServiceHistory history;
    private final QueueDirectory directory;
    private final EtaProperties props;
    private final CalibrationStore calibration;
    private final MlModelStore models;
    private final Clock clock;

    private final Map<UUID, Projected> projections = new ConcurrentHashMap<>();
    private final Map<UUID, TypicalWait> typicalWaits = new ConcurrentHashMap<>();
    private final Map<UUID, LoadedEstimator> estimators = new ConcurrentHashMap<>();
    /** Bumped when a clinic's history changes; a cache entry from an older generation is stale. */
    private final Map<UUID, AtomicLong> generations = new ConcurrentHashMap<>();

    private final Map<UUID, CachedChampion> champions = new ConcurrentHashMap<>();
    private final Map<UUID, Map<UUID, Held>> held = new ConcurrentHashMap<>();

    EtaService(
            QueueQueryService queues,
            ServiceHistory history,
            QueueDirectory directory,
            EtaProperties props,
            CalibrationStore calibration,
            MlModelStore models,
            Clock clock) {
        this.queues = queues;
        this.history = history;
        this.directory = directory;
        this.props = props;
        this.calibration = calibration;
        this.models = models;
        this.clock = clock;
    }

    /** The raw projection of a queue, with the state it was made from and the estimator used. */
    record Projected(
            String estimator,
            QueueLiveState state,
            Instant at,
            Map<UUID, QueueProjector.Projection> byToken,
            Optional<Arrival> arrival) {}

    /** When the first doctor comes, while none is here (ADR 0020). */
    record Arrival(Instant at, ZoneId zone) {
        private static final DateTimeFormatter CLOCK_TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH);

        /** Clock time in the clinic, e.g. "9:30 am"; read the same way in English and Hindi. */
        String text() {
            return CLOCK_TIME.format(at.atZone(zone)).toLowerCase(Locale.ENGLISH);
        }
    }

    /** A clinic's estimator and range calibration factor, reloaded at most once a minute. */
    private record LoadedEstimator(
            Instant loadedAt, long generation, ServiceTimeEstimator estimator, double calibration) {}

    /** The last champion read for a clinic; {@code champion} is empty if its artifact could not be loaded. */
    private record CachedChampion(UUID modelId, Optional<MlModelStore.Champion> champion) {}

    /** The wait of a patient joining now, for one state of the queue. */
    private record TypicalWait(UUID queueDayId, long seq, Instant at, Optional<EtaDisplay> display) {}

    /** The range a patient was last shown, and when. */
    private record Held(Instant shownAt, EtaSmoother.Shown shown) {}

    /** The patient's token page with a wait estimate. An unknown code is "not found". */
    public PatientTokenView patientView(String publicCode) {
        PublicTokenView base = queues.publicToken(publicCode);
        if (base.status() != TokenStatus.WAITING) {
            return new PatientTokenView(base, null, null);
        }
        TokenLocator where = queues.locate(publicCode);
        Optional<Projected> projected = projectQueue(where.queueId());
        return new PatientTokenView(
                base,
                projected.flatMap(p -> shownTo(where.tokenId(), p)).orElse(null),
                projected.flatMap(Projected::arrival).map(Arrival::text).orElse(null));
    }

    /**
     * The queue behind a join link, with the wait to expect on joining. Unknown slugs are "not found".
     *
     * <p>One transaction, so that the clinic, queue and doctors that every step looks up are read from
     * the database once (Hibernate keeps them for the length of a transaction).
     */
    @Transactional(readOnly = true)
    public JoinQueueView joinQueueView(String clinicSlug, String queueSlug) {
        PublicQueueView queue = queues.publicQueue(clinicSlug, queueSlug);
        if (queue.status() == QueueDayStatus.CLOSED) {
            return new JoinQueueView(queue, null, null); // nobody can join, so there is no wait to tell
        }
        Optional<QueueLiveState> live = queues.liveState(queue.queueId());
        return new JoinQueueView(
                queue, typicalWait(queue.queueId(), live).orElse(null), arrivalText(queue.queueId(), live));
    }

    /** The same for several queues of a clinic, in the given order: its public page shows them all. */
    @Transactional(readOnly = true)
    public List<JoinQueueView> joinQueueViews(String clinicSlug, List<String> queueSlugs) {
        return queueSlugs.stream().map(slug -> joinQueueView(clinicSlug, slug)).toList();
    }

    /** The TV board with the wait to expect on joining. Checks the display key. */
    public DisplayBoardView displayBoard(UUID queueId, String displayKey) {
        DisplayBoard board = queues.displayBoard(queueId, displayKey);
        Optional<QueueLiveState> live = queues.liveState(queueId);
        return new DisplayBoardView(board, typicalWait(queueId, live).orElse(null), arrivalText(queueId, live));
    }

    /** When the first doctor of a queue comes today; empty if one is here, or the day is closed. */
    public Optional<Instant> doctorArrival(UUID queueId) {
        return arrival(queueId, queues.liveState(queueId)).map(Arrival::at);
    }

    private String arrivalText(UUID queueId, Optional<QueueLiveState> live) {
        return arrival(queueId, live).map(Arrival::text).orElse(null);
    }

    private Optional<Arrival> arrival(UUID queueId, Optional<QueueLiveState> live) {
        Optional<Projected> projected = live.map(state -> projectQueue(queueId, state));
        if (projected.isPresent()) {
            return projected.get().arrival();
        }
        // not opened yet: the timetable alone answers
        Instant now = clock.instant();
        return directory.findPublic(queueId).flatMap(queue -> arrival(servers(List.of(), queue, now), queue));
    }

    private static Optional<Arrival> arrival(List<QueueProjector.Server> servers, PublicQueue queue) {
        return QueueProjector.firstArrival(servers)
                .map(at -> new Arrival(at, queue.info().timezone()));
    }

    /**
     * The wait a new NORMAL patient would have if they joined now: the same projection as for real
     * patients, with one more token at the end of the queue. Empty unless joining is possible and a
     * doctor is serving.
     */
    Optional<EtaDisplay> typicalWait(UUID queueId) {
        return typicalWait(queueId, queues.liveState(queueId));
    }

    /** The same for a state already read: a clinic's page asks this for each of its queues. */
    private Optional<EtaDisplay> typicalWait(UUID queueId, Optional<QueueLiveState> live) {
        if (live.isEmpty() || live.get().status() != QueueDayStatus.OPEN) {
            return Optional.empty();
        }
        QueueLiveState state = live.get();
        Instant now = clock.instant();
        TypicalWait cached = typicalWaits.get(queueId);
        if (cached != null
                && cached.seq() == state.seq()
                && cached.queueDayId().equals(state.queueDayId())
                && isFresh(cached.at(), now)) {
            return cached.display();
        }
        int number =
                state.tokens().stream().mapToInt(t -> t.view().number()).max().orElse(0) + 1;
        UUID newcomer = new UUID(0, 0); // in memory only, never a real token's id
        List<LiveToken> tokens = new ArrayList<>(state.tokens());
        tokens.add(new LiveToken(
                new TokenView(
                        newcomer, number, Priority.NORMAL, TokenStatus.WAITING, TokenView.initialSortKey(number), now),
                VisitType.NEW,
                null,
                null,
                null));
        QueueLiveState joined = new QueueLiveState(
                state.clinicId(),
                queueId,
                state.queueDayId(),
                state.status(),
                state.seq(),
                state.policyState(),
                state.policySettings(),
                tokens);
        PublicQueue queue = directory.findPublic(queueId).orElseThrow();
        ZoneId zone = queue.info().timezone();
        Optional<EtaDisplay> wait =
                project(input(joined, queue, zone, now), loaded(state.clinicId(), zone, now)).stream()
                        .filter(p -> p.tokenId().equals(newcomer))
                        .findFirst()
                        .map(p -> EtaDisplay.of(p.rangeMinSeconds(), p.rangeMaxSeconds()));
        typicalWaits.put(queueId, new TypicalWait(state.queueDayId(), state.seq(), now, wait));
        return wait;
    }

    /** The staff board with the predicted start of every waiting patient. Checks the caller's access. */
    public StaffBoardView staffBoard(StaffPrincipal caller, UUID queueId) {
        Board board = queues.board(caller, queueId);
        Map<UUID, TokenEstimate> estimates = new HashMap<>();
        projectQueue(queueId)
                .ifPresent(p -> p.byToken()
                        .forEach((tokenId, projection) -> estimates.put(
                                tokenId,
                                new TokenEstimate(
                                        projection.position(),
                                        projection.expectedStartAt(),
                                        projection.waitSeconds()))));
        return new StaffBoardView(board, estimates);
    }

    /** The place in line of every waiting patient of a queue today (1 = next). Empty if the day is closed. */
    public Map<UUID, TokenEstimate> estimates(UUID queueId) {
        Map<UUID, TokenEstimate> result = new HashMap<>();
        projectQueue(queueId)
                .ifPresent(p -> p.byToken()
                        .forEach((tokenId, projection) -> result.put(
                                tokenId,
                                new TokenEstimate(
                                        projection.position(),
                                        projection.expectedStartAt(),
                                        projection.waitSeconds()))));
        return result;
    }

    /** The wait as a patient would read it on the token page (same smoothing), or empty if not waiting. */
    public Optional<EtaDisplay> displayOf(UUID queueId, UUID tokenId) {
        return displayFor(queueId, tokenId);
    }

    /**
     * The raw projection of a queue's waiting patients, or empty if today's day was never opened.
     * Closed days have none, and neither do queues with no doctor serving.
     */
    Optional<Projected> projectQueue(UUID queueId) {
        return queues.liveState(queueId).map(state -> projectQueue(queueId, state));
    }

    private Projected projectQueue(UUID queueId, QueueLiveState state) {
        Instant now = clock.instant();
        Projected cached = projections.get(queueId);
        if (cached != null
                && cached.state().seq() == state.seq()
                && cached.state().queueDayId().equals(state.queueDayId())
                && isFresh(cached.at(), now)) {
            return cached;
        }
        PublicQueue queue = directory.findPublic(queueId).orElseThrow();
        ZoneId zone = queue.info().timezone();
        LoadedEstimator loaded = loaded(state.clinicId(), zone, now);

        Map<UUID, QueueProjector.Projection> byToken = new LinkedHashMap<>();
        Optional<Arrival> arrival = Optional.empty();
        if (state.status() != QueueDayStatus.CLOSED) {
            QueueProjector.Input input = input(state, queue, zone, now);
            project(input, loaded).forEach(p -> byToken.put(p.tokenId(), p));
            arrival = arrival(input.servers(), queue);
        }
        Projected fresh = new Projected(loaded.estimator().name(), state, now, byToken, arrival);
        projections.put(queueId, fresh);
        Map<UUID, Held> queueHeld = held.get(queueId);
        if (queueHeld != null) {
            queueHeld.keySet().retainAll(byToken.keySet());
        }
        return fresh;
    }

    private List<QueueProjector.Projection> project(QueueProjector.Input input, LoadedEstimator loaded) {
        return QueueProjector.project(
                input,
                loaded.estimator(),
                new QueueProjector.Params(props.transitionGapSeconds(), props.noShowRate(), loaded.calibration()));
    }

    private boolean isFresh(Instant at, Instant now) {
        return Duration.between(at, now).compareTo(Duration.ofSeconds(props.projectionCacheSeconds())) < 0;
    }

    /** The estimator in use for a clinic: its own statistics if there is enough history, else the default. */
    ServiceTimeEstimator estimatorFor(UUID clinicId, ZoneId zone, Instant now) {
        return loaded(clinicId, zone, now).estimator();
    }

    private LoadedEstimator loaded(UUID clinicId, ZoneId zone, Instant now) {
        // Read the generation before the history: if a consultation finishes while we load, the entry
        // we build carries the old generation and is never used, instead of hiding the new data for
        // a minute (a background projection racing with the invalidation below).
        long generation = generation(clinicId).get();
        LoadedEstimator loaded = estimators.get(clinicId);
        if (loaded == null
                || loaded.generation() != generation
                || Duration.between(loaded.loadedAt(), now).compareTo(HISTORY_TTL) >= 0) {
            List<ServiceSample> samples =
                    history.recent(clinicId, now.minus(Duration.ofDays(props.historyDays())), props.historyLimit());
            DefaultEstimator fallback = new DefaultEstimator(ClinicSettings.or(
                            directory.settings(clinicId).defaultServiceMinutes(), props.defaultServiceMinutes())
                    * 60);
            RollingStatsEstimator rolling = new RollingStatsEstimator(
                    samples.stream()
                            .map(s -> new RollingStatsEstimator.Sample(
                                    s.doctorId(),
                                    s.visitType(),
                                    s.startedAt().atZone(zone).getHour(),
                                    s.serviceSeconds()))
                            .toList(),
                    props.minSamples(),
                    fallback);
            ServiceTimeEstimator statistics = rolling.hasEnoughData() ? rolling : fallback;
            ServiceTimeEstimator chosen = champion(clinicId)
                    .<ServiceTimeEstimator>map(c -> new MlEstimator(c.model(), c.version(), statistics))
                    .orElse(statistics);
            loaded = new LoadedEstimator(now, generation, chosen, calibration.factor(clinicId));
            estimators.put(clinicId, loaded);
        }
        return loaded;
    }

    /**
     * The clinic's champion model, read again only when a different model becomes champion (or after
     * a restart). A model that failed to load is remembered as failed, so the alert is logged once.
     */
    private Optional<MlModelStore.Champion> champion(UUID clinicId) {
        Optional<MlModelStore.ChampionRef> ref = models.championRef(clinicId);
        if (ref.isEmpty()) {
            champions.remove(clinicId);
            return Optional.empty();
        }
        CachedChampion cached = champions.get(clinicId);
        if (cached == null || !cached.modelId().equals(ref.get().id())) {
            cached = new CachedChampion(ref.get().id(), models.load(ref.get()));
            champions.put(clinicId, cached);
        }
        return cached.champion();
    }

    private AtomicLong generation(UUID clinicId) {
        return generations.computeIfAbsent(clinicId, id -> new AtomicLong());
    }

    /** A finished consultation changes the clinic's statistics, so the next estimate reloads them. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void onConsultCompleted(ConsultCompleted event) {
        generation(event.clinicId()).incrementAndGet();
        estimators.remove(event.clinicId());
    }

    private Optional<EtaDisplay> displayFor(UUID queueId, UUID tokenId) {
        return projectQueue(queueId).flatMap(p -> shownTo(tokenId, p));
    }

    private Optional<EtaDisplay> shownTo(UUID tokenId, Projected projected) {
        return Optional.ofNullable(projected.byToken().get(tokenId))
                .map(p -> smoothed(projected.state().queueId(), p, projected.arrival()));
    }

    /**
     * Applies hysteresis. The range shown earlier is moved forward by the time that has passed, so
     * it counts down by itself; a new prediction replaces it only if it differs enough (PLAN §8.5).
     * A range that ends before the doctor can be here is known to be wrong, so it is not held.
     */
    private EtaDisplay smoothed(UUID queueId, QueueProjector.Projection p, Optional<Arrival> arrival) {
        Instant now = clock.instant();
        EtaSmoother.Shown candidate = new EtaSmoother.Shown(p.rangeMinSeconds(), p.rangeMaxSeconds(), p.position());
        long earliest =
                arrival.map(a -> Duration.between(now, a.at()).toSeconds()).orElse(0L);
        EtaSmoother.Shown[] shown = new EtaSmoother.Shown[1];
        held.computeIfAbsent(queueId, id -> new ConcurrentHashMap<>()).compute(p.tokenId(), (id, previous) -> {
            EtaSmoother.Shown aged = previous == null ? null : age(previous, now);
            if (aged != null && aged.maxSeconds() < earliest) {
                aged = null;
            }
            shown[0] = EtaSmoother.smooth(aged, candidate, EtaSmoother.Settings.DEFAULT);
            return shown[0] == aged ? previous : new Held(now, shown[0]);
        });
        return EtaDisplay.of(shown[0].minSeconds(), shown[0].maxSeconds());
    }

    private static EtaSmoother.Shown age(Held held, Instant now) {
        int elapsed = (int) Math.max(0, Duration.between(held.shownAt(), now).toSeconds());
        EtaSmoother.Shown s = held.shown();
        return new EtaSmoother.Shown(
                Math.max(0, s.minSeconds() - elapsed), Math.max(0, s.maxSeconds() - elapsed), s.position());
    }

    /** The queue's doctors as the projector sees them, from today's tokens and their weekly hours. */
    private static List<QueueProjector.Server> servers(List<LiveToken> tokens, PublicQueue queue, Instant now) {
        List<LiveToken> inConsultation = tokens.stream()
                .filter(t -> t.view().status() == TokenStatus.IN_CONSULTATION)
                .sorted(Comparator.comparing(
                        LiveToken::consultStartedAt, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();

        // One server per active doctor (SINGLE queues have just one); a doctor with a patient in
        // the room is busy until that patient is done. A doctor who is no longer active but still
        // has someone inside stays a server until they finish.
        List<UUID> doctorIds =
                new ArrayList<>(queue.doctors().stream().map(DoctorView::id).toList());
        if (queue.info().queue().mode() == QueueMode.SINGLE && doctorIds.size() > 1) {
            doctorIds = new ArrayList<>(doctorIds.subList(0, 1));
        }
        for (LiveToken t : inConsultation) {
            if (t.servedByDoctorId() != null && !doctorIds.contains(t.servedByDoctorId())) {
                doctorIds.add(t.servedByDoctorId());
            }
        }
        List<QueueProjector.Server> servers = new ArrayList<>();
        for (UUID doctorId : doctorIds) {
            List<LiveToken> consults = inConsultation.stream()
                    .filter(t -> doctorId.equals(t.servedByDoctorId()))
                    .toList();
            // the doctor's session so far, from every consultation of theirs that started today (ML features)
            Sessions.SoFar session = Sessions.soFar(
                    tokens.stream()
                            .filter(t -> doctorId.equals(t.servedByDoctorId()) && t.consultStartedAt() != null)
                            .map(LiveToken::consultStartedAt)
                            .sorted()
                            .toList(),
                    now);
            if (consults.isEmpty()) {
                Instant lastActive = tokens.stream()
                        .filter(t -> doctorId.equals(t.servedByDoctorId()))
                        .flatMap(t -> Stream.of(t.calledAt(), t.consultStartedAt()))
                        .filter(Objects::nonNull)
                        .max(Comparator.naturalOrder())
                        .orElse(null);
                DoctorPresence presence = queue.doctors().stream()
                        .filter(d -> d.id().equals(doctorId))
                        .findFirst()
                        .map(d -> DoctorPresence.of(
                                d, lastActive, now, queue.info().timezone()))
                        .orElse(DoctorPresence.HERE);
                servers.add(new QueueProjector.Server(doctorId, null, session, presence));
            }
            for (LiveToken t : consults) {
                servers.add(new QueueProjector.Server(
                        doctorId,
                        new QueueProjector.Consult(t.view().id(), t.visitType(), t.consultStartedAt()),
                        session,
                        DoctorPresence.HERE));
            }
        }
        return servers;
    }

    private static QueueProjector.Input input(QueueLiveState state, PublicQueue queue, ZoneId zone, Instant now) {
        List<QueueProjector.Called> called = state.tokens().stream()
                .filter(t -> t.view().status() == TokenStatus.CALLED)
                .map(t -> new QueueProjector.Called(t.view().id(), t.visitType(), t.calledAt(), t.servedByDoctorId()))
                .toList();
        List<LiveToken> waiting = state.tokens().stream()
                .filter(t -> t.view().status() == TokenStatus.WAITING)
                .toList();
        Map<UUID, VisitType> visitTypes = new HashMap<>();
        waiting.forEach(t -> visitTypes.put(t.view().id(), t.visitType()));
        return new QueueProjector.Input(
                now,
                zone,
                servers(state.tokens(), queue, now),
                called,
                new QueueSnapshot(waiting.stream().map(LiveToken::view).toList()),
                visitTypes,
                state.policyState(),
                state.policySettings());
    }
}
