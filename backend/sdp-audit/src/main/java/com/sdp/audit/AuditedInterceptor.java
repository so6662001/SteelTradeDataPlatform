package com.sdp.audit;

import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditOperation;
import com.sdp.common.audit.AuditScope;
import com.sdp.common.audit.Audited;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.springframework.aop.support.AopUtils;
import org.springframework.context.expression.MethodBasedEvaluationContext;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.ParameterNameDiscoverer;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.expression.Expression;
import org.springframework.expression.spel.standard.SpelExpressionParser;

/**
 * {@link Audited} 注解的拦截器：调用之前写“开始”，返回后报告成功，抛异常报告失败并原样抛出。
 *
 * <p>注解里的表达式在方法执行之前算；算不出来（写错了、参数是空的）方法不执行，抛 {@link IllegalStateException}。
 * 表达式是写在代码里的固定文字，不是用户输入。
 */
public final class AuditedInterceptor implements MethodInterceptor {

    private final Supplier<AuditLogger> auditLogger;
    private final SpelExpressionParser parser = new SpelExpressionParser();
    private final ParameterNameDiscoverer parameterNames = new DefaultParameterNameDiscoverer();
    private final Map<String, Expression> expressions = new ConcurrentHashMap<>();

    /**
     * @param auditLogger 用到的时候才取：拦截器在应用启动的很早阶段就要建好，那时候数据源还没有准备好
     */
    public AuditedInterceptor(Supplier<AuditLogger> auditLogger) {
        this.auditLogger = auditLogger;
    }

    @Override
    public Object invoke(MethodInvocation invocation) throws Throwable {
        Object target = invocation.getThis();
        Method method = target == null ? invocation.getMethod()
                : AopUtils.getMostSpecificMethod(invocation.getMethod(), AopUtils.getTargetClass(target));
        Audited audited = AnnotatedElementUtils.findMergedAnnotation(method, Audited.class);
        if (audited == null) {
            audited = AnnotatedElementUtils.findMergedAnnotation(invocation.getMethod(), Audited.class);
        }
        if (audited == null) {
            return invocation.proceed();
        }

        AuditOperation operation = auditLogger.get().begin(eventOf(audited, method, target, invocation.getArguments()));
        Object result;
        try (AuditScope.Binding ignored = AuditScope.bind(operation)) {
            result = invocation.proceed();
        } catch (Throwable e) {
            operation.fail(e);
            throw e;
        }
        operation.succeed();
        return result;
    }

    private AuditEvent eventOf(Audited audited, Method method, Object target, Object[] arguments) {
        MethodBasedEvaluationContext context = new MethodBasedEvaluationContext(target, method, arguments,
                parameterNames);
        AuditEvent.Builder event = AuditEvent.of(audited.action())
                .object(audited.objectType(), text(audited.objectId(), "objectId", method, context))
                .summary(audited.summary())
                .reason(text(audited.reason(), "reason", method, context))
                .refNo(text(audited.refNo(), "refNo", method, context));
        Object targetEnterprise = evaluate(audited.targetEnterpriseId(), "targetEnterpriseId", method, context);
        if (targetEnterprise instanceof Number number) {
            event.targetEnterprise(number.longValue());
        } else if (targetEnterprise != null) {
            throw new IllegalStateException(where(method, "targetEnterpriseId") + "算出来的不是企业标识");
        }
        return event.build();
    }

    private String text(String expression, String attribute, Method method, MethodBasedEvaluationContext context) {
        Object value = evaluate(expression, attribute, method, context);
        return value == null ? null : value.toString();
    }

    private Object evaluate(String expression, String attribute, Method method, MethodBasedEvaluationContext context) {
        if (expression.isBlank()) {
            return null;
        }
        try {
            return expressions.computeIfAbsent(expression, parser::parseExpression).getValue(context);
        } catch (RuntimeException e) {
            throw new IllegalStateException(where(method, attribute) + "的表达式算不出来：" + expression, e);
        }
    }

    private static String where(Method method, String attribute) {
        return method.getDeclaringClass().getSimpleName() + "." + method.getName() + " 上 @Audited 的 " + attribute + " ";
    }
}
