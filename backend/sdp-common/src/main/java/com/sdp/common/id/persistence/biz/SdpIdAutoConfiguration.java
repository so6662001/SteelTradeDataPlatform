package com.sdp.common.id.persistence.biz;

import com.sdp.common.datasource.SdpDataSourceAutoConfiguration;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.common.id.IdGenerator;
import com.sdp.common.id.SnowflakeIdGenerator;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 配置了业务库的应用自动有一个 {@link IdGenerator}：雪花算法，机器号在业务库里租。
 *
 * <p>可调的配置项：sdp.id.lease-ttl（机器号的租期，默认 3 分钟），sdp.id.max-clock-ahead（时钟回拨最多容忍多少，默认 5 秒）。
 */
@AutoConfiguration(after = SdpDataSourceAutoConfiguration.class)
@ConditionalOnBean(name = SdpDataSources.BIZ_JDBC)
public class SdpIdAutoConfiguration {

    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean(IdGenerator.class)
    public SnowflakeIdGenerator sdpIdGenerator(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate,
            Environment environment) {
        Duration ttl = environment.getProperty("sdp.id.lease-ttl", Duration.class, Duration.ofMinutes(3));
        Duration maxAhead = environment.getProperty("sdp.id.max-clock-ahead", Duration.class, Duration.ofSeconds(5));
        LeasedWorkerIdProvider provider = new LeasedWorkerIdProvider(bizJdbcTemplate,
                environment.getProperty("spring.application.name"), ttl);
        return new SnowflakeIdGenerator(provider, System::currentTimeMillis, maxAhead);
    }
}
