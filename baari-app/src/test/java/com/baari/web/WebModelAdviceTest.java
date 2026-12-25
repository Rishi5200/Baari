package com.baari.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@Tag("unit")
class WebModelAdviceTest {

    @ParameterizedTest
    @CsvSource({
        "/, today",
        "/staff/queues, today",
        "/staff/queues/0199f0c4-0000-7000-8000-000000000000, today",
        "/admin/queues/new, queues",
        "/admin/doctors, doctors",
        "/admin/staff/1, staff",
        "/admin/settings, settings",
        "/staff/analytics, reports",
        "/admin/accuracy, reports",
        "/platform/clinics, clinics",
        "/account/password,",
        "/j/sharma-clinic/general,",
    })
    void eachPageLightsUpItsOwnMenuEntry(String path, String section) {
        assertThat(WebModelAdvice.section(path)).isEqualTo(section);
    }
}
