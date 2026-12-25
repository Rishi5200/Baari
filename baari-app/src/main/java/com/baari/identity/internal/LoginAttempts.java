package com.baari.identity.internal;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Locks a username for 15 minutes after 5 failed logins (PLAN §9.1). State lives in Redis so the
 * lock holds across app instances and restarts.
 *
 * <p>A browser in which the user has logged in before is counted on its own ({@link KnownBrowsers}):
 * strangers share one count per username and can only lock each other out, never the front desk's own
 * computer (ADR 0030).
 *
 * <p>Two keys per username, or per username and known browser:
 *
 * <ul>
 *   <li>{@code login:fail:<user>}: failure counter. {@code INCR} is atomic, so concurrent wrong
 *       guesses can't slip past the limit. Its Redis TTL (15 min) only cleans up old counts.
 *   <li>{@code login:lock:<user>}: the instant the lock ends. Whether the lock is still active is
 *       decided with the injected {@link Clock}, not by Redis expiry, so tests can move time
 *       forward. Redis TTL on this key is again only cleanup.
 * </ul>
 *
 * Unknown usernames are counted too: the lock behaves the same whether or not the user exists.
 */
@Component
class LoginAttempts {

    static final int MAX_FAILURES = 5;
    static final Duration LOCK_DURATION = Duration.ofMinutes(15);

    private static final Logger log = LoggerFactory.getLogger(LoginAttempts.class);

    private final StringRedisTemplate redis;
    private final KnownBrowsers knownBrowsers;
    private final Clock clock;

    LoginAttempts(StringRedisTemplate redis, KnownBrowsers knownBrowsers, Clock clock) {
        this.redis = redis;
        this.knownBrowsers = knownBrowsers;
        this.clock = clock;
    }

    boolean isLocked(String username) {
        String lockedUntil = redis.opsForValue().get(lockKey(subject(username)));
        return lockedUntil != null
                && Instant.ofEpochMilli(Long.parseLong(lockedUntil)).isAfter(clock.instant());
    }

    /** Counts a failed attempt; true if this one locked the login (for this browser, if it is a known one). */
    boolean recordFailure(String username) {
        String subject = subject(username);
        String failKey = failKey(subject);
        Long failures = redis.opsForValue().increment(failKey);
        Long ttl = redis.getExpire(failKey);
        if (ttl != null && ttl < 0) {
            // Checked every time, not only on the first failure: a crash between the two commands
            // would otherwise leave a count that never expires.
            redis.expire(failKey, LOCK_DURATION);
        }
        if (failures != null && failures >= MAX_FAILURES) {
            Instant until = clock.instant().plus(LOCK_DURATION);
            redis.opsForValue().set(lockKey(subject), Long.toString(until.toEpochMilli()), LOCK_DURATION);
            // Start from zero after the lock ends, instead of locking again on the next mistake.
            redis.delete(failKey);
            log.info(
                    "Staff login locked for {} ({}) after {} failed attempts",
                    username,
                    subject.equals(username) ? "unknown browsers" : "one known browser",
                    failures);
            return true;
        }
        return false;
    }

    void recordSuccess(String username) {
        redis.delete(failKey(subject(username)));
    }

    /** What is counted. Nobody can type a known browser's subject as a username: it ends in the hash of a secret. */
    private String subject(String username) {
        return knownBrowsers
                .current(username)
                .map(browser -> username + "|" + browser)
                .orElse(username);
    }

    private static String failKey(String subject) {
        return "login:fail:" + subject;
    }

    private static String lockKey(String subject) {
        return "login:lock:" + subject;
    }
}
