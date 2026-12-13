package com.iris.common.lib.pii.config;

/** Thrown by a guard. Messages never contain PII. */
public class PiiAccessDeniedException extends RuntimeException {
    public PiiAccessDeniedException(String message) { super(message); }
}
