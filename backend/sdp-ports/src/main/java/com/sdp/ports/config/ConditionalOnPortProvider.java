package com.sdp.ports.config;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.context.annotation.Conditional;

/**
 * 只有配置 {@code sdp.ports.端口名.provider} 明确写成指定的值时才登记。没有配置就不登记。
 *
 * <p>以后写真的货袋子适配实现时，在它的配置类或 {@code @Bean} 方法上加
 * {@code @ConditionalOnPortProvider(port = …, provider = PortProvider.HUODAIZI)}。
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Conditional(OnPortProviderCondition.class)
public @interface ConditionalOnPortProvider {

    PortKind port();

    PortProvider provider();
}
