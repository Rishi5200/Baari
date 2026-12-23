package com.baari.clinic;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * What a clinic has chosen to run differently from the platform (PLAN §14, ADR 0019). A null field
 * means "use the platform's value", so a clinic that never touched a setting follows later changes
 * to the default. Stored as JSON in {@code clinic.settings}; the limits keep one clinic's choice
 * from switching off a protection such as the cap on open tokens.
 *
 * @param defaultServiceMinutes consultation length assumed until there is enough history
 * @param noShowGraceMinutes how long a called patient has before they can be marked a no-show
 * @param recallInsertOffset how many waiting patients a recalled no-show goes behind
 * @param maxConsecutivePriority PRIORITY patients called in a row before a NORMAL one
 * @param maxOpenTokens joins are refused once this many tokens of a day are open
 * @param maxJoinsPerPhone QR joins one phone may make per queue and day
 * @param notifyAheadCount patients at this position or better are told to come back
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public record ClinicSettings(
        @Min(1) @Max(60) Integer defaultServiceMinutes,
        @Min(0) @Max(30) Integer noShowGraceMinutes,
        @Min(1) @Max(20) Integer recallInsertOffset,
        @Min(0) @Max(10) Integer maxConsecutivePriority,
        @Min(1) @Max(1000) Integer maxOpenTokens,
        @Min(1) @Max(10) Integer maxJoinsPerPhone,
        @Min(1) @Max(20) Integer notifyAheadCount) {

    /** Nothing chosen: every setting follows the platform. */
    public static final ClinicSettings NONE = new ClinicSettings(null, null, null, null, null, null, null);

    /** The clinic's choice, or the platform's value if it has made none. */
    public static int or(Integer chosen, int platformValue) {
        return chosen == null ? platformValue : chosen;
    }
}
