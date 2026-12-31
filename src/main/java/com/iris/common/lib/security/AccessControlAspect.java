package com.iris.common.lib.security;

import com.iris.common.lib.exception.ApiException;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.expression.MethodBasedEvaluationContext;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.Ordered;
import org.springframework.core.ParameterNameDiscoverer;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.annotation.MergedAnnotations;
import org.springframework.core.annotation.Order;
import org.springframework.expression.EvaluationContext;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.http.HttpStatus;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Aspect
@Order(Ordered.HIGHEST_PRECEDENCE + 10) // after Spring's ExposeInvocationInterceptor, which JoinPoint needs
public class AccessControlAspect {

    private final ObjectProvider<OwnershipResolver> resolvers;
    private final AccessProperties properties;
    private final SpelExpressionParser parser = new SpelExpressionParser();
    private final ParameterNameDiscoverer parameterNames = new DefaultParameterNameDiscoverer();

    public AccessControlAspect(ObjectProvider<OwnershipResolver> resolvers, AccessProperties properties) {
        this.resolvers = resolvers;
        this.properties = properties;
    }

    // The @(@RequiresRole *) patterns match the shortcut annotations such as @AllowMerchant
    @Before("@annotation(com.iris.common.lib.security.RequiresRole)"
            + " || @within(com.iris.common.lib.security.RequiresRole)"
            + " || execution(@(@com.iris.common.lib.security.RequiresRole *) * *(..))"
            + " || within(@(@com.iris.common.lib.security.RequiresRole *) *)"
            + " || @annotation(com.iris.common.lib.security.RequiresOwnership)")
    public void check(JoinPoint joinPoint) {
        Class<?> targetClass = AopUtils.getTargetClass(joinPoint.getTarget());
        Method method = AopUtils.getMostSpecificMethod(
                ((MethodSignature) joinPoint.getSignature()).getMethod(), targetClass);
        Optional<Caller> caller = currentCaller();

        Set<String> roles = requiredRoles(method);
        if (roles.isEmpty()) {
            roles = requiredRoles(targetClass);
        }
        if (!roles.isEmpty()) {
            checkRoles(roles, caller, method);
        }

        RequiresOwnership ownership = AnnotatedElementUtils.findMergedAnnotation(method, RequiresOwnership.class);
        if (ownership != null) {
            checkOwnership(ownership, caller.orElseThrow(AccessControlAspect::unauthorized),
                    method, joinPoint.getArgs());
        }
    }

    private static Set<String> requiredRoles(AnnotatedElement element) {
        return MergedAnnotations.from(element, MergedAnnotations.SearchStrategy.TYPE_HIERARCHY)
                .stream(RequiresRole.class)
                .flatMap(annotation -> Arrays.stream(annotation.getStringArray("value")))
                .collect(Collectors.toSet());
    }

    private void checkRoles(Set<String> required, Optional<Caller> caller, Method method) {
        if (caller.map(c -> c.roles().stream().anyMatch(required::contains)).orElse(false)) {
            return;
        }
        if (properties.getRoleMode() == AccessProperties.RoleMode.LOG_ONLY) {
            log.warn("Would deny {}.{}: requires one of {}, caller has {}",
                    method.getDeclaringClass().getSimpleName(), method.getName(), required,
                    caller.map(Caller::roles).orElse(null));
            return;
        }
        if (caller.isEmpty()) {
            throw unauthorized();
        }
        throw forbidden();
    }

    private void checkOwnership(RequiresOwnership ownership, Caller caller, Method method, Object[] args) {
        EvaluationContext context = new MethodBasedEvaluationContext(null, method, args, parameterNames);

        if (!ownership.userType().isEmpty()) {
            Object userType = evaluate(ownership.userType(), context);
            if (userType == null || !userType.toString().equalsIgnoreCase(caller.userType())) {
                throw forbidden();
            }
        }

        Object id = evaluate(ownership.id(), context);
        OwnershipResolver resolver = resolverFor(ownership.resource());
        if (id == null || !resolver.isOwner(toUuid(id), caller)) {
            throw notFound();
        }
    }

    private Object evaluate(String expression, EvaluationContext context) {
        return parser.parseExpression(expression).getValue(context);
    }

    private OwnershipResolver resolverFor(String resource) {
        List<OwnershipResolver> matches = resolvers.stream()
                .filter(resolver -> resolver.resource().equals(resource))
                .toList();
        if (matches.size() != 1) {
            throw new IllegalStateException(
                    "Expected one OwnershipResolver for '" + resource + "', found " + matches.size());
        }
        return matches.getFirst();
    }

    private static UUID toUuid(Object id) {
        return id instanceof UUID uuid ? uuid : UUID.fromString(id.toString());
    }

    private static Optional<Caller> currentCaller() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
                ? Caller.from(attributes.getRequest())
                : Optional.empty();
    }

    private static ApiException unauthorized() {
        return error(HttpStatus.UNAUTHORIZED, 401000, "Authentication required");
    }

    private static ApiException forbidden() {
        return error(HttpStatus.FORBIDDEN, 403000, "Access denied");
    }

    private static ApiException notFound() {
        return error(HttpStatus.NOT_FOUND, 404000, "Resource not found");
    }

    private static ApiException error(HttpStatus status, int code, String message) {
        return new ApiException(message, code, message, message, status.value());
    }
}
