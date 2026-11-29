package com.sdp.testsupport.notify;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * 把应用的通知发布器换成放在内存里的：测试类上写 {@code @Import(InMemoryNotifyConfig.class)}。
 *
 * <p>什么时候用：测试要看的是“业务代码在这一步发布了哪个通知、带了什么变量”，不是通知组件本身。
 * 正式的发布器会往业务库的发件箱表里写，共用的测试环境里那些行还会被别的实例取走投递。
 * 要看“真的投递成站内信了”的测试不要用它，照 sdp-biz-api 的 NotifyApiTest 把通知的表换成一套临时表。
 */
@TestConfiguration(proxyBeanMethods = false)
public class InMemoryNotifyConfig {

    @Bean
    InMemoryNotificationPublisher inMemoryNotificationPublisher() {
        return new InMemoryNotificationPublisher();
    }
}
