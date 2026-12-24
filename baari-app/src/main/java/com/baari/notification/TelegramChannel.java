package com.baari.notification;

import com.baari.common.crypto.FieldCipher;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Sends alerts to patients who linked their Telegram chat to their token (PLAN §11.4, ADR 0022). */
@Component
class TelegramChannel implements NotificationChannel {

    private final TelegramProperties props;
    private final TelegramApi api;
    private final JdbcClient jdbc;
    private final FieldCipher cipher;

    TelegramChannel(TelegramProperties props, TelegramApi api, JdbcClient jdbc, FieldCipher cipher) {
        this.props = props;
        this.api = api;
        this.jdbc = jdbc;
        this.cipher = cipher;
    }

    @Override
    public String name() {
        return "TELEGRAM";
    }

    @Override
    public boolean canReach(UUID tokenId) {
        return props.enabled() && chat(tokenId).isPresent();
    }

    @Override
    public void send(UUID tokenId, String text) {
        byte[] chat = chat(tokenId).orElseThrow(() -> new IllegalStateException("the Telegram link is gone"));
        api.sendMessage(cipher.decrypt(chat), text);
    }

    private Optional<byte[]> chat(UUID tokenId) {
        return jdbc.sql("SELECT telegram_chat_id_enc FROM patient_channel WHERE token_id = ?")
                .param(tokenId)
                .query((rs, n) -> rs.getBytes(1))
                .optional();
    }
}
