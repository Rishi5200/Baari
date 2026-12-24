package com.baari.queue;

import com.baari.queue.internal.QueueDayEntity;
import com.baari.queue.internal.QueueDayRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Closes days that reception forgot to close (ADR 0025). Staff can only close today's day, so
 * without this an old day would stay open for good and its patients would show as waiting forever.
 *
 * <p>Hourly, because clinics are in different time zones; also at startup, for a machine that is
 * switched off at night. Several instances may run it at once: closing takes the day's lock and
 * looks at its status again.
 */
@Component
class ForgottenDayJob {

    private static final Logger log = LoggerFactory.getLogger(ForgottenDayJob.class);

    private final QueueDayRepository days;
    private final QueueDayService service;
    private final Clock clock;

    ForgottenDayJob(QueueDayRepository days, QueueDayService service, Clock clock) {
        this.days = days;
        this.service = service;
        this.clock = clock;
    }

    /** A failure must not stop the app from starting; the next hourly run tries again. */
    @EventListener(ApplicationReadyEvent.class)
    void atStartup() {
        hourly();
    }

    @Scheduled(cron = "${baari.queue.auto-close-cron:0 5 * * * *}")
    void hourly() {
        try {
            int closed = closeForgotten();
            if (closed > 0) {
                log.info("Closed {} queue day(s) nobody had closed", closed);
            }
        } catch (RuntimeException e) {
            log.error("Could not look for queue days nobody had closed", e);
        }
    }

    /** Closes every day that is over in its clinic's time zone; returns how many. */
    int closeForgotten() {
        // Wide enough for every time zone; the service decides with the clinic's own.
        LocalDate latest = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC).plusDays(1);
        List<UUID> open = days.findByStatusNotAndServiceDateLessThan(QueueDayStatus.CLOSED, latest).stream()
                .map(QueueDayEntity::getId)
                .toList();
        int closed = 0;
        for (UUID dayId : open) {
            try {
                if (service.closeIfForgotten(dayId)) {
                    closed++;
                }
            } catch (RuntimeException e) {
                // One bad day must not keep the others open.
                log.error("Could not close queue day {}", dayId, e);
            }
        }
        return closed;
    }
}
