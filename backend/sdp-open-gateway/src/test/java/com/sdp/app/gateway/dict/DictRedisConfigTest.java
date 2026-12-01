package com.sdp.app.gateway.dict;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

/**
 * 网关的 application.yml 给字典缓存配了 Redis，而且用的是网关自己那个 Redis 的环境变量（不起应用、不连 Redis）。
 * DictOpenApiIT 为了让键每次运行都不同，自己注册了这几个配置项，盖住了文件里的，所以文件里的要另外看着：
 * 少了这一段，网关照样起得来、查得到字典，只是每个实例各自读库。
 */
class DictRedisConfigTest {

    @Test
    void 字典缓存的Redis地址和密码_和网关自己用的是同一组环境变量() throws IOException {
        List<PropertySource<?>> sources = new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yml"));
        assertThat(sources).hasSize(1);
        PropertySource<?> yml = sources.get(0);

        assertThat(yml.getProperty("sdp.masterdata.dict.redis.address"))
                .isEqualTo("${SDP_REDIS_ADDRESS:127.0.0.1:6379}")
                .isEqualTo(yml.getProperty("sdp.gateway.redis.address"));
        assertThat(yml.getProperty("sdp.masterdata.dict.redis.password"))
                .isEqualTo("${SDP_REDIS_PASSWORD:}")
                .isEqualTo(yml.getProperty("sdp.gateway.redis.password"));
        // 键的前缀用字典模块的默认值（sdp:dict:），和网关自己的 gw: 分开；这里不另配
        assertThat(yml.getProperty("sdp.masterdata.dict.redis.key-prefix")).isNull();
    }
}
