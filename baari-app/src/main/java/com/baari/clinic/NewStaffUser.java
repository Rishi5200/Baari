package com.baari.clinic;

import com.baari.common.NewPassword;
import com.baari.common.ValidationPatterns;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.util.UUID;

/**
 * A new staff login in the caller's clinic. {@code doctorId} is required for DOCTOR and must be
 * null otherwise.
 */
public record NewStaffUser(
        @NotBlank @Pattern(regexp = ValidationPatterns.USERNAME)
        String username,

        @NewPassword String password,
        @NotNull StaffRole role,
        UUID doctorId) {

    @Override
    public String toString() {
        return "NewStaffUser[username=" + username + ", role=" + role + ", doctorId=" + doctorId + "]";
    }
}
