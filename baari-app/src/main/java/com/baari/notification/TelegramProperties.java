package com.baari.notification;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings under {@code baari.notifications.telegram} (ADR 0022). Without a bot token Telegram is off.
 *
 * @param token the bot's secret from @BotFather; whoever has it controls the bot
 * @param apiUrl the Bot API; tests point it at a stand-in
 * @param pollSeconds how long one request waits for new messages before it returns empty
 */
@ConfigurationProperties("baari.notifications.telegram")
record TelegramProperties(String token, String apiUrl, Integer pollSeconds) {

    TelegramProperties {
        token = token == null ? "" : token.strip();
        apiUrl = apiUrl == null || apiUrl.isBlank() ? "https://api.telegram.org" : apiUrl;
        pollSeconds = pollSeconds == null ? 25 : pollSeconds;
    }

    boolean enabled() {
        return !token.isEmpty();
    }

    /** Never prints the token. */
    @Override
    public String toString() {
        return "TelegramProperties[enabled=" + enabled() + ", apiUrl=" + apiUrl + "]";
    }
}
