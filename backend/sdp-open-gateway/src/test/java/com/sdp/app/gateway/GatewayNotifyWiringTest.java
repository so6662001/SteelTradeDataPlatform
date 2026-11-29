package com.sdp.app.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.notify.NotificationPublisher;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ContextConfiguration;

/**
 * 开放接入网关现在不能发布通知：它的数据库账号对通知的表没有任何权限，所以不带通知组件，也没有发布器。
 * 业务代码在这里注入发布器会让应用起不来，而不是悄悄地发不出去。以后怎么接见 backend/README.md“通知组件”一节；
 * 接的时候要先定授权，再来改这个测试。启动方式和冒烟测试一样，共用一个已经起好的应用。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "springdoc.api-docs.enabled=true")
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
class GatewayNotifyWiringTest {

    @Autowired
    private ApplicationContext context;

    @Test
    void 没有带通知组件_没有通知发布器() {
        assertThat(context.getBeansOfType(NotificationPublisher.class)).isEmpty();
        assertThatThrownBy(() -> Class.forName("com.sdp.notify.NotifyTables"))
                .isInstanceOf(ClassNotFoundException.class);
    }
}
