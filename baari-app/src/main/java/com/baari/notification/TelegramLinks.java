package com.baari.notification;

import com.baari.common.NotFoundException;
import com.baari.common.crypto.FieldCipher;
import com.baari.queue.PatientLanguage;
import com.baari.queue.QueueQueryService;
import com.baari.queue.TokenAlertView;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.context.MessageSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Links a Telegram chat to a token when the patient taps "Get alerts on Telegram" and presses Start:
 * Telegram then sends the bot {@code /start <publicCode>}. The public code is the patient's secret,
 * so whoever has it may link, exactly as they may open the token page.
 */
@Component
class TelegramLinks {

    private static final Pattern START = Pattern.compile("/start(?:\\s+(\\S+))?\\s*");

    private final QueueQueryService queues;
    private final NotificationPlanner planner;
    private final MessageSource messages;
    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final FieldCipher cipher;
    private final Clock clock;

    TelegramLinks(
            QueueQueryService queues,
            NotificationPlanner planner,
            MessageSource messages,
            JdbcClient jdbc,
            TransactionTemplate tx,
            FieldCipher cipher,
            Clock clock) {
        this.queues = queues;
        this.planner = planner;
        this.messages = messages;
        this.jdbc = jdbc;
        this.tx = tx;
        this.cipher = cipher;
        this.clock = clock;
    }

    /** Handles one message and returns the answer, or empty when it is not a start command. */
    Optional<String> handle(TelegramApi.Update message) {
        Matcher start = START.matcher(message.text());
        if (!start.matches()) {
            return Optional.empty();
        }
        Optional<TokenAlertView> found = Optional.ofNullable(start.group(1)).flatMap(this::token);
        if (found.isEmpty()) {
            Locale locale = PatientLanguage.of(Locale.forLanguageTag(message.languageCode()))
                    .locale();
            return Optional.of(messages.getMessage("telegram.unknown", null, locale));
        }
        TokenAlertView token = found.get();
        String answer = switch (token.status()) {
            case WAITING, NO_SHOW -> "telegram.linked"; // an absent patient may be called again
            case CALLED -> "notify.called";
            case IN_CONSULTATION, COMPLETED, CANCELLED, EXPIRED -> "telegram.finished";
        };
        if (!answer.equals("telegram.finished")) {
            // the link and the alert that is already due are stored together
            tx.executeWithoutResult(status -> link(token, message.chatId()));
        }
        return Optional.of(messages.getMessage(
                answer, new Object[] {token.displayCode()}, token.language().locale()));
    }

    private Optional<TokenAlertView> token(String publicCode) {
        try {
            return queues.alertView(queues.locate(publicCode).tokenId());
        } catch (NotFoundException e) {
            return Optional.empty();
        }
    }

    private void link(TokenAlertView token, long chatId) {
        jdbc.sql("""
                        INSERT INTO patient_channel (token_id, telegram_chat_id_enc, linked_at)
                        VALUES (:token, :chat, :now)
                        ON CONFLICT (token_id) DO UPDATE
                            SET telegram_chat_id_enc = EXCLUDED.telegram_chat_id_enc, linked_at = EXCLUDED.linked_at
                        """)
                .param("token", token.tokenId())
                .param("chat", cipher.encrypt(Long.toString(chatId)))
                .param("now", OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC))
                .update();
        planner.planNearTurnFor(token.queueDayId(), token.tokenId());
    }
}
