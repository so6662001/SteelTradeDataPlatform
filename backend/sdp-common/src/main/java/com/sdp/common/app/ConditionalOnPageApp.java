package com.sdp.common.app;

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
 * 只在有页面接口的应用里生效（上游查询服务、下游业务服务、业务后台），按 spring.application.name 判断。
 * 开放接口网关、数据处理、聚合计算不接登录。
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Conditional(ConditionalOnPageApp.OnPageApp.class)
public @interface ConditionalOnPageApp {

    class OnPageApp extends SpringBootCondition {

        @Override
        public ConditionOutcome getMatchOutcome(ConditionContext context, AnnotatedTypeMetadata metadata) {
            SdpApp app = SdpApp.fromArtifactId(context.getEnvironment().getProperty("spring.application.name"));
            if (app != null && app.servesPages()) {
                return ConditionOutcome.match(app.artifactId() + " 有页面接口");
            }
            return ConditionOutcome.noMatch("不是有页面接口的应用");
        }
    }
}
