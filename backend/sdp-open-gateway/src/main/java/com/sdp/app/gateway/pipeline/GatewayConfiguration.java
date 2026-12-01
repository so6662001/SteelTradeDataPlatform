package com.sdp.app.gateway.pipeline;

import com.sdp.access.gateway.AccessCredentialReader;
import com.sdp.app.gateway.open.OpenClock;
import com.sdp.app.gateway.open.OpenIngestPublisher;
import com.sdp.app.gateway.persistence.biz.JdbcEnterpriseGateStore;
import com.sdp.app.gateway.redis.GatewayStore;
import com.sdp.app.gateway.redis.RedisClient;
import com.sdp.app.gateway.redis.RedisGatewayStore;
import com.sdp.common.mq.MqProducer;
import com.sdp.common.params.ParamReader;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 网关公共部分的装配（和处理请求有关的在 {@link GatewayWebConfiguration}）。
 *
 * <p>Redis、消息队列都是用到时才连：它们一时不在，网关照样能启动，开放接口返回 5002，等它们回来自己恢复。
 * 没有主密钥来源时也能启动（各应用共用的边界测试要求“不处理价格和金额的应用没有主密钥也能启动”），
 * 但解不开应用密钥、验不了签：启动时打一行错误日志，所有开放接口返回 5002，不放行任何请求。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(GatewayProperties.class)
public class GatewayConfiguration {

    private static final Logger log = LoggerFactory.getLogger(GatewayConfiguration.class);

    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean(GatewayStore.class)
    RedisClient gatewayRedisClient(GatewayProperties properties) {
        GatewayProperties.Redis redis = properties.getRedis();
        return new RedisClient(redis.getAddress(), redis.getPassword(), redis.getDatabase(), redis.getConnectTimeout(),
                redis.getCommandTimeout(), redis.getMaxConnections());
    }

    @Bean
    @ConditionalOnMissingBean(GatewayStore.class)
    GatewayStore gatewayStore(RedisClient gatewayRedisClient) {
        return new RedisGatewayStore(gatewayRedisClient);
    }

    @Bean
    @ConditionalOnMissingBean
    OpenClock gatewayClock() {
        return OpenClock.system();
    }

    @Bean
    EnterpriseGate gatewayEnterpriseGate(JdbcEnterpriseGateStore store, ParamReader params,
            GatewayProperties properties) {
        return new EnterpriseGate(store, params, properties.getEnterpriseCacheTtl());
    }

    @Bean
    CredentialCache gatewayCredentialCache(ObjectProvider<AccessCredentialReader> reader,
            GatewayProperties properties) {
        AccessCredentialReader available = reader.getIfAvailable();
        if (available == null) {
            log.error("开放接入网关没有主密钥来源，解不开库里的应用密钥，验不了签：所有开放接口都会返回 5002。"
                    + "本地、测试环境请设置 SDP_CRYPTO_LOCAL_MASTER_KEY（生产环境要接密钥管理服务）");
        }
        return new CredentialCache(available, properties.getCredentialCheckInterval());
    }

    @Bean
    GatewayMeter gatewayMeter(ObjectProvider<MeterRegistry> registry) {
        return new GatewayMeter(registry.getIfAvailable());
    }

    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean(CallLogSink.class)
    MqCallLogSink gatewayCallLogSink(MqProducer producer, GatewayProperties properties, GatewayMeter meter) {
        GatewayProperties.CallLog callLog = properties.getCallLog();
        return new MqCallLogSink(producer, callLog.getTopic(), callLog.getQueueCapacity(), callLog.getBatchSize(),
                callLog.getFlushInterval(), meter);
    }

    @Bean
    @ConditionalOnMissingBean(OpenIngestPublisher.class)
    MqIngestPublisher gatewayIngestPublisher(MqProducer producer, GatewayProperties properties) {
        return new MqIngestPublisher(producer, properties.getIngest().getTopic(),
                properties.getIngest().getSandboxTopic());
    }
}
