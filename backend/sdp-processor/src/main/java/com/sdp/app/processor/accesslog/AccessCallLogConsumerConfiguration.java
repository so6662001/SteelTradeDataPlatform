package com.sdp.app.processor.accesslog;

import com.sdp.access.AccessCallLogWriter;
import com.sdp.common.mq.MqConsumer;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 调用记录落库的装配。消息队列没配、没起来都不妨碍应用启动：没配就不收，没起来就隔一会儿再试。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AccessCallLogConsumerProperties.class)
class AccessCallLogConsumerConfiguration {

    @Bean
    AccessCallLogConsumer accessCallLogConsumer(ObjectProvider<MqConsumer> consumer, AccessCallLogWriter writer,
            AccessCallLogConsumerProperties properties, ObjectProvider<MeterRegistry> meters) {
        return new AccessCallLogConsumer(consumer.getIfAvailable(), writer, properties, meters.getIfAvailable());
    }
}
