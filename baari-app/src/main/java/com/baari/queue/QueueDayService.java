package com.baari.queue;

import com.baari.clinic.QueueDirectory;
import com.baari.clinic.QueueInfo;
import com.baari.clinic.StaffPrincipal;
import com.baari.common.Ids;
import com.baari.common.InvalidRequestException;
import com.baari.queue.QueueDayEvents.QueueDayClosed;
import com.baari.queue.QueueDayEvents.QueueDayOpened;
import com.baari.queue.QueueDayEvents.QueueDayPaused;
import com.baari.queue.QueueDayEvents.QueueDayResumed;
import com.baari.queue.internal.EventLog;
import com.baari.queue.internal.EventType;
import com.baari.queue.internal.QueueDayEntity;
import com.baari.queue.internal.QueueDayRepository;
import com.baari.queue.internal.QueueDaySql;
import com.baari.queue.internal.TokenEntity;
import com.baari.queue.internal.TokenRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Opens, pauses, resumes and closes today's queue day (PLAN §3, §12 Phase 2). "Today" is the
 * service date in the clinic's time zone, taken from the injected clock.
 *
 * <p>Repeating an action whose result is already in place (open an open day, pause a paused one,
 * close a closed one) does nothing and returns the day, so a double-click or a retried request is
 * harmless. Nothing can change a closed day.
 */
@Service
public class QueueDayService {

    /** How long after midnight a day may still be finished before it counts as forgotten. */
    static final Duration AFTER_MIDNIGHT = Duration.ofHours(3);

    private final QueueAccess access;
    private final QueueDirectory directory;
    private final QueueDayRepository days;
    private final QueueDaySql daySql;
    private final TokenRepository tokens;
    private final EventLog events;
    private final Clock clock;

    QueueDayService(
            QueueAccess access,
            QueueDirectory directory,
            QueueDayRepository days,
            QueueDaySql daySql,
            TokenRepository tokens,
            EventLog events,
            Clock clock) {
        this.access = access;
        this.directory = directory;
        this.days = days;
        this.daySql = daySql;
        this.tokens = tokens;
        this.events = events;
        this.clock = clock;
    }

    /** Today's day for the queue, if it has been opened. */
    @Transactional(readOnly = true)
    public Optional<QueueDayView> today(StaffPrincipal caller, UUID queueId) {
        QueueInfo info = access.requireStaff(caller, queueId);
        return days.findByQueueIdAndServiceDate(queueId, today(info)).map(QueueDayEntity::toView);
    }

    /**
     * Opens today's day. Idempotent for the same date, even when two staff open it at once (see
     * {@link QueueDaySql#insertIfAbsent}). Throws {@link QueueClosedException} if today's day was
     * already closed: a closed day stays closed. A queue that is switched off can't be opened, nor
     * one without an active doctor: patients would join a line that nobody can call.
     */
    @Transactional
    public QueueDayView open(StaffPrincipal caller, UUID queueId) {
        QueueInfo info = access.requireStaff(caller, queueId);
        if (!info.queue().active()) {
            throw new InvalidRequestException("This queue is switched off. Turn it on under Queue setup first.");
        }
        if (directory.findPublic(queueId).orElseThrow().doctors().isEmpty()) {
            throw new InvalidRequestException("This queue has no doctor. Choose one under Queue setup first.");
        }
        Instant now = clock.instant();
        LocalDate date = today(info);
        boolean created =
                daySql.insertIfAbsent(Ids.newId(), queueId, info.queue().clinicId(), date, now);
        QueueDayEntity day = days.lockByQueueIdAndServiceDate(queueId, date).orElseThrow();
        if (created) {
            long seq = events.append(day, null, EventType.DAY_OPENED, ActorType.STAFF, caller.userId(), now, Map.of());
            events.publish(new QueueDayOpened(Ids.newId(), now, day.getClinicId(), day.getId(), seq, queueId));
        } else if (day.getStatus() == QueueDayStatus.CLOSED) {
            throw new QueueClosedException();
        }
        return day.toView();
    }

    /** Stops new joins. Patients already waiting are still served. */
    @Transactional
    public QueueDayView pause(StaffPrincipal caller, UUID queueId) {
        QueueDayEntity day = lockToday(caller, queueId);
        switch (day.getStatus()) {
            case CLOSED -> throw new QueueClosedException();
            case PAUSED -> {
                // already paused: nothing to do
            }
            case OPEN -> {
                Instant now = clock.instant();
                day.pause();
                long seq =
                        events.append(day, null, EventType.DAY_PAUSED, ActorType.STAFF, caller.userId(), now, Map.of());
                events.publish(new QueueDayPaused(Ids.newId(), now, day.getClinicId(), day.getId(), seq));
            }
        }
        return day.toView();
    }

