package com.iris.common.lib.pii.config;



import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.aop.support.AopUtils;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.annotation.Order;


import java.lang.reflect.Method;

@Slf4j
@Aspect
@Order(Ordered.HIGHEST_PRECEDENCE)
public class PiiPurposeAspect {

    /**
     * No pointcut argument binding on purpose: binding the annotation (`@annotation(purpose)`) failed at runtime
     * with "Required to bind 2 arguments, but only bound 1 (JoinPointMatch was NOT bound)". The annotation is
     * looked up from the called method instead; the method-level purpose wins over the class-level one.
     */
    @Around("@annotation(com.iris.common.lib.pii.config.PiiPurpose) || @within(com.iris.common.lib.pii.config.PiiPurpose)")
    public Object around(ProceedingJoinPoint pjp) throws Throwable {
        PiiPurpose purpose = resolve(pjp);
        String where = pjp.getSignature().toShortString();
        log.debug("PII purpose '{}' opened for {}", purpose.value(), where);
        try (PiiAccess.Scope s = PiiAccess.enter(purpose.value())) {
            return pjp.proceed();
        } catch (PiiAccessDeniedException e) {
            // tells you WHICH method hit the guard (the guard itself only knows the purpose)
            log.warn("PII access denied in {} (purpose '{}'): {}", where, purpose.value(), e.getMessage());
            throw e;
        }
    }

    private static PiiPurpose resolve(ProceedingJoinPoint pjp) {
        Class<?> targetClass = pjp.getTarget() != null
                ? AopUtils.getTargetClass(pjp.getTarget())
                : pjp.getSignature().getDeclaringType();
        Method method = AopUtils.getMostSpecificMethod(((MethodSignature) pjp.getSignature()).getMethod(), targetClass);

        PiiPurpose purpose = AnnotatedElementUtils.findMergedAnnotation(method, PiiPurpose.class);
        if (purpose == null) purpose = AnnotatedElementUtils.findMergedAnnotation(targetClass, PiiPurpose.class);
        if (purpose == null) {
            throw new IllegalStateException("@PiiPurpose matched but was not found on " + method);
        }
        return purpose;
    }
}