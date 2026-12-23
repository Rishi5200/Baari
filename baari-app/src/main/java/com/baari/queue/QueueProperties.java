package com.baari.queue;

import com.baari.clinic.ClinicSettings;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Queue settings (PLAN §14, {@code baari.queue}). These are the platform's values;
 * {@link #forClinic} applies what a clinic has overridden (ADR 0019).
 *
 * @param maxOpenTokens joins are refused once this many tokens of a day are still open (waiting,
 *     called, in consultation or no-show), so a flood of fake joins can't grow a queue forever
 * @param maxJoinsPerPhone QR joins a day one phone number may make in one queue (PLAN §9.3)
 */
@Validated
@ConfigurationProperties("baari.queue")
record QueueProperties(
        @DefaultValue("3") @Min(0) int noShowGraceMinutes,
        @DefaultValue("2") @Min(1) int recallInsertOffset,
        @DefaultValue("2") @Min(0) int maxConsecutivePriority,
        @DefaultValue("300") @Min(1) int maxOpenTokens,
        @DefaultValue("3") @Min(1) int maxJoinsPerPhone) {

    /** The values in force for a clinic. */
    QueueProperties forClinic(ClinicSettings clinic) {
        return new QueueProperties(
                ClinicSettings.or(clinic.noShowGraceMinutes(), noShowGraceMinutes),
                ClinicSettings.or(clinic.recallInsertOffset(), recallInsertOffset),
                ClinicSettings.or(clinic.maxConsecutivePriority(), maxConsecutivePriority),
                ClinicSettings.or(clinic.maxOpenTokens(), maxOpenTokens),
                ClinicSettings.or(clinic.maxJoinsPerPhone(), maxJoinsPerPhone));
    }

    NextTokenPolicy.Settings policySettings() {
        return new NextTokenPolicy.Settings(maxConsecutivePriority, recallInsertOffset);
    }
}
