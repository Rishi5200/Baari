package com.baari.common.redis;

import io.lettuce.core.ClientOptions;
import io.lettuce.core.resource.Delay;
import java.time.Duration;
import org.springframework.boot.data.redis.autoconfigure.ClientResourcesBuilderCustomizer;
import org.springframework.boot.data.redis.autoconfigure.LettuceClientOptionsBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Redis may be away for a while without taking the patients' pages with it (ADR 0031). The time
 * limits themselves are in {@code application.yml} ({@code spring.data.redis}).
 */
@Configuration
class RedisConfig {

    /**
     * While the connection is down, commands fail at once. By default they wait in a queue for the
     * connection to return, and the visitor waits with them.
     */
    @Bean
    LettuceClientOptionsBuilderCustomizer failWhileDisconnected() {
        return options -> options.disconnectedBehavior(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS);
    }

    /**
     * Tries to reconnect every second. By default the pauses grow to 30 s, so after a longer outage
     * staff would be kept out for up to 30 s although Redis is back.
     */
    @Bean
    ClientResourcesBuilderCustomizer reconnectEverySecond() {
        return resources -> resources.reconnectDelay(Delay.constant(Duration.ofSeconds(1)));
    }
}
