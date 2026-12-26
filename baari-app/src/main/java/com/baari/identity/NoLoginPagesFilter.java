package com.baari.identity;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.server.PathContainer;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

/**
 * Patient pages and the TV don't care who is logged in, so the staff session cookie is ignored there.
 * Spring looks a session up on every page that comes with a cookie, whether the page uses it or not.
 * Without this, a phone or computer that was once used for a staff login could not open the patient
 * pages while Redis is away (ADR 0031).
 *
 * <p>Runs before Spring Session's filter ({@code Integer.MIN_VALUE + 50}), which reads the cookie.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 45)
class NoLoginPagesFilter extends OncePerRequestFilter {

    /** The addresses anyone may open; {@link SecurityConfig} permits exactly these. */
    static final String[] PATHS = {"/api/public/**", "/c/**", "/j/**", "/t/**", "/display/**", "/api/display/**"};

    /** Spring Session's default name. */
    static final String SESSION_COOKIE = "SESSION";

    private static final List<PathPattern> PATTERNS =
            Arrays.stream(PATHS).map(PathPatternParser.defaultInstance::parse).toList();

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        PathContainer path = PathContainer.parsePath(request.getRequestURI());
        return PATTERNS.stream().noneMatch(p -> p.matches(path));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        chain.doFilter(new WithoutSessionCookie(request), response);
    }

    private static final class WithoutSessionCookie extends HttpServletRequestWrapper {

        WithoutSessionCookie(HttpServletRequest request) {
            super(request);
        }

        @Override
        public Cookie[] getCookies() {
            Cookie[] cookies = super.getCookies();
            return cookies == null
                    ? null
                    : Arrays.stream(cookies)
                            .filter(cookie -> !SESSION_COOKIE.equals(cookie.getName()))
                            .toArray(Cookie[]::new);
        }
    }
}
