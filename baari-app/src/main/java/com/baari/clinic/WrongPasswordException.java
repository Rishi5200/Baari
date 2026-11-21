package com.baari.clinic;

import com.baari.common.DomainException;
import org.springframework.http.HttpStatus;

/** The current password given when changing one's own password is not the stored one. */
public class WrongPasswordException extends DomainException {

    public WrongPasswordException() {
        super("wrong-password", HttpStatus.BAD_REQUEST, "The current password is not correct.");
    }
}
