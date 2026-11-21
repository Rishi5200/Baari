package com.baari.identity.internal;

import com.baari.clinic.OwnPasswordCheckFailed;
import com.baari.clinic.StaffPasswordChanged;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Session and lockout side of changing one's own password (ADR 0016). Sessions are found by user
 * name through Spring Session's principal index, which is why the Redis repository is the indexed one
 * ({@code spring.session.data.redis.repository-type: indexed}).
 */
@Component
class PasswordChangeListener {

    private static final Logger log = LoggerFactory.getLogger(PasswordChangeListener.class);

    private final LoginAttempts loginAttempts;
    private final FindByIndexNameSessionRepository<? extends Session> sessions;

    PasswordChangeListener(LoginAttempts loginAttempts, FindByIndexNameSessionRepository<? extends Session> sessions) {
        this.loginAttempts = loginAttempts;
        this.sessions = sessions;
    }

    /**
     * A wrong current password counts like a wrong login password. When it locks the account, every
     * session of the user ends too, the current one included: someone guessing from inside a session
     * is most likely not its owner, and otherwise could keep guessing past the lock.
     */
    @EventListener
    void onWrongCurrentPassword(OwnPasswordCheckFailed event) {
        String username = StaffUserDetailsService.normalise(event.username());
        if (loginAttempts.recordFailure(username)) {
            int ended = endSessions(username, currentSessionId());
            // The current session is invalidated through the request, not deleted from Redis behind
            // its back: Spring Session would otherwise write it back when this request finishes.
            if (currentRequest() != null && currentRequest().getSession(false) != null) {
                currentRequest().getSession(false).invalidate();
                ended++;
            }
            log.info("Ended {} session(s) of {} after repeated wrong current passwords", ended, username);
        }
    }

    /** After a change, sessions opened elsewhere with the old password end; this browser stays in. */
    @TransactionalEventListener
    void onPasswordChanged(StaffPasswordChanged event) {
        String username = StaffUserDetailsService.normalise(event.username());
        loginAttempts.recordSuccess(username);
        int ended = endSessions(username, currentSessionId());
        log.info("Password changed for {}; ended {} other session(s)", username, ended);
    }

    private int endSessions(String username, String keep) {
        Set<String> ids = sessions.findByPrincipalName(username).keySet();
        int ended = 0;
        for (String id : ids) {
            if (!id.equals(keep)) {
                sessions.deleteById(id);
                ended++;
            }
        }
        return ended;
    }

    /** The session of the request making the change, if the change came from a web request. */
    private static String currentSessionId() {
        HttpServletRequest request = currentRequest();
        HttpSession session = request == null ? null : request.getSession(false);
        return session == null ? null : session.getId();
    }

    private static HttpServletRequest currentRequest() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
                ? attributes.getRequest()
                : null;
    }
}
