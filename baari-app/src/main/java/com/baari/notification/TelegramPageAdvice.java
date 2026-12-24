package com.baari.notification;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/**
 * Tells the patient's token page which bot to link to, or null when Telegram is off. Done here
 * because the web module must not depend on this one.
 */
@ControllerAdvice(basePackages = "com.baari.web")
class TelegramPageAdvice {

    private final ObjectProvider<TelegramBot> bot;

    TelegramPageAdvice(ObjectProvider<TelegramBot> bot) {
        this.bot = bot;
    }

    @ModelAttribute("telegramBot")
    String telegramBot() {
        TelegramBot found = bot.getIfAvailable();
        return found == null ? null : found.username().orElse(null);
    }
}
