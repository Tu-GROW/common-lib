package com.iris.common.lib.security;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Allows the call only when the {@link OwnershipResolver} for the resource says the caller owns it.
 * Always enforced.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface RequiresOwnership {

    String resource();

    /** SpEL over the method arguments, e.g. {@code #id} or {@code #request.subscriptionId()}. */
    String id();

    /** Optional SpEL for a user type argument that must match the caller's own type. */
    String userType() default "";
}
