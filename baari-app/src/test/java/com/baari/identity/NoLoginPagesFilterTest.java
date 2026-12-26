package com.baari.identity;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

@Tag("unit")
class NoLoginPagesFilterTest {

    private static List<String> cookiesSeenBy(String path, Cookie... sent) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        request.setCookies(sent);
        MockFilterChain page = new MockFilterChain();
        new NoLoginPagesFilter().doFilter(request, new MockHttpServletResponse(), page);
        Cookie[] seen = ((HttpServletRequest) page.getRequest()).getCookies();
        return seen == null ? null : Arrays.stream(seen).map(Cookie::getName).toList();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "/c/sharma-clinic",
                "/j/sharma-clinic/dr-sharma",
                "/t/abc/slip",
                "/api/public/tokens/abc/stream",
                "/display/1",
                "/api/display/queues/1/join-link"
            })
    void patientPagesAndTheTvDontSeeTheStaffSession(String path) throws Exception {
        assertThat(cookiesSeenBy(path, new Cookie("SESSION", "s"), new Cookie("lang", "hi")))
                .containsExactly("lang");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", "/login", "/staff/queues", "/api/staff/queues/1/board", "/admin/doctors", "/clinics"})
    void allOtherPagesDo(String path) throws Exception {
        assertThat(cookiesSeenBy(path, new Cookie("SESSION", "s"))).containsExactly("SESSION");
    }

    @Test
    void aRequestWithoutCookiesIsFine() throws Exception {
        assertThat(cookiesSeenBy("/c/sharma-clinic")).isNullOrEmpty();
    }
}
