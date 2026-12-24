package com.baari.notification;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The three Bot API calls we need. The bot token is part of every URL, so exceptions of the HTTP
 * client are never passed on: their messages can contain the URL.
 */
@Component
class TelegramApi {

    private static final Pattern TOKEN = Pattern.compile("\\d+:[A-Za-z0-9_-]+");
    private static final Duration TIMEOUT = Duration.ofSeconds(5);
    static final Duration DEFAULT_RETRY = Duration.ofSeconds(5);

    /** A text message someone sent to the bot in a private chat; other updates have no text. */
    record Update(long id, Long chatId, String text, String languageCode) {}

    private final TelegramProperties props;
    private final JsonMapper json;
    private final HttpClient http =
            HttpClient.newBuilder().connectTimeout(TIMEOUT).build();

    TelegramApi(TelegramProperties props, JsonMapper json) {
        if (props.enabled() && !TOKEN.matcher(props.token()).matches()) {
            throw new IllegalStateException(
                    "baari.notifications.telegram.token is not a bot token (expected digits, a colon, then letters)");
        }
        this.props = props;
        this.json = json;
    }

    /** The bot's user name, needed for the link patients tap. */
    String botUsername() {
        return call("getMe", Map.of(), TIMEOUT).path("username").asString();
    }

    /**
     * Waits up to {@code pollSeconds} for messages. Asking for {@code offset} tells Telegram that
     * everything before it is handled; 0 returns whatever is still unhandled.
     */
    List<Update> updates(long offset) {
        JsonNode result = call(
                "getUpdates",
                Map.of("offset", offset, "timeout", props.pollSeconds(), "allowed_updates", List.of("message")),
                Duration.ofSeconds(props.pollSeconds()).plus(TIMEOUT));
        List<Update> updates = new ArrayList<>();
        for (JsonNode update : result) {
            JsonNode message = update.path("message");
            boolean usable = "private".equals(message.path("chat").path("type").asString("")) && message.has("text");
            updates.add(new Update(
                    update.path("update_id").asLong(),
                    usable ? message.path("chat").path("id").asLong() : null,
                    usable ? message.path("text").asString() : null,
                    message.path("from").path("language_code").asString("")));
        }
        return updates;
    }

    void sendMessage(String chatId, String text) {
        call("sendMessage", Map.of("chat_id", chatId, "text", text), TIMEOUT);
    }

    private JsonNode call(String method, Map<String, Object> body, Duration timeout) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(props.apiUrl() + "/bot" + props.token() + "/" + method))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                .build();
        JsonNode answer;
        try {
            answer = json.readTree(
                    http.send(request, HttpResponse.BodyHandlers.ofString()).body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ChannelUnavailableException("Telegram " + method + " interrupted", DEFAULT_RETRY);
        } catch (IOException | JacksonException e) {
            throw new ChannelUnavailableException(
                    "Telegram " + method + " failed: " + e.getClass().getSimpleName(), DEFAULT_RETRY);
        }
        if (answer.path("ok").asBoolean(false)) {
            return answer.path("result");
        }
        int code = answer.path("error_code").asInt(0);
        String problem = "Telegram " + method + " refused: " + code + " "
                + answer.path("description").asString("");
        if (code == 429 || code >= 500) {
            throw new ChannelUnavailableException(
                    problem,
                    Duration.ofSeconds(
                            answer.path("parameters").path("retry_after").asLong(DEFAULT_RETRY.toSeconds())));
        }
        throw new IllegalStateException(problem);
    }
}
