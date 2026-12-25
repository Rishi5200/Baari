package com.baari.clinic;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Editable fields of a doctor. {@code roomLabel} and {@code daysOff} are optional. */
public record DoctorDetails(
        @NotBlank @Size(max = 120) String name,
        @Size(max = 40) String roomLabel,
        @NotNull WorkingHours hours,
        @NotNull @Valid DoctorProfile profile,
        DaysOff daysOff) {

    public DoctorDetails(String name, String roomLabel, WorkingHours hours) {
        this(name, roomLabel, hours, DoctorProfile.NONE, null);
    }

    /** A doctor without a timetable. */
    public DoctorDetails(String name, String roomLabel) {
        this(name, roomLabel, WorkingHours.NONE);
    }
}
