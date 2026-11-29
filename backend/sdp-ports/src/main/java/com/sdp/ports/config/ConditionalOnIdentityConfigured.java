package com.sdp.ports.config;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.boot.autoconfigure.condition.ConditionOutcome;
import org.springframework.boot.autoconfigure.condition.SpringBootCondition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.type.AnnotatedTypeMetadata;

/**
 * 只有配置了 sdp.ports.identity.provider（不论哪种实现）时才登记。
 *
 * <p>不用“容器里有没有身份端口的实现”来判断，是因为那样依赖自动配置的先后顺序；
 * 配置了而实现不存在的情况由 {@link PortProviderValidator} 让启动失败。
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Conditional(ConditionalOnIdentityConfigured.OnIdentityConfigured.class)
@interface ConditionalOnIdentityConfigured {

    class OnIdentityConfigured extends SpringBootCondition {

        @Override
        public ConditionOutcome getMatchOutcome(ConditionContext context, AnnotatedTypeMetadata metadata) {
            String raw = PortSelection.rawValue(context.getEnvironment(), PortKind.IDENTITY);
            return raw.isEmpty()
                    ? ConditionOutcome.noMatch(PortKind.IDENTITY.providerProperty() + " 没有配置")
                    : ConditionOutcome.match(PortKind.IDENTITY.providerProperty() + "=" + raw);
        }
    }
}
