package com.baari.realtime;

import com.baari.common.DomainException;
import org.springframework.http.HttpStatus;

/** One token already has its share of live connections. The page then asks with plain requests. */
class TooManyStreamsException extends DomainException {

    TooManyStreamsException() {
        super("too-many-streams", HttpStatus.TOO_MANY_REQUESTS, "This page is open too many times.");
    }
}
