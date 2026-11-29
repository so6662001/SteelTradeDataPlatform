package com.sdp.notify.persistence.biz;

import com.sdp.common.audit.AuditLogger;
import com.sdp.common.datasource.SdpDataSourceAutoConfiguration;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.common.id.IdGenerator;
import com.sdp.common.id.persistence.biz.SdpIdAutoConfiguration;
import com.sdp.common.notify.NotificationPublisher;
import com.sdp.notify.NotifyProperties;
import com.sdp.notify.NotifyTables;
import com.sdp.notify.dispatch.NotifyDispatcher;
import com.sdp.notify.dispatch.NotifyScheduler;
import com.sdp.notify.dispatch.NotifySender;
import com.sdp.notify.dispatch.RecipientResolver;
import com.sdp.notify.inbox.NotifyInboxService;
import com.sdp.notify.publish.OutboxNotificationPublisher;
import com.sdp.notify.template.NotifyTemplateService;
import com.sdp.ports.identity.IdentityDirectoryPort;
import com.sdp.ports.notification.NotificationChannelPort;
import java.time.Clock;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 通知组件的装配。
 *
 * <ul>
 *   <li>配置了业务库的应用引用了本模块，就有 {@link NotificationPublisher}：只往发件箱里写。</li>
 *   <li>sdp.notify.dispatcher.enabled=true 的应用（只有业务后台）另外有投递、发送、定时线程，以及模板配置和站内信的服务。
 *       这些要读写通知组件的全部表，只有业务后台的数据库账号有这个权限。</li>
 * </ul>
 *
 * <p>表名来自 {@link NotifyTables} 这个组件：测试里登记一个指向 it_notify_ 临时表的，就不会动正式的表。
 */
@AutoConfiguration(after = {SdpDataSourceAutoConfiguration.class, SdpIdAutoConfiguration.class},
        afterName = "com.sdp.ports.config.SdpPortsAutoConfiguration")
@ConditionalOnBean(name = SdpDataSources.BIZ_JDBC)
@EnableConfigurationProperties(NotifyProperties.class)
public class SdpNotifyAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public NotifyTables sdpNotifyTables() {
        return NotifyTables.standard();
    }

    @Bean
    @ConditionalOnMissingBean
    public JdbcNotifyOutboxStore sdpNotifyOutboxStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbc,
            NotifyTables tables) {
        return new JdbcNotifyOutboxStore(bizJdbc, tables.outbox());
    }

    @Bean
    @ConditionalOnMissingBean(NotificationPublisher.class)
    public OutboxNotificationPublisher sdpNotificationPublisher(JdbcNotifyOutboxStore outbox, IdGenerator ids,
            ObjectProvider<Clock> clock, Environment environment) {
        return new OutboxNotificationPublisher(outbox, ids, clock.getIfUnique(Clock::systemUTC),
                environment.getProperty("spring.application.name"));
    }

    /** 只在跑投递的应用里有的部分。 */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(name = "sdp.notify.dispatcher.enabled", havingValue = "true")
    static class HostConfiguration {

        HostConfiguration(NotifyProperties properties) {
            properties.validate();
        }

        @Bean
        @ConditionalOnMissingBean
        JdbcNotifyEventStore sdpNotifyEventStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbc,
                NotifyTables tables) {
            return new JdbcNotifyEventStore(bizJdbc, tables.event());
        }

        @Bean
        @ConditionalOnMissingBean
        JdbcNotifyDeliveryStore sdpNotifyDeliveryStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbc,
                NotifyTables tables) {
            return new JdbcNotifyDeliveryStore(bizJdbc, tables.delivery());
        }

        @Bean
        @ConditionalOnMissingBean
        JdbcNotifyAttemptStore sdpNotifyAttemptStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbc,
                NotifyTables tables) {
            return new JdbcNotifyAttemptStore(bizJdbc, tables.attempt());
        }

        @Bean
        @ConditionalOnMissingBean
        JdbcNotifySendQueueStore sdpNotifySendQueueStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbc,
                NotifyTables tables) {
            return new JdbcNotifySendQueueStore(bizJdbc, tables.sendQueue());
        }

        @Bean
        @ConditionalOnMissingBean
        JdbcNotifyInboxStore sdpNotifyInboxStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbc,
                NotifyTables tables) {
            return new JdbcNotifyInboxStore(bizJdbc, tables.inbox());
        }

        @Bean
        @ConditionalOnMissingBean
        JdbcNotifyTemplateStore sdpNotifyTemplateStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbc,
                NotifyTables tables) {
            return new JdbcNotifyTemplateStore(bizJdbc, tables.template());
        }

        @Bean
        @ConditionalOnMissingBean
        RecipientResolver sdpNotifyRecipientResolver(ObjectProvider<IdentityDirectoryPort> directory) {
            return new RecipientResolver(() -> Optional.ofNullable(directory.getIfAvailable()));
        }

        @Bean
        @ConditionalOnMissingBean
        NotifyDispatcher sdpNotifyDispatcher(JdbcNotifyOutboxStore outbox, JdbcNotifyEventStore events,
                JdbcNotifyDeliveryStore deliveries, JdbcNotifyInboxStore inbox, JdbcNotifySendQueueStore queue,
                JdbcNotifyTemplateStore templates, RecipientResolver recipients, IdGenerator ids,
                @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransaction,
                ObjectProvider<Clock> clock, NotifyProperties properties) {
            return new NotifyDispatcher(outbox, events, deliveries, inbox, queue, templates, recipients, ids,
                    bizTransaction, clock.getIfUnique(Clock::systemUTC), properties);
        }

        @Bean
        @ConditionalOnMissingBean
        NotifySender sdpNotifySender(JdbcNotifySendQueueStore queue, JdbcNotifyDeliveryStore deliveries,
                JdbcNotifyAttemptStore attempts, ObjectProvider<NotificationChannelPort> port, IdGenerator ids,
                @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransaction,
                ObjectProvider<Clock> clock, NotifyProperties properties) {
            return new NotifySender(queue, deliveries, attempts, () -> Optional.ofNullable(port.getIfAvailable()),
                    ids, bizTransaction, clock.getIfUnique(Clock::systemUTC), properties);
        }

        /** sdp.notify.dispatcher.scheduling=false 时不起定时线程：测试里自己一步一步地调投递和发送。 */
        @Bean
        @ConditionalOnMissingBean
        @ConditionalOnProperty(name = "sdp.notify.dispatcher.scheduling", havingValue = "true", matchIfMissing = true)
        NotifyScheduler sdpNotifyScheduler(NotifyDispatcher dispatcher, NotifySender sender,
                NotifyProperties properties) {
            return new NotifyScheduler(dispatcher, sender, properties.getDispatcher().getPollInterval(),
                    properties.getDispatcher().getBatchSize(), properties.getSend().getBatchSize());
        }

        @Bean
        @ConditionalOnMissingBean
        NotifyInboxService sdpNotifyInboxService(JdbcNotifyInboxStore inbox, ObjectProvider<Clock> clock,
                NotifyProperties properties) {
            return new NotifyInboxService(inbox, clock.getIfUnique(Clock::systemUTC), properties);
        }

        @Bean
        @ConditionalOnMissingBean
        NotifyTemplateService sdpNotifyTemplateService(JdbcNotifyTemplateStore templates,
                ObjectProvider<AuditLogger> audit, ObjectProvider<Clock> clock) {
            // 审计组件到用的时候才取：没有审计组件的应用改不了模板（取不到会报错），而不是悄悄地不留痕
            return new NotifyTemplateService(templates, audit::getObject, clock.getIfUnique(Clock::systemUTC));
        }
    }
}
