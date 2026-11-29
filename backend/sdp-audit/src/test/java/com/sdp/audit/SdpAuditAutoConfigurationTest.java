package com.sdp.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.audit.AuditTestKit.Ids;
import com.sdp.audit.AuditTestKit.MemoryStore;
import com.sdp.audit.persistence.audit.SdpAuditStoreAutoConfiguration;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditScope;
import com.sdp.common.audit.Audited;
import com.sdp.common.audit.QueryAuditEntry;
import com.sdp.common.audit.QueryAuditRecorder;
import com.sdp.common.audit.QueryChannel;
import com.sdp.common.audit.QueryConditions;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.PortalSide;
import com.sdp.common.context.RequestContext;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.common.id.IdGenerator;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.web.context.WebServerGracefulShutdownLifecycle;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 自动配置：有审计表的存储就有审计组件，带注解的方法自动套上拦截器，而且排在事务的外面。
 * 审计表和事务管理器都用内存里的替身，按发生的先后记在一张单子上。
 */
class SdpAuditAutoConfigurationTest {

    /** 发生的先后：审计行、事务的开始和结束、业务方法。 */
    private static final List<String> EVENTS = Collections.synchronizedList(new ArrayList<>());
    /** 最近写进去的一行审计里的失败原因。 */
    private static volatile String lastFailureReason;

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(SdpAuditAutoConfiguration.class))
            .withPropertyValues("spring.application.name=sdp-biz-api");

    @BeforeEach
    void login() {
        EVENTS.clear();
        RequestContext.setCurrentUser(new CurrentUser(7L, null, PortalSide.PLATFORM, Set.of("OPS_LEAD")));
    }

    @AfterEach
    void clear() {
        RequestContext.clear();
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement
    static class FakeInfrastructure {

        @Bean
        IdGenerator idGenerator() {
            return new Ids();
        }

        @Bean(SdpAuditStoreAutoConfiguration.AUDIT_LOG_STORE)
        AuditStore<AuditRow> auditLogStore() {
            return rows -> rows.forEach(row -> {
                EVENTS.add("audit:" + row.row().outcome());
                lastFailureReason = row.row().failureReason();
            });
        }

        @Bean(SdpAuditStoreAutoConfiguration.QUERY_AUDIT_STORE)
        MemoryStore<QueryAuditRow> queryAuditStore() {
            return new MemoryStore<>();
        }

        @Bean
        FakeTransactionManager transactionManager() {
            return new FakeTransactionManager();
        }

        @Bean
        ParamService paramService() {
            return new ParamService();
        }
    }

    static class FakeTransactionManager extends AbstractPlatformTransactionManager {

        boolean failOnCommit;

        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
            EVENTS.add("tx:begin");
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
            if (failOnCommit) {
                EVENTS.add("tx:commit-failed");
                throw new TransactionSystemException("提交失败");
            }
            EVENTS.add("tx:commit");
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
            EVENTS.add("tx:rollback");
        }
    }

    static class ParamService {

        @Audited(action = AuditAction.PARAM_CHANGE, objectType = "DISCLOSURE_PARAM", objectId = "#paramId")
        @Transactional
        public void change(long paramId, boolean fail) {
            EVENTS.add("work");
            if (fail) {
                throw new IllegalStateException("x");
            }
        }

        @Transactional
        public void programmatic(AuditLogger auditLogger) {
            auditLogger.run(AuditEvent.of(AuditAction.POOL_CHANGE).build(),
                    operation -> EVENTS.add("work"));
        }

        public void plain() {
            assertThat(AuditScope.current()).isEmpty();
        }

        @Audited(action = AuditAction.PARAM_CHANGE)
        @Transactional
        public void markedRollbackOnly() {
            EVENTS.add("work");
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
        }
    }

    /** 多一个叫“审计库的事务管理器”的替身，用来看它有没有被挂上监听。 */
    @Configuration(proxyBeanMethods = false)
    static class AuditTransactionManagerToo {

        @Bean(SdpDataSources.AUDIT_TX)
        FakeTransactionManager auditTransactionManager() {
            return new FakeTransactionManager();
        }
    }

    @Test
    void 有审计表的存储_就有审计组件_带注解的类被套上拦截器() {
        runner.withUserConfiguration(FakeInfrastructure.class).run(context -> {
            assertThat(context).hasSingleBean(AuditLogger.class).hasSingleBean(QueryAuditRecorder.class);
            assertThat(context.getBean(AuditLogger.class)).isInstanceOf(DefaultAuditLogger.class);
            assertThat(AopUtils.isAopProxy(context.getBean(ParamService.class))).isTrue();
        });
    }

    @Test
    void 没有审计表的存储_什么都没有_网关就是这样() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(AuditLogger.class).doesNotHaveBean(QueryAuditRecorder.class);
            assertThat(context).doesNotHaveBean("sdpAuditedAdvisor");
        });
    }

    @Test
    void 注解和事务在同一个方法上_审计在事务外面_提交了才记成功() {
        runner.withUserConfiguration(FakeInfrastructure.class).run(context -> {
            context.getBean(ParamService.class).change(12L, false);

            assertThat(EVENTS).containsExactly("audit:STARTED", "tx:begin", "work", "tx:commit", "audit:SUCCESS");
        });
    }

    @Test
    void 方法抛异常_事务回滚以后记失败() {
        runner.withUserConfiguration(FakeInfrastructure.class).run(context -> {
            assertThatThrownBy(() -> context.getBean(ParamService.class).change(12L, true))
                    .isInstanceOf(IllegalStateException.class);

            assertThat(EVENTS).containsExactly("audit:STARTED", "tx:begin", "work", "tx:rollback", "audit:FAILURE");
        });
    }

    @Test
    void 方法做完了但是事务提交时出错_不知道提交了没有_记结果不确定_不是成功() {
        runner.withUserConfiguration(FakeInfrastructure.class).run(context -> {
            context.getBean(FakeTransactionManager.class).failOnCommit = true;

            assertThatThrownBy(() -> context.getBean(ParamService.class).change(12L, false))
                    .isInstanceOf(TransactionSystemException.class);

            assertThat(EVENTS).containsExactly("audit:STARTED", "tx:begin", "work", "tx:commit-failed",
                    "audit:UNKNOWN");
            assertThat(lastFailureReason).isEqualTo(DefaultAuditLogger.COMMIT_UNKNOWN);
        });
    }

    @Test
    void 方法正常返回但把事务标成了只能回滚_记的是失败_不是成功() {
        runner.withUserConfiguration(FakeInfrastructure.class).run(context -> {
            context.getBean(ParamService.class).markedRollbackOnly();

            assertThat(EVENTS).containsExactly("audit:STARTED", "tx:begin", "work", "tx:rollback", "audit:FAILURE");
            assertThat(lastFailureReason).isEqualTo(DefaultAuditLogger.ROLLED_BACK);
        });
    }

    @Test
    void 编程的写法里面开的事务被悄悄回滚_记的是失败() {
        runner.withUserConfiguration(FakeInfrastructure.class).run(context -> {
            TransactionTemplate tx = new TransactionTemplate(context.getBean(FakeTransactionManager.class));

            context.getBean(AuditLogger.class).run(AuditEvent.of(AuditAction.POOL_CHANGE).build(),
                    operation -> tx.executeWithoutResult(status -> {
                        EVENTS.add("work");
                        status.setRollbackOnly();
                    }));

            assertThat(EVENTS).containsExactly("audit:STARTED", "tx:begin", "work", "tx:rollback", "audit:FAILURE");
            assertThat(lastFailureReason).isEqualTo(DefaultAuditLogger.ROLLED_BACK);
        });
    }

    @Test
    void 里面的事务回滚以后重做并提交了_以最后一次为准_记成功() {
        runner.withUserConfiguration(FakeInfrastructure.class).run(context -> {
            TransactionTemplate tx = new TransactionTemplate(context.getBean(FakeTransactionManager.class));

            context.getBean(AuditLogger.class).run(AuditEvent.of(AuditAction.POOL_CHANGE).build(), operation -> {
                tx.executeWithoutResult(status -> status.setRollbackOnly());
                tx.executeWithoutResult(status -> EVENTS.add("work"));
            });

            assertThat(EVENTS).containsExactly("audit:STARTED", "tx:begin", "tx:rollback", "tx:begin", "work",
                    "tx:commit", "audit:SUCCESS");
        });
    }

    @Test
    void 事务里面再开的独立事务回滚了_外面的提交了_记成功() {
        runner.withUserConfiguration(FakeInfrastructure.class).run(context -> {
            // 替身的事务管理器不认“已经有事务”，里面这一次相当于另开一个独立的事务
            TransactionTemplate tx = new TransactionTemplate(context.getBean(FakeTransactionManager.class));

            context.getBean(AuditLogger.class).run(AuditEvent.of(AuditAction.POOL_CHANGE).build(),
                    operation -> tx.executeWithoutResult(outer -> {
                        tx.executeWithoutResult(inner -> inner.setRollbackOnly());
                        EVENTS.add("work");
                    }));

            assertThat(EVENTS).containsExactly("audit:STARTED", "tx:begin", "tx:begin", "tx:rollback", "work",
                    "tx:commit", "audit:SUCCESS");
        });
    }

    @Test
    void 审计操作结束以后才回滚的事务_不影响已经记下的结果_也不影响下一次操作() {
        runner.withUserConfiguration(FakeInfrastructure.class).run(context -> {
            TransactionTemplate tx = new TransactionTemplate(context.getBean(FakeTransactionManager.class));
            AuditLogger auditLogger = context.getBean(AuditLogger.class);

            auditLogger.run(AuditEvent.of(AuditAction.POOL_CHANGE).build(), operation -> EVENTS.add("work"));
            tx.executeWithoutResult(status -> status.setRollbackOnly());
            auditLogger.run(AuditEvent.of(AuditAction.POOL_CHANGE).build(), operation -> EVENTS.add("work"));

            assertThat(EVENTS).containsExactly("audit:STARTED", "work", "audit:SUCCESS", "tx:begin", "tx:rollback",
                    "audit:STARTED", "work", "audit:SUCCESS");
        });
    }

    @Test
    void 事务的监听挂在业务的事务管理器上_审计库自己的不挂() {
        runner.withUserConfiguration(FakeInfrastructure.class, AuditTransactionManagerToo.class).run(context -> {
            assertThat(context.getBean("transactionManager", FakeTransactionManager.class)
                    .getTransactionExecutionListeners()).hasSize(1);
            assertThat(context.getBean(SdpDataSources.AUDIT_TX, FakeTransactionManager.class)
                    .getTransactionExecutionListeners()).isEmpty();
        });
    }

    @Test
    void 在事务里面用编程的写法_结果行等事务提交以后才写() {
        runner.withUserConfiguration(FakeInfrastructure.class).run(context -> {
            context.getBean(ParamService.class).programmatic(context.getBean(AuditLogger.class));

            assertThat(EVENTS).containsExactly("tx:begin", "audit:STARTED", "work", "tx:commit", "audit:SUCCESS");
        });
    }

    @Test
    void 在事务里面用编程的写法_提交失败_记结果不确定() {
        runner.withUserConfiguration(FakeInfrastructure.class).run(context -> {
            context.getBean(FakeTransactionManager.class).failOnCommit = true;

            assertThatThrownBy(() -> context.getBean(ParamService.class)
                    .programmatic(context.getBean(AuditLogger.class))).isInstanceOf(TransactionSystemException.class);

            assertThat(EVENTS).containsExactly("tx:begin", "audit:STARTED", "work", "tx:commit-failed",
                    "audit:UNKNOWN");
        });
    }

    @Test
    void 没有注解的方法不经过审计() {
        runner.withUserConfiguration(FakeInfrastructure.class).run(context -> {
            context.getBean(ParamService.class).plain();

            assertThat(EVENTS).isEmpty();
        });
    }

    @Test
    void 配置项有默认值_可以改() {
        runner.withUserConfiguration(FakeInfrastructure.class).run(context -> {
            AuditProperties properties = context.getBean(AuditProperties.class);
            assertThat(properties.getLockWait()).isEqualTo(Duration.ofSeconds(3));
            assertThat(properties.getQuery().getBufferCapacity()).isEqualTo(10000);
            assertThat(properties.getQuery().getBatchSize()).isEqualTo(500);
            assertThat(properties.getQuery().getFlushInterval()).isEqualTo(Duration.ofSeconds(1));
        });
        runner.withUserConfiguration(FakeInfrastructure.class)
                .withPropertyValues("sdp.audit.lock-wait=500ms", "sdp.audit.query.buffer-capacity=20",
                        "sdp.audit.query.batch-size=10", "sdp.audit.query.flush-interval=200ms")
                .run(context -> {
                    AuditProperties properties = context.getBean(AuditProperties.class);
                    assertThat(properties.getLockWait()).isEqualTo(Duration.ofMillis(500));
                    assertThat(properties.getQuery().getBufferCapacity()).isEqualTo(20);
                    assertThat(properties.getQuery().getBatchSize()).isEqualTo(10);
                    assertThat(properties.getQuery().getFlushInterval()).isEqualTo(Duration.ofMillis(200));
                });
    }

    @Test
    void 每批超过一千行的配置_启动失败() {
        runner.withUserConfiguration(FakeInfrastructure.class)
                .withPropertyValues("sdp.audit.query.batch-size=1001")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    @SuppressWarnings("unchecked")
    void 应用正常关闭_缓冲里的查询审计先写完() {
        MemoryStore<QueryAuditRow>[] store = new MemoryStore[1];
        runner.withUserConfiguration(FakeInfrastructure.class)
                .withPropertyValues("sdp.audit.query.flush-interval=1h")
                .run(context -> {
                    store[0] = context.getBean(MemoryStore.class);
                    QueryAuditRecorder recorder = context.getBean(QueryAuditRecorder.class);
                    for (int i = 0; i < 3; i++) {
                        recorder.record(QueryAuditEntry.builder(QueryChannel.DASHBOARD,
                                QueryConditions.builder().view("V").build()).cells(10, 2).build());
                    }
                    assertThat(store[0].rows).as("刷写间隔还没到，都在缓冲里").isEmpty();
                });

        assertThat(store[0].rows).hasSize(3);
    }

    @Test
    void 查询审计比Web服务器的优雅停机晚停() {
        assertThat(BufferedQueryAuditRecorder.PHASE)
                .isLessThan(WebServerGracefulShutdownLifecycle.SMART_LIFECYCLE_PHASE - 1024);
    }
}
