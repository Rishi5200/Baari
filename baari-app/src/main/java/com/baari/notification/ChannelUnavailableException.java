package com.baari.notification;

import java.time.Duration;

/**
 * The messaging service itself is out of reach or asks us to slow down, so trying the next message
 * now is pointless. The message must not contain secrets: it is logged and stored.
 */
class ChannelUnavailableException extends RuntimeException {

    private final transient Duration retryAfter;

    ChannelUnavailableException(String message, Duration retryAfter) {
        super(message);
        this.retryAfter = retryAfter;
    }

    /** How long to wait before the next try. */
    Duration retryAfter() {
        return retryAfter;
    }
}
