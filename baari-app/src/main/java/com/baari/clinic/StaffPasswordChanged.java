package com.baari.clinic;

import java.util.UUID;

/**
 * A staff user changed their own password. After the commit, the identity module ends that
 * user's other sessions, so a session opened with the old password stops working.
 */
public record StaffPasswordChanged(UUID userId, String username) {}
