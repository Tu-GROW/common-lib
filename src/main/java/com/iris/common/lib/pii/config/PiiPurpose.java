package com.iris.common.lib.pii.config;

import java.lang.annotation.*;

/**
 * Opens a PII purpose scope for the annotated method (or every public method of the class).
 * The value must be on pii.guard.allowed-purposes. Needs spring-boot-starter-aop in the app.
 * Calls from inside the same class bypass the proxy: annotate the entry point.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.METHOD, ElementType.TYPE})
public @interface PiiPurpose {
    String value();
}
