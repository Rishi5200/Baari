package com.baari.identity;

import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.access.AccessDeniedHandlerImpl;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationSuccessHandler;
import org.springframework.security.web.csrf.MissingCsrfTokenException;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * Staff authentication (PLAN §9.1): form login, server-side sessions in Redis (Spring Session),
 * CSRF on, session id changed at login (fixation protection, Spring's default), POST logout.
 * Why sessions and not JWT: see docs/adr/0007-sessions-over-jwt.md.
 *
 * <p>Authorization happens twice, on purpose. The URL rules below stop a role at the door (a
 * receptionist can't even open the "new doctor" form). The services check again ({@code
 * Permissions}), so the rule still holds for any future caller that isn't one of these URLs.
 * Tenant isolation (another clinic's id → 404) is only in the services, because only they know
 * which clinic a resource belongs to.
 */
@Configuration
class SecurityConfig {

    /** PLAN §9.1. */
    static final Duration STAFF_IDLE_TIMEOUT = Duration.ofHours(12);

    @Bean
    SecurityFilterChain staffSecurity(HttpSecurity http) throws Exception {
        http.authorizeHttpRequests(auth -> auth
                        // public
                        .requestMatchers("/login", "/error", "/css/**", "/js/**", "/img/**", "/favicon.ico")
                        .permitAll()
                        // Actuator runs on the management port only (not forwarded by Caddy, ADR 0014);
                        // health for container probes, Prometheus for the scraper inside the network.
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/prometheus")
                        .permitAll()
                        // patients have no login; the public code in their link is the key
                        .requestMatchers("/api/public/**")
                        .permitAll()
                        // the clinic's public page, patient pages (join, token) and the TV: the queue id, public code
                        // or display key in the link is the credential; the services check it
                        .requestMatchers("/c/**", "/j/**", "/t/**", "/display/**", "/api/display/**")
                        .permitAll()
                        // queue work is for clinic staff; the platform admin runs no queues
                        .requestMatchers("/api/staff/**")
                        .hasAnyRole("CLINIC_ADMIN", "DOCTOR", "RECEPTIONIST")
                        // the queue console is for clinic staff
                        .requestMatchers("/staff/**")
                        .hasAnyRole("CLINIC_ADMIN", "DOCTOR", "RECEPTIONIST")
                        // platform admin only
                        .requestMatchers("/platform/**")
                        .hasRole("PLATFORM_ADMIN")
                        // every clinic role may look at the doctor and queue lists
                        .requestMatchers(HttpMethod.GET, "/admin/doctors", "/admin/queues")
                        .hasAnyRole("CLINIC_ADMIN", "DOCTOR", "RECEPTIONIST")
                        // the front desk keeps doctors and queues up to date (ADR 0027)
                        .requestMatchers("/admin/doctors/**", "/admin/queues/**")
                        .hasAnyRole("CLINIC_ADMIN", "RECEPTIONIST")
                        // everything else under /admin (staff logins, settings) is for the clinic admin
                        .requestMatchers("/admin/**")
                        .hasRole("CLINIC_ADMIN")
                        .anyRequest()
                        .authenticated())
                // CSRF protects requests a browser sends with the staff session cookie. The public
                // API and the patient pages use no session, so there is nothing to ride on.
                .csrf(csrf -> csrf.ignoringRequestMatchers("/api/public/**", "/j/**", "/t/**"))
                // Not logged in: API clients get a 401, pages redirect to the login page.
                .exceptionHandling(
                        ex -> ex.authenticationEntryPoint(notLoggedIn()).accessDeniedHandler(refused()))
                .formLogin(form -> form.loginPage("/login").successHandler(loggedIn()))
                .logout(logout -> logout.logoutSuccessUrl("/login?logout"));
        return http.build();
    }

    /**
     * Opening the login page already creates a session (it holds the CSRF token), so anyone can create
     * as many as they like. Those end after the short default ({@code spring.session.timeout}); only a
     * real login gets the long one (ADR 0029).
     */
    private static AuthenticationSuccessHandler loggedIn() {
        AuthenticationSuccessHandler home = new SimpleUrlAuthenticationSuccessHandler("/");
        return (request, response, authentication) -> {
            request.getSession().setMaxInactiveInterval((int) STAFF_IDLE_TIMEOUT.toSeconds());
            home.onAuthenticationSuccess(request, response, authentication);
        };
    }

    /**
     * A login form that was left open longer than its session carries a token nobody remembers. That is
     * no attack: show the login page again instead of "not allowed". Everything else stays a 403.
     */
    private static AccessDeniedHandler refused() {
        AccessDeniedHandler forbidden = new AccessDeniedHandlerImpl();
        RequestMatcher login = PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/login");
        return (request, response, exception) -> {
            if (exception instanceof MissingCsrfTokenException
                    && login.matches(request)
                    && request.getParameter("_csrf") != null) {
                response.sendRedirect(request.getContextPath() + "/login?again");
                return;
            }
            forbidden.handle(request, response, exception);
        };
    }

    private static AuthenticationEntryPoint notLoggedIn() {
        RequestMatcher api = PathPatternRequestMatcher.withDefaults().matcher("/api/**");
        AuthenticationEntryPoint unauthorized = new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED);
        AuthenticationEntryPoint loginPage = new LoginUrlAuthenticationEntryPoint("/login");
        return (request, response, exception) ->
                (api.matches(request) ? unauthorized : loginPage).commence(request, response, exception);
    }
}