    @Transactional
    public QueueDayView resume(StaffPrincipal caller, UUID queueId) {
        QueueDayEntity day = lockToday(caller, queueId);
        switch (day.getStatus()) {
            case CLOSED -> throw new QueueClosedException();
            case OPEN -> {
                // already open: nothing to do
            }
            case PAUSED -> {
                Instant now = clock.instant();
                day.resume();
                long seq = events.append(
                        day, null, EventType.DAY_RESUMED, ActorType.STAFF, caller.userId(), now, Map.of());
                events.publish(new QueueDayResumed(Ids.newId(), now, day.getClinicId(), day.getId(), seq));
            }
        }
        return day.toView();
    }

    /**
     * Closes today's day. Every token still open goes through the state machine's day close:
     * waiting, called and no-show tokens expire; a consultation in progress is completed at close
     * time and flagged AUTO_CLOSED (PLAN §4). Each token change gets its own {@code token_event};
     * one {@link QueueDayClosed} event with the counts goes to the outbox.
     *
     * <p>The day's row lock is taken before the tokens are read. A join takes the same lock to get
     * its number, so a join racing with close either commits first (its token is then expired here)
     * or runs after and finds the day closed (PLAN §6.4 test 6).
     */
    @Transactional
    public QueueDayView close(StaffPrincipal caller, UUID queueId) {
        QueueDayEntity day = lockToday(caller, queueId);
        if (day.getStatus() == QueueDayStatus.CLOSED) {
            return day.toView();
        }
        close(day, ActorType.STAFF, caller.userId());
        return day.toView();
    }

    /**
     * Closes a day nobody closed, in the same way, once it is over in the clinic's time zone. The
     * {@link #AFTER_MIDNIGHT} hours leave a clinic that works late time to finish. False if there is
     * nothing to do.
     */
    @Transactional
    public boolean closeIfForgotten(UUID queueDayId) {
        QueueDayEntity day = days.lockById(queueDayId).orElse(null);
        if (day == null || day.getStatus() == QueueDayStatus.CLOSED) {
            return false;
        }
        ZoneId zone = directory.find(day.getQueueId()).map(QueueInfo::timezone).orElse(ZoneOffset.UTC);
        LocalDate workingDate =
                clock.instant().minus(AFTER_MIDNIGHT).atZone(zone).toLocalDate();
        if (!day.getServiceDate().isBefore(workingDate)) {
            return false;
        }
        close(day, ActorType.SYSTEM, null);
        return true;
    }

    /** The caller holds the day's lock and has checked that it is not closed yet. */
    private void close(QueueDayEntity day, ActorType actor, UUID actorId) {
        Instant now = clock.instant();
        int expired = 0;
        int autoCompleted = 0;
        List<TokenEntity> open =
                tokens.findByQueueDayIdAndStatusInOrderBySortKeyAscNumberAsc(day.getId(), TokenStatus.OPEN);
        for (TokenEntity token : open) {
            TokenStatus before = token.closeForDay(now);
            EventType type = token.getStatus() == TokenStatus.EXPIRED ? EventType.EXPIRED : EventType.COMPLETED;
            if (type == EventType.EXPIRED) {
                expired++;
            } else {
                autoCompleted++;
            }
            events.append(
                    day,
                    token.getId(),
                    type,
                    actor,
                    actorId,
                    now,
                    Map.of("from", before.name(), "to", token.getStatus().name(), "flags", token.getFlags()));
        }
        day.close(now);
        long seq = events.append(
                day,
                null,
                EventType.DAY_CLOSED,
                actor,
                actorId,
                now,
                Map.of("expired", expired, "autoCompleted", autoCompleted));
        events.publish(new QueueDayClosed(
                Ids.newId(),
                now,
                day.getClinicId(),
                day.getId(),
                seq,
                expired,
                autoCompleted,
                actor == ActorType.SYSTEM));
    }

    private QueueDayEntity lockToday(StaffPrincipal caller, UUID queueId) {
        QueueInfo info = access.requireStaff(caller, queueId);
        return days.lockByQueueIdAndServiceDate(queueId, today(info)).orElseThrow(QueueNotOpenedException::new);
    }

    private LocalDate today(QueueInfo info) {
        return clock.instant().atZone(info.timezone()).toLocalDate();
    }
}
