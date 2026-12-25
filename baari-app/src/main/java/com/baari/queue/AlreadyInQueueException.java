package com.baari.queue;

import com.baari.common.DomainException;
import org.springframework.http.HttpStatus;

/**
 * This phone number already holds an active token in today's queue (PLAN §6.1).
 *
 * <p>Someone joining online may have typed another person's number, so they don't learn which token it
 * is: with the number shown on the TV they could tell who in the waiting room it belongs to (ADR 0030).
 * Reception sees the display code. Nobody gets the public code, which would hand over the token.
 */
public class AlreadyInQueueException extends DomainException {

    private AlreadyInQueueException(String message) {
        super("already-in-queue", HttpStatus.CONFLICT, message);
    }

    static AlreadyInQueueException forPatient() {
        return new AlreadyInQueueException("This phone number already has a token in this queue."
                + " Open the page you got when you joined, or ask at reception.");
    }

    static AlreadyInQueueException forReception(DisplayCode displayCode) {
        return new AlreadyInQueueException("This phone number already holds token " + displayCode + " in this queue.");
    }
}
