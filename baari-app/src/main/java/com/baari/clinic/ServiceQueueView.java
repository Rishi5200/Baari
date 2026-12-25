package com.baari.clinic;

import java.util.Set;
import java.util.UUID;

/**
 * Read model of a service queue. Secrets (display key hash, QR secret) are deliberately left out.
 *
 * @param active false once the clinic has switched the queue off: it can't be opened any more
 */
public record ServiceQueueView(
        UUID id,
        UUID clinicId,
        String slug,
        String name,
        QueueMode mode,
        QrMode qrMode,
        String displayCodePrefix,
        Set<UUID> doctorIds,
        boolean active) {

    public ServiceQueueView {
        doctorIds = Set.copyOf(doctorIds);
    }
}
