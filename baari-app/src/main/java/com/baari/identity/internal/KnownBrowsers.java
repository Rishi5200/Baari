package com.baari.identity.internal;

import com.baari.common.Secrets;
import jakarta.servlet.http.Cookie;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Remembers in which browsers a staff user has logged in before, so that a stranger's wrong guesses
 * can't lock the front desk out of its own computer (ADR 0030, the "device cookie" idea from OWASP).
 * {@link LoginAttempts} counts such a browser on its own.
 *
 * <p>The cookie is only a random name for the browser. It never logs anyone in: whoever steals it
 * still needs the password and gets the same five tries. Redis keeps its hash, per username, with the
 * time of the last login.
 */
@Component
class KnownBrowsers {

    static final String COOKIE = "baari_browser";
    static final Duration REMEMBERED = Duration.ofDays(90);
    /** Per username; the ones used longest ago are forgotten first. */
    static final int MAX_BROWSERS = 20;

    private static final int TOKEN_BYTES = 32;
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_-]{43}"); // 32 bytes in base64url

    private final StringRedisTemplate redis;
    private final Clock clock;

    KnownBrowsers(StringRedisTemplate redis, Clock clock) {
        this.redis = redis;
        this.clock = clock;
    }

    /** The browser of the current request, if this user has logged in with it before. */
    Optional<String> current(String username) {
        return token().map(Secrets::sha256Hex).filter(browser -> isKnown(username, browser));
    }

    /** After a login. A browser keeps its name, so several people can share the front desk's computer. */
    void rememberCurrent(String username) {
        ServletRequestAttributes web = web();
        if (web == null || web.getResponse() == null) {
            return; // not a login from a browser
        }
        String token = token().orElseGet(() -> Secrets.randomToken(TOKEN_BYTES));
        save(username, Secrets.sha256Hex(token));
        ResponseCookie cookie = ResponseCookie.from(COOKIE, token)
                .path("/")
                .maxAge(REMEMBERED)
                .httpOnly(true)
                .secure(web.getRequest().isSecure())
                .sameSite("Lax")
                .build();
        web.getResponse().addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    /** After a password change or an admin's change: an old browser may belong to whoever had the old password. */
    void forgetAllButCurrent(String username) {
        Optional<String> here = current(username);
        redis.delete(key(username));
        here.ifPresent(browser -> save(username, browser));
    }

    private boolean isKnown(String username, String browser) {
        Double lastLogin = redis.opsForZSet().score(key(username), browser);
        return lastLogin != null
                && Instant.ofEpochMilli(lastLogin.longValue())
                        .isAfter(clock.instant().minus(REMEMBERED));
    }

    private void save(String username, String browser) {
        String key = key(username);
        redis.opsForZSet().add(key, browser, clock.instant().toEpochMilli());
        redis.opsForZSet().removeRange(key, 0, -MAX_BROWSERS - 1L);
        redis.expire(key, REMEMBERED);
    }

    private static Optional<String> token() {
        ServletRequestAttributes web = web();
        Cookie[] cookies = web == null ? null : web.getRequest().getCookies();
        return (cookies == null ? Stream.<Cookie>empty() : Arrays.stream(cookies))
                .filter(cookie -> COOKIE.equals(cookie.getName()))
                .map(Cookie::getValue)
                .filter(value -> value != null && TOKEN.matcher(value).matches())
                .findFirst();
    }

    private static ServletRequestAttributes web() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes web ? web : null;
    }

    private static String key(String username) {
        return "login:browsers:" + username;
    }
}
