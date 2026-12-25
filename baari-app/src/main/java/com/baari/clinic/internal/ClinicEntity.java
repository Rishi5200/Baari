package com.baari.clinic.internal;

import com.baari.clinic.ClinicDetails;
import com.baari.clinic.ClinicSettings;
import com.baari.clinic.ClinicView;
import com.baari.common.AssignedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * A clinic (tenant). {@code settings} holds only what the clinic chose to override (ADR 0019).
 */
@Entity
@Table(name = "clinic")
public class ClinicEntity extends AssignedIdEntity {

    @Column(name = "slug", nullable = false, updatable = false)
    private String slug;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "timezone", nullable = false)
    private String timezone;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "settings", nullable = false)
    private ClinicSettings settings = ClinicSettings.NONE;

    @Column(name = "address")
    private String address;

    @Column(name = "phone")
    private String phone;

    protected ClinicEntity() {}

    public ClinicEntity(UUID id, String slug, String name, ZoneId timezone, Instant createdAt) {
        super(id);
        this.slug = Objects.requireNonNull(slug, "slug");
        this.name = Objects.requireNonNull(name, "name");
        this.timezone = Objects.requireNonNull(timezone, "timezone").getId();
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
    }

    public String getSlug() {
        return slug;
    }

    public ClinicSettings getSettings() {
        return settings;
    }

    public void updateSettings(ClinicSettings settings) {
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    public void update(ClinicDetails details) {
        this.name = Objects.requireNonNull(details.name(), "name");
        this.address = blankToNull(details.address());
        this.phone = blankToNull(details.phone());
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }

    public ClinicView toView() {
        return new ClinicView(getId(), slug, name, ZoneId.of(timezone), address, phone);
    }
}
