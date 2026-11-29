package com.sdp.app.processor;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.notify.NotificationPublisher;
import com.sdp.notify.dispatch.NotifyDispatcher;
import com.sdp.notify.dispatch.NotifyScheduler;
import com.sdp.notify.dispatch.NotifySender;
import com.sdp.notify.inbox.NotifyInboxService;
import com.sdp.notify.publish.OutboxNotificationPublisher;
import com.sdp.notify.template.NotifyTemplateService;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ContextConfiguration;

/**
 * 通知组件在数据处理服务里怎么接的：这个应用只发布通知（它的数据库账号对发件箱表只有插入的权限），
 * 投递、发送、站内信、模板配置都在业务后台。启动方式和冒烟测试一样，共用一个已经起好的应用。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "springdoc.api-docs.enabled=true")
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
class ProcessorNotifyWiringTest {

    @Autowired
    private ApplicationContext context;

    @Test
    void 只能发布通知_走发件箱_不投递不发送_没有站内信和模板配置() {
        assertThat(context.getBean(NotificationPublisher.class)).isInstanceOf(OutboxNotificationPublisher.class);
        assertThat(context.getBeansOfType(NotifyDispatcher.class)).isEmpty();
        assertThat(context.getBeansOfType(NotifySender.class)).isEmpty();
        assertThat(context.getBeansOfType(NotifyScheduler.class)).isEmpty();
        assertThat(context.getBeansOfType(NotifyInboxService.class)).isEmpty();
        assertThat(context.getBeansOfType(NotifyTemplateService.class)).isEmpty();
    }
}
