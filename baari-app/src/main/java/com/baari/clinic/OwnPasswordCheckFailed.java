package com.baari.clinic;

/**
 * Someone signed in as this user gave a wrong current password on the change-password page. The
 * identity module counts it like a failed login (ADR 0016), so the page can't be used to guess the
 * password faster than the login form can.
 */
public record OwnPasswordCheckFailed(String username) {}
