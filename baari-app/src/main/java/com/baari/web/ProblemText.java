package com.baari.web;

import com.baari.common.DomainException;
import com.baari.queue.AlreadyInQueueException;
import java.util.Locale;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;

/**
 * A domain error in the language of the page. The exception carries the English text, which the REST
 * API also uses; the translations are the {@code problem.<slug>} keys in {@code messages_hi.properties}.
 * An error without a translation is shown in English.
 */
@Component
class ProblemText {

    private final MessageSource messages;

    ProblemText(MessageSource messages) {
        this.messages = messages;
    }

    String of(DomainException e, Locale locale) {
        Object[] args = e instanceof AlreadyInQueueException already ? new Object[] {already.displayCode()} : null;
        return messages.getMessage("problem." + e.problemSlug(), args, e.getMessage(), locale);
    }
}
