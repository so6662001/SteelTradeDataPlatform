package com.sdp.audit;

import com.sdp.audit.persistence.audit.SdpAuditStoreAutoConfiguration;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.Audited;
import com.sdp.common.audit.QueryAuditRecorder;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.common.id.IdGenerator;
import java.time.Clock;
import java.time.ZoneId;
import org.springframework.aop.Advisor;
import org.springframework.aop.config.AopConfigUtils;
import org.springframework.aop.support.DefaultPointcutAdvisor;
import org.springframework.aop.support.annotation.AnnotationMatchingPointcut;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.ImportBeanDefinitionRegistrar;
import org.springframework.context.annotation.Role;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotationMetadata;
import org.springframework.transaction.ConfigurableTransactionManager;

/**
 * 配置了审计库的应用自动有 {@link AuditLogger}、{@link QueryAuditRecorder}，带 {@link Audited} 注解的方法自动留痕。
 *
 * <p>没有配置审计库的应用（开放接入网关）什么都没有：它的类路径上本来也不该有这个模块。
 * 可调的配置项见 {@link AuditProperties}。
 */
@AutoConfiguration(after = SdpAuditStoreAutoConfiguration.class)
@ConditionalOnBean(name = {SdpAuditStoreAutoConfiguration.AUDIT_LOG_STORE,
        SdpAuditStoreAutoConfiguration.QUERY_AUDIT_STORE})
@EnableConfigurationProperties(AuditProperties.class)
@Import(SdpAuditAutoConfiguration.AutoProxyRegistrar.class)
public class SdpAuditAutoConfiguration {

    /** 审计库的时间列存的是东八区的时间（数据源的连接时区也是它）。 */
    static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    /** 注解的拦截器排在事务的外面：事务提交了才报告成功，被悄悄回滚报告失败，提交时出错报告结果不确定。 */
    static final int ADVISOR_ORDER = Ordered.LOWEST_PRECEDENCE - 100;

    @Bean
    @ConditionalOnMissingBean(AuditLogger.class)
    public AuditLogger auditLogger(IdGenerator idGenerator,
            @Qualifier(SdpAuditStoreAutoConfiguration.AUDIT_LOG_STORE) AuditStore<AuditRow> auditLogStore,
            AuditProperties properties, Environment environment) {
        ChainedAppender<AuditRow> appender = new ChainedAppender<>(idGenerator::nextId, AuditDigest::of,
                auditLogStore, properties.getLockWait());
        return new DefaultAuditLogger(idGenerator, appender, Clock.system(ZONE), appName(environment));
    }

    @Bean
    @ConditionalOnMissingBean(QueryAuditRecorder.class)
    public BufferedQueryAuditRecorder queryAuditRecorder(IdGenerator idGenerator,
            @Qualifier(SdpAuditStoreAutoConfiguration.QUERY_AUDIT_STORE) AuditStore<QueryAuditRow> queryAuditStore,
            AuditProperties properties, Environment environment) {
        ChainedAppender<QueryAuditRow> appender = new ChainedAppender<>(idGenerator::nextId, AuditDigest::of,
                queryAuditStore, properties.getLockWait());
        AuditProperties.Query query = properties.getQuery();
        return new BufferedQueryAuditRecorder(idGenerator, appender, Clock.system(ZONE), appName(environment),
                query.getBufferCapacity(), query.getBatchSize(), query.getFlushInterval());
    }

    /**
     * 带 {@link Audited} 注解的方法走 {@link AuditedInterceptor}。
     * 登记成基础设施角色，Spring 自带的代理创建器（声明式事务用的那一个）才会用它，不用另外引入 AOP 的依赖。
     */
    @Bean
    @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
    public static Advisor sdpAuditedAdvisor(ObjectProvider<AuditLogger> auditLogger) {
        DefaultPointcutAdvisor advisor = new DefaultPointcutAdvisor(
                AnnotationMatchingPointcut.forMethodAnnotation(Audited.class),
                new AuditedInterceptor(auditLogger::getObject));
        advisor.setOrder(ADVISOR_ORDER);
        return advisor;
    }

    /**
     * 让审计操作知道它里面开的事务最后有没有提交（见 {@link AuditTransactionWatch}）。
     * 审计库自己的事务管理器不挂：那上面只有写审计行的事务。
     */
    @Bean
    public SmartInitializingSingleton sdpAuditTransactionWatch(ListableBeanFactory beanFactory) {
        return () -> beanFactory.getBeansOfType(ConfigurableTransactionManager.class).forEach((name, manager) -> {
            if (!SdpDataSources.AUDIT_TX.equals(name)) {
                manager.addListener(AuditTransactionWatch.INSTANCE);
            }
        });
    }

    private static String appName(Environment environment) {
        return environment.getProperty("spring.application.name", "unknown");
    }

    /** 保证有代理创建器：已经有了（声明式事务登记过）就什么都不做。 */
    static class AutoProxyRegistrar implements ImportBeanDefinitionRegistrar {

        @Override
        public void registerBeanDefinitions(AnnotationMetadata metadata, BeanDefinitionRegistry registry) {
            AopConfigUtils.registerAutoProxyCreatorIfNecessary(registry);
        }
    }
}
