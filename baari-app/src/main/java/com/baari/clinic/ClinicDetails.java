package com.baari.clinic;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** How a clinic presents itself to patients. The slug is not here: it is printed on posters. */
public record ClinicDetails(
        @NotBlank @Size(max = 120) String name,
        @Size(max = 200) String address,

        @Pattern(regexp = "|[+0-9][0-9 ()-]{4,19}", message = "use digits, spaces, + and - only")
        String phone) {}
