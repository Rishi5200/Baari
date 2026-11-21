package com.baari.clinic;

import com.baari.clinic.internal.StaffUserEntity;
import com.baari.clinic.internal.StaffUserRepository;
import com.baari.common.NotFoundException;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

/**
 * A logged-in staff user changes their own password, whatever their role (ADR 0016). This is the only
 * way a platform admin, who belongs to no clinic, can change theirs. Resetting someone else's
 * password is a clinic admin action in {@link StaffAdminService}.
 */
@Service
@Validated
public class OwnPasswordService {

    private final StaffUserRepository staff;
    private final PasswordEncoder passwordEncoder;
    private final ApplicationEventPublisher events;

    OwnPasswordService(StaffUserRepository staff, PasswordEncoder passwordEncoder, ApplicationEventPublisher events) {
        this.staff = staff;
        this.passwordEncoder = passwordEncoder;
        this.events = events;
    }

    /**
     * Changes the caller's password. The account is always the caller's own (there is no user id
     * parameter), and the current password must be given again, so a session left open on a shared
     * reception PC is not enough to take over the login.
     *
     * @throws WrongPasswordException if {@code currentPassword} is wrong (also counted as a failed login)
     */
    @Transactional
    public void change(
            StaffPrincipal caller,
            @NotNull String currentPassword,
            @NotBlank @Size(min = 8, max = 72) String newPassword) {
        StaffUserEntity user = staff.findById(caller.userId())
                .filter(StaffUserEntity::isEnabled)
                .orElseThrow(() -> new NotFoundException("Staff user"));
        if (!passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
            // Published now, not after commit: there is nothing to commit, and the count must happen.
            events.publishEvent(new OwnPasswordCheckFailed(user.getUsername()));
            throw new WrongPasswordException();
        }
        user.changePasswordHash(passwordEncoder.encode(newPassword));
        events.publishEvent(new StaffPasswordChanged(user.getId(), user.getUsername()));
    }
}
