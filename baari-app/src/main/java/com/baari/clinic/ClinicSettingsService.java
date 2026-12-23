package com.baari.clinic;

import com.baari.clinic.internal.ClinicEntity;
import com.baari.clinic.internal.ClinicRepository;
import com.baari.common.NotFoundException;
import jakarta.validation.Valid;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

/** The clinic admin's own settings. The clinic always comes from the caller. */
@Service
@Validated
public class ClinicSettingsService {

    private final ClinicRepository clinics;

    ClinicSettingsService(ClinicRepository clinics) {
        this.clinics = clinics;
    }

    @Transactional(readOnly = true)
    public ClinicSettings get(StaffPrincipal caller) {
        return clinicOf(caller).getSettings();
    }

    /** Replaces all settings: a field left null goes back to the platform's value. */
    @Transactional
    public void update(StaffPrincipal caller, @Valid ClinicSettings settings) {
        clinicOf(caller).updateSettings(settings);
    }

    private ClinicEntity clinicOf(StaffPrincipal caller) {
        return clinics.findById(Permissions.requireClinicAdmin(caller))
                .orElseThrow(() -> new NotFoundException("Clinic"));
    }
}
