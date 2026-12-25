package com.baari.clinic;

import java.util.List;
import java.util.Objects;

/**
 * What anyone may see about a clinic: its doctors and queues, no secrets and no patients.
 *
 * @param doctors active doctors, by name
 * @param queues queues in use, by slug
 */
public record PublicClinic(ClinicView clinic, List<DoctorView> doctors, List<ServiceQueueView> queues) {

    public PublicClinic {
        Objects.requireNonNull(clinic, "clinic");
        doctors = List.copyOf(doctors);
        queues = List.copyOf(queues);
    }
}
