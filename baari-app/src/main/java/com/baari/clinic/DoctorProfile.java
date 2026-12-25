package com.baari.clinic;

import com.baari.common.InvalidRequestException;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * What patients read about a doctor, so they can tell who to see for their problem (ADR 0027).
 * Everything is optional and in the clinic's own words. Stored as JSON in {@code doctor.profile}.
 *
 * @param speciality e.g. "General physician"
 * @param qualifications e.g. "MBBS, MD (Medicine)"
 * @param treats problems this doctor sees patients for, in words a patient would use
 * @param about a sentence or two
 * @param feeRupees consultation fee; null if the clinic doesn't want to show one
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
@JsonIgnoreProperties(ignoreUnknown = true)
public record DoctorProfile(
        @Size(max = 80) String speciality,
        @Size(max = 120) String qualifications,
        List<String> treats,
        @Size(max = 400) String about,
        @Min(0) @Max(100_000) Integer feeRupees) {

    static final int MAX_TREATS = 12;
    static final int MAX_TREATS_LENGTH = 40;

    /** Nothing filled in yet. */
    public static final DoctorProfile NONE = new DoctorProfile(null, null, List.of(), null, null);

    public DoctorProfile {
        speciality = blankToNull(speciality);
        qualifications = blankToNull(qualifications);
        about = blankToNull(about);
        treats = treats == null
                ? List.of()
                : treats.stream()
                        .map(String::strip)
                        .filter(t -> !t.isEmpty())
                        .distinct()
                        .toList();
        if (treats.size() > MAX_TREATS) {
            throw new InvalidRequestException("Name at most " + MAX_TREATS + " problems.");
        }
        if (treats.stream().anyMatch(t -> t.length() > MAX_TREATS_LENGTH)) {
            throw new InvalidRequestException(
                    "Keep each problem under " + MAX_TREATS_LENGTH + " letters, with commas between them.");
        }
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }
}
