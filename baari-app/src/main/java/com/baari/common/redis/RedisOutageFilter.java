package com.baari.common.redis;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.RedisSystemException;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Staff logins live in Redis, so without it nobody can tell who is asking (ADR 0031). Those requests
 * get a short "try again in a moment" (503). The usual error page can't be used: drawing it asks for
 * the login too, fails again, and the browser would show an empty page.
 *
 * <p>Runs around Spring Session's filter ({@code Integer.MIN_VALUE + 50}), which is where the
 * exceptions come from.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 40)
class RedisOutageFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RedisOutageFilter.class);

    private static final String RETRY_AFTER_SECONDS = "5";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            chain.doFilter(request, response);
        } catch (ServletException | RuntimeException e) {
            if (!causedByRedis(e) || response.isCommitted()) {
                throw e;
            }
            log.warn("Redis is unavailable, answering 503: {}", e.toString());
            tryAgain(request, response);
        }
    }

    static boolean causedByRedis(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t instanceof RedisConnectionFailureException
                    || t instanceof RedisSystemException
                    // a Redis command over its time limit; database queries have none
                    || t instanceof QueryTimeoutException) {
                return true;
            }
        }
        return false;
    }

    private static void tryAgain(HttpServletRequest request, HttpServletResponse response) throws IOException {
        response.reset();
        response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
        response.setHeader("Retry-After", RETRY_AFTER_SECONDS);
        response.setHeader("Cache-Control", "no-store");
        if (request.getRequestURI().startsWith("/api/")) {
            response.setContentType("application/problem+json");
            // as bytes: a writer would add a charset, which JSON doesn't have
            response.getOutputStream()
                    .print("{\"type\":\"https://baari.app/problems/temporarily-unavailable\","
                            + "\"title\":\"Service Unavailable\",\"status\":503,"
                            + "\"detail\":\"Staff logins can't be checked right now. Please try again in a moment.\"}");
        } else {
            response.setContentType("text/plain;charset=UTF-8");
            response.getWriter().write("""
                            The staff pages are not available right now. The queue is safe. \
                            Please try again in a moment.

                            अभी स्टाफ़ के पेज नहीं खुल रहे हैं। कतार सुरक्षित है। \
                            कृपया थोड़ी देर में फिर से कोशिश करें।
                            """);
        }
    }
}
