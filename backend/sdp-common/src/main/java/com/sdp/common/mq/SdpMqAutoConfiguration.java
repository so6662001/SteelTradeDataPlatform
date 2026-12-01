package com.sdp.common.mq;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * 配置了 sdp.mq.name-server 的应用得到消息队列的收发组件。连接是用到时才建的，消息队列没起来不妨碍应用启动。
 */
@AutoConfiguration
@EnableConfigurationProperties(SdpMqProperties.class)
@ConditionalOnExpression("'${sdp.mq.name-server:}' != ''")
public class SdpMqAutoConfiguration {

    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean({MqProducer.class, MqConsumer.class})
    public RemotingMqClient sdpMqClient(SdpMqProperties properties) {
        return new RemotingMqClient(properties.getNameServer(), properties.getProducerGroup(),
                properties.getConnectTimeout(), properties.getRequestTimeout(), properties.getMaxConnections());
    }
}
