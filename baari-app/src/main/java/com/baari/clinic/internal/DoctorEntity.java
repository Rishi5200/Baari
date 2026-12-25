package com.baari.clinic.internal;

import com.baari.clinic.DaysOff;
import com.baari.clinic.DoctorDetails;
import com.baari.clinic.DoctorProfile;
import com.baari.clinic.DoctorView;
import com.baari.clinic.WorkingHours;
import com.baari.common.AssignedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** A doctor of one clinic. Doctors are deactivated, never deleted: tokens will reference them. */
@Entity
@Table(name = "doctor")
public class DoctorEntity extends AssignedIdEntity {

    // Plain foreign-key column rather than a @ManyToOne: aggregates refer to each other by id.
    @Column(name = "clinic_id", nullable = false, updatable = false)
    private UUID clinicId;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "room_label")
    private String roomLabel;

    @Column(name = "active", nullable = false)
    private boolean active;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "hours", nullable = false)
    private WorkingHours hours = WorkingHours.NONE;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "profile", nullable = false)
    private DoctorProfile profile = DoctorProfile.NONE;

    @Column(name = "off_from")
    private LocalDate offFrom;

    @Column(name = "off_until")
    private LocalDate offUntil;

    protected DoctorEntity() {}

    public DoctorEntity(UUID id, UUID clinicId, String name, String roomLabel) {
        super(id);
        this.clinicId = Objects.requireNonNull(clinicId, "clinicId");
        this.name = Objects.requireNonNull(name, "name");
        this.roomLabel = roomLabel;
        this.active = true;
    }

    public UUID getClinicId() {
        return clinicId;
    }

    public void update(DoctorDetails details) {
        this.name = Objects.requireNonNull(details.name(), "name");
        this.roomLabel = details.roomLabel();
        this.hours = Objects.requireNonNull(details.hours(), "hours");
        this.profile = Objects.requireNonNull(details.profile(), "profile");
        this.offFrom = details.daysOff() == null ? null : details.daysOff().from();
        this.offUntil = details.daysOff() == null ? null : details.daysOff().until();
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public DoctorView toView() {
        DaysOff daysOff = offFrom == null ? null : new DaysOff(offFrom, offUntil);
        return new DoctorView(getId(), clinicId, name, roomLabel, active, hours, profile, daysOff);
    }
}
