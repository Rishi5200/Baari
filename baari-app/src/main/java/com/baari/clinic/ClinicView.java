package com.baari.clinic;

import java.time.ZoneId;
import java.util.UUID;

/** Read model of a clinic (tenant). {@code address} and {@code phone} are public and may be null. */
public record ClinicView(UUID id, String slug, String name, ZoneId timezone, String address, String phone) {}
