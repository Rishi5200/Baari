package com.baari.clinic;

import java.time.ZoneId;
import java.util.Objects;

/**
 * A queue together with its clinic's time zone, which decides the queue's service date, and its
 * clinic's settings. For the queue module; no caller check is done to build it, so callers do their own access check.
 */
public record QueueInfo(ServiceQueueView queue, ZoneId timezone, ClinicSettings settings) {

    public QueueInfo {
        Objects.requireNonNull(queue, "queue");
        Objects.requireNonNull(timezone, "timezone");
        Objects.requireNonNull(settings, "settings");
    }
}
