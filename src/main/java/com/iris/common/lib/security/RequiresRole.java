package com.iris.common.lib.security;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Allows the caller when they hold any of the roles. Stacked shortcuts such as
 * {@code @AllowCustomer @AllowMerchant} are combined, and method annotations replace class ones.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD, ElementType.ANNOTATION_TYPE})
public @interface RequiresRole {
    String[] value();
}
