package com.iris.common.lib.security;

import lombok.extern.slf4j.Slf4j;
import org.springframework.aop.MethodBeforeAdvice;
import org.springframework.aop.support.AopUtils;
import org.springframework.aop.support.StaticMethodMatcherPointcutAdvisor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.expression.MethodBasedEvaluationContext;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.Ordered;
import org.springframework.core.ParameterNameDiscoverer;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.annotation.MergedAnnotation;
import org.springframework.core.annotation.MergedAnnotations;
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

/**
 * Enforces {@link RequiresRole} and {@link RequiresOwnership}. Matching uses the target class, so class
 * annotations also cover inherited methods, which AspectJ pointcut expressions cannot express.
 */
@Slf4j
public class AccessControlAdvisor extends StaticMethodMatcherPointcutAdvisor {

    private final ObjectProvider<OwnershipResolver> resolvers;
    private final AccessProperties properties;
    private final SpelExpressionParser parser = new SpelExpressionParser();
    private final ParameterNameDiscoverer parameterNames = new DefaultParameterNameDiscoverer();

    public AccessControlAdvisor(ObjectProvider<OwnershipResolver> resolvers, AccessProperties properties) {
        this.resolvers = resolvers;
        this.properties = properties;
        setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        setAdvice((MethodBeforeAdvice) this::check);
    }

    @Override
    public boolean matches(Method method, Class<?> targetClass) {
        if (method.getDeclaringClass() == Object.class) {
            return false;
        }
        Method specific = AopUtils.getMostSpecificMethod(method, targetClass);
        return requiredRoles(specific).isPresent()
                || requiredRoles(targetClass).isPresent()
                || AnnotatedElementUtils.hasAnnotation(specific, RequiresOwnership.class);
    }

    private void check(Method invoked, Object[] args, Object target) {
        Class<?> targetClass = AopUtils.getTargetClass(target);
        Method method = AopUtils.getMostSpecificMethod(invoked, targetClass);
        Optional<Caller> caller = currentCaller();

        requiredRoles(method)
                .or(() -> requiredRoles(targetClass))
                .ifPresent(roles -> checkRoles(roles, caller, targetClass, method));

        RequiresOwnership ownership = AnnotatedElementUtils.findMergedAnnotation(method, RequiresOwnership.class);
        if (ownership != null) {
            checkOwnership(ownership, caller.orElseThrow(AccessControlAdvisor::unauthorized), method, args);
        }
    }

    // Empty means not annotated; an empty set means annotated with no roles, which nobody satisfies.
    // Only the nearest level of the hierarchy counts, so a subclass or override replaces its parent's roles.
    private static Optional<Set<String>> requiredRoles(AnnotatedElement element) {
        List<MergedAnnotation<RequiresRole>> declared =
                MergedAnnotations.from(element, MergedAnnotations.SearchStrategy.TYPE_HIERARCHY)
                        .stream(RequiresRole.class)
                        .toList();
        if (declared.isEmpty()) {
            return Optional.empty();
        }
        int nearest = declared.stream().mapToInt(MergedAnnotation::getAggregateIndex).min().orElseThrow();
        return Optional.of(declared.stream()
                .filter(annotation -> annotation.getAggregateIndex() == nearest)
                .flatMap(annotation -> Arrays.stream(annotation.getStringArray("value")))
                .collect(Collectors.toSet()));
    }

    private void checkRoles(Set<String> required, Optional<Caller> caller, Class<?> targetClass, Method method) {
        if (caller.map(c -> c.roles().stream().anyMatch(required::contains)).orElse(false)) {
            return;
        }
        if (properties.getRoleMode() == AccessProperties.RoleMode.LOG_ONLY) {
            log.warn("Would deny {}.{}: requires one of {}, caller has {}",
                    targetClass.getSimpleName(), method.getName(), required,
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
        if (id instanceof UUID uuid) {
            return uuid;
        }
        try {
            return UUID.fromString(id.toString());
        } catch (IllegalArgumentException e) {
            throw notFound();
        }
    }

    private static Optional<Caller> currentCaller() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
                ? Caller.from(attributes.getRequest())
                : Optional.empty();
    }

    private static AccessDeniedException unauthorized() {
        return new AccessDeniedException(HttpStatus.UNAUTHORIZED, 401000, "Authentication required");
    }

    private static AccessDeniedException forbidden() {
        return new AccessDeniedException(HttpStatus.FORBIDDEN, 403000, "Access denied");
    }

    private static AccessDeniedException notFound() {
        return new AccessDeniedException(HttpStatus.NOT_FOUND, 404000, "Resource not found");
    }
}
