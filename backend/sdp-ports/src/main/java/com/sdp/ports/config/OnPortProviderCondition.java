package com.sdp.ports.config;

import java.util.Optional;
import org.springframework.boot.autoconfigure.condition.ConditionMessage;
import org.springframework.boot.autoconfigure.condition.ConditionOutcome;
import org.springframework.boot.autoconfigure.condition.SpringBootCondition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.annotation.MergedAnnotation;
import org.springframework.core.type.AnnotatedTypeMetadata;

/**
 * {@link ConditionalOnPortProvider} 的判断。只看配置值是不是正好等于要求的值；
 * 值写错的情况不在这里报，由 {@link PortProviderValidator} 让启动失败。
 */
class OnPortProviderCondition extends SpringBootCondition {

    @Override
    public ConditionOutcome getMatchOutcome(ConditionContext context, AnnotatedTypeMetadata metadata) {
        MergedAnnotation<ConditionalOnPortProvider> annotation =
                metadata.getAnnotations().get(ConditionalOnPortProvider.class);
        PortKind kind = annotation.getEnum("port", PortKind.class);
        PortProvider wanted = annotation.getEnum("provider", PortProvider.class);
        Optional<PortProvider> selected = PortSelection.selected(context.getEnvironment(), kind);
        ConditionMessage.Builder message = ConditionMessage.forCondition(ConditionalOnPortProvider.class);
        if (selected.isPresent() && selected.get() == wanted) {
            return ConditionOutcome.match(message.because(kind.providerProperty() + "=" + wanted.configValue()));
        }
        return ConditionOutcome.noMatch(message.because(kind.providerProperty() + " 不是 " + wanted.configValue()));
    }
}
