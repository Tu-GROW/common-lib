package com.iris.common.lib.security;

import com.iris.common.lib.exception.ApiException;
import org.springframework.http.HttpStatus;

/** Raised by access control checks, so their HTTP status survives in any service. */
public class AccessDeniedException extends ApiException {

    public AccessDeniedException(HttpStatus status, int errorCode, String message) {
        super(message, errorCode, message, message, status.value());
    }
}
