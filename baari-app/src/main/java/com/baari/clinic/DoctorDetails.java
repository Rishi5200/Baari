package com.baari.clinic;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Editable fields of a doctor. {@code roomLabel} is optional. */
public record DoctorDetails(
        @NotBlank @Size(max = 120) String name,
        @Size(max = 40) String roomLabel,
        @NotNull WorkingHours hours) {

    /** A doctor without a timetable. */
    public DoctorDetails(String name, String roomLabel) {
        this(name, roomLabel, WorkingHours.NONE);
    }
}
