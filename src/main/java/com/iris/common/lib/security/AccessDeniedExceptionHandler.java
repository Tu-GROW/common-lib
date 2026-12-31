package com.iris.common.lib.security;

import com.iris.common.lib.dtos.response.ResponseMapper;
import com.iris.common.lib.exception.GlobalExceptionHandler;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;

// Ordered first so a service's catch-all Exception handler cannot turn a denial into a 500
@ControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class AccessDeniedExceptionHandler {

    private final GlobalExceptionHandler delegate = new GlobalExceptionHandler();

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ResponseMapper<?>> accessDenied(AccessDeniedException exception) {
        return delegate.apiException(exception);
    }
}
