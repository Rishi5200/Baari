package com.baari.notification;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Stands in for Telegram's Bot API: keeps updates until they are confirmed and records messages. */
class FakeTelegram implements AutoCloseable {

    static final String TOKEN = "12345:test-Token_secret";

    record Sent(String chatId, String text) {}

    final List<Sent> sent = new CopyOnWriteArrayList<>();
    final AtomicLong sendAttempts = new AtomicLong();

    /** When set, sendMessage answers with this error (JSON) instead. */
    volatile String sendError;

    private final JsonMapper json = new JsonMapper();
    private final Map<Long, String> updates = new TreeMap<>();
    private final HttpServer server;
    private long nextId = 1;

    FakeTelegram() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/bot" + TOKEN + "/", this::answer);
        server.start();
    }

    String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    synchronized long receive(long chatId, String text, String language) {
        long id = nextId++;
        updates.put(
                id,
                json.writeValueAsString(Map.of(
                        "update_id",
                        id,
                        "message",
                        Map.of(
                                "message_id",
                                id,
                                "from",
                                Map.of("id", chatId, "language_code", language),
                                "chat",
                                Map.of("id", chatId, "type", "private"),
                                "text",
                                text))));
        return id;
    }

    /** An update that is not a text in a private chat, for example a photo in a group. */
    synchronized long receiveOther() {
        long id = nextId++;
        updates.put(id, "{\"update_id\":" + id + ",\"message\":{\"chat\":{\"id\":-5,\"type\":\"group\"}}}");
        return id;
    }

    synchronized boolean confirmed(long updateId) {
        return !updates.containsKey(updateId);
    }

    List<String> sentTo(long chatId) {
        return sent.stream()
                .filter(s -> s.chatId().equals(Long.toString(chatId)))
                .map(Sent::text)
                .toList();
    }

    private void answer(HttpExchange exchange) throws IOException {
        JsonNode body = json.readTree(exchange.getRequestBody().readAllBytes());
        String path = exchange.getRequestURI().getPath();
        String answer = switch (path.substring(path.lastIndexOf('/') + 1)) {
            case "getMe" -> "{\"ok\":true,\"result\":{\"id\":1,\"username\":\"baari_test_bot\"}}";
            case "getUpdates" -> unconfirmed(body.path("offset").asLong());
            case "sendMessage" -> send(body);
            default -> "{\"ok\":false,\"error_code\":404,\"description\":\"Not Found\"}";
        };
        byte[] bytes = answer.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private String unconfirmed(long offset) {
        try {
            Thread.sleep(50); // a short "long poll"
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        synchronized (this) {
            updates.keySet().removeIf(id -> id < offset);
            return "{\"ok\":true,\"result\":[" + String.join(",", updates.values()) + "]}";
        }
    }

    private String send(JsonNode body) {
        sendAttempts.incrementAndGet();
        if (sendError != null) {
            return sendError;
        }
        sent.add(new Sent(body.path("chat_id").asString(), body.path("text").asString()));
        return "{\"ok\":true,\"result\":{}}";
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
