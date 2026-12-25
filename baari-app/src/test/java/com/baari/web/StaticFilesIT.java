package com.baari.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.baari.AbstractIntegrationTest;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

/** A phone downloads each version of the stylesheet and scripts once (ADR 0028). */
@AutoConfigureMockMvc
class StaticFilesIT extends AbstractIntegrationTest {

    private static final Pattern FILE = Pattern.compile("(?:href|src)=\"(/(?:css|js|img)/[^\"]+)\"");

    @Autowired
    MockMvc mvc;

    @Test
    void everyFileOfAPageHasItsHashInTheAddressAndIsKeptForAYear() throws Exception {
        List<String> files = filesOf("/login");
        assertThat(files)
                .anyMatch(f -> f.startsWith("/css/app-"))
                .anyMatch(f -> f.startsWith("/js/theme-"))
                .allMatch(f -> f.matches(".+-[0-9a-f]{32}\\.\\w+"));

        for (String file : files) {
            mvc.perform(get(file))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", "max-age=31536000, public"))
                    .andExpect(header().doesNotExist("Set-Cookie"));
        }
    }

    @Test
    void thePageItselfIsNeverKept() throws Exception {
        mvc.perform(get("/login")).andExpect(header().string("Cache-Control", containsString("no-store")));
    }

    /** During a rollout an old instance is asked for a new file. A wrong file kept for a year would be bad. */
    @Test
    void anAddressOfAnotherVersionIsNotFoundAndNotKept() throws Exception {
        mvc.perform(get("/css/app-00000000000000000000000000000000.css"))
                .andExpect(status().isNotFound())
                .andExpect(header().string("Cache-Control", containsString("no-store")));
    }

    /** The theme is applied in the page's head, so the content security policy has to let that script run. */
    @Test
    void theThemeScriptCarriesTheNonceOfItsResponse() throws Exception {
        String policy = "Content-Security-Policy";
        var response = mvc.perform(get("/login")).andReturn().getResponse();
        MatchResult nonce = Pattern.compile("<script nonce=\"([^\"]+)\">")
                .matcher(response.getContentAsString())
                .results()
                .findFirst()
                .orElseThrow();
        assertThat(response.getHeader(policy)).contains("'nonce-" + nonce.group(1) + "'");
        assertThat(response.getContentAsString()).contains("baari-theme");
    }

    @Test
    void theLoginPageHasTheDarkModeSwitch() throws Exception {
        mvc.perform(get("/login"))
                .andExpect(content().string(containsString("class=\"theme\"")))
                .andExpect(content().string(containsString("Light mode")));
    }

    private List<String> filesOf(String page) throws Exception {
        String html = mvc.perform(get(page)).andReturn().getResponse().getContentAsString();
        return FILE.matcher(html).results().map(m -> m.group(1)).toList();
    }
}
