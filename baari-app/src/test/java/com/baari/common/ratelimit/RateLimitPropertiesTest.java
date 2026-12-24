package com.baari.common.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

@Tag("unit")
class RateLimitPropertiesTest {

    private static RateLimitProperties bind(Map<String, String> settings) {
        return new Binder(new MapConfigurationPropertySource(settings))
                .bindOrCreate("baari.rate-limit", RateLimitProperties.class);
    }

    /** Everyone on the clinic's Wi-Fi has the same address. */
    @Test
    void byDefaultAFullWaitingRoomCanUseOneAddress() {
        RateLimitProperties limits = bind(Map.of());
        int patients = 100;

        assertThat(limits.enabled()).isTrue();
        assertThat(limits.tokenPagePerMinute())
                .as("each patient opens the page a few times a minute")
                .isGreaterThanOrEqualTo(5 * patients);
        assertThat(limits.joinPerMinute())
                .as("a rush at opening time: one join every two seconds")
                .isGreaterThanOrEqualTo(30);
        assertThat(limits.loginPerMinute()).as("password guessing stays slow").isLessThanOrEqualTo(10);
    }

    @Test
    void aClinicCanSetItsOwnLimits() {
        RateLimitProperties limits =
                bind(Map.of("baari.rate-limit.join-per-minute", "7", "baari.rate-limit.enabled", "false"));

        assertThat(limits.joinPerMinute()).isEqualTo(7);
        assertThat(limits.enabled()).isFalse();
    }
}
