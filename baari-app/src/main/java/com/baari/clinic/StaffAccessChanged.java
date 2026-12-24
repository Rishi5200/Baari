package com.baari.clinic;

import java.util.UUID;

/**
 * A clinic admin disabled a staff login, changed its role or doctor, or reset its password. After
 * the commit, the identity module ends that user's sessions. A session carries the role it was
 * opened with, so without this the old access would last until the session timed out.
 */
public record StaffAccessChanged(UUID userId, String username) {}
