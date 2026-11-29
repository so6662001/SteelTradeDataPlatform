package com.sdp.notify.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.app.SdpApp;
import com.sdp.common.datasource.SdpDataSourceAutoConfiguration;
import com.sdp.common.id.persistence.biz.SdpIdAutoConfiguration;
import com.sdp.common.notify.NotificationPublisher;
import com.sdp.notify.NotifyTables;
import com.sdp.notify.dispatch.NotifyDispatcher;
import com.sdp.notify.dispatch.NotifyScheduler;
import com.sdp.notify.dispatch.NotifySender;
import com.sdp.notify.inbox.NotifyInboxService;
import com.sdp.notify.publish.OutboxNotificationPublisher;
import com.sdp.notify.template.NotifyTemplateService;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnv;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * 每个应用按它自己的数据源配置起来以后，通知组件装成什么样：
 * 默认只有发布（往发件箱里写）；打开 sdp.notify.dispatcher.enabled 的应用另有投递、发送、定时线程、模板配置和站内信。
 * 这里只看装配，不写数据。
 */
@SdpIntegrationTest
class SdpNotifyWiringIT {

    private static final SdpTestEnv ENV = SdpTestEnv.get();

    private static ApplicationContextRunner runner(SdpApp app) {
        ApplicationContextRunner runner = new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(
                SdpDataSourceAutoConfiguration.class, SdpIdAutoConfiguration.class,
                SdpNotifyAutoConfiguration.class));
        for (Map.Entry<String, String> entry : ENV.dataSourceProperties(app).entrySet()) {
            runner = runner.withPropertyValues(entry.getKey() + "=" + entry.getValue());
        }
        return runner;
    }

    @ParameterizedTest
    @EnumSource(SdpApp.class)
    void 默认只有发布_没有投递和发送(SdpApp app) {
        runner(app).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(NotificationPublisher.class);
            assertThat(context.getBean(NotificationPublisher.class)).isInstanceOf(OutboxNotificationPublisher.class);
            assertThat(context.getBean(NotifyTables.class)).isEqualTo(NotifyTables.standard());
            assertThat(context).doesNotHaveBean(NotifyDispatcher.class);
            assertThat(context).doesNotHaveBean(NotifySender.class);
            assertThat(context).doesNotHaveBean(NotifyScheduler.class);
            assertThat(context).doesNotHaveBean(NotifyInboxService.class);
            assertThat(context).doesNotHaveBean(NotifyTemplateService.class);
        });
    }

    @Test
    void 业务后台打开投递_有投递发送定时线程和两个服务_定时线程在跑() {
        runner(SdpApp.BIZ_API).withPropertyValues("sdp.notify.dispatcher.enabled=true",
                "sdp.notify.dispatcher.poll-interval=1h").run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(NotificationPublisher.class);
                    assertThat(context).hasSingleBean(NotifyDispatcher.class);
                    assertThat(context).hasSingleBean(NotifySender.class);
                    assertThat(context).hasSingleBean(NotifyInboxService.class);
                    assertThat(context).hasSingleBean(NotifyTemplateService.class);
                    assertThat(context.getBean(NotifyScheduler.class).isRunning()).isTrue();
                });
    }

    @Test
    void 可以只关掉定时线程() {
        runner(SdpApp.BIZ_API).withPropertyValues("sdp.notify.dispatcher.enabled=true",
                "sdp.notify.dispatcher.scheduling=false").run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(NotifyDispatcher.class);
                    assertThat(context).doesNotHaveBean(NotifyScheduler.class);
                });
    }

    @Test
    void 表名可以整套换成临时表() {
        runner(SdpApp.BIZ_API).withBean(NotifyTables.class, () -> NotifyTables.forTest("wire"))
                .withPropertyValues("sdp.notify.dispatcher.enabled=true", "sdp.notify.dispatcher.scheduling=false")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(NotifyTables.class).outbox()).isEqualTo("it_notify_wire_outbox");
                });
    }

    @Test
    void 配置写错了_打开投递的应用起不来() {
        runner(SdpApp.BIZ_API).withPropertyValues("sdp.notify.dispatcher.enabled=true",
                "sdp.notify.retry.max-attempts=0").run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).hasStackTraceContaining("sdp.notify.retry.max-attempts");
                });
        runner(SdpApp.BIZ_API).withPropertyValues("sdp.notify.dispatcher.enabled=true",
                "sdp.notify.dispatcher.max-recipients=5000").run(context -> assertThat(context).hasFailed());
    }
}
