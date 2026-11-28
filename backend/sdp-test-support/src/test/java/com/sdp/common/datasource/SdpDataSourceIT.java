package com.sdp.common.datasource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.app.SdpApp;
import com.sdp.common.app.SdpDatabase;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnv;
import com.sdp.testsupport.it.ItDb;
import com.sdp.testsupport.it.persistence.audit.ItAuditMapper;
import com.sdp.testsupport.it.persistence.biz.ItBizMapper;
import com.sdp.testsupport.it.persistence.biz.ItThing;
import com.sdp.testsupport.it.persistence.biz.ItThingMapper;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.springframework.beans.factory.NoUniqueBeanDefinitionException;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 交易库多数据源：按库、按账号配置，连真的 TiDB。
 */
@SdpIntegrationTest
class SdpDataSourceIT {

    private static final SdpTestEnv ENV = SdpTestEnv.get();
    private static final String TX_TABLE = "it_ds_tx";
    private static final String MP_TABLE = "it_mp_thing";

    private static ApplicationContextRunner runner(SdpApp app) {
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SdpDataSourceAutoConfiguration.class));
        for (Map.Entry<String, String> entry : ENV.dataSourceProperties(app).entrySet()) {
            runner = runner.withPropertyValues(entry.getKey() + "=" + entry.getValue());
        }
        return runner;
    }

    @BeforeAll
    static void createTables() {
        ItDb.drop(SdpDatabase.BIZ, TX_TABLE, MP_TABLE);
        ItDb.admin(SdpDatabase.BIZ).execute("CREATE TABLE " + TX_TABLE
                + " (id BIGINT NOT NULL, note VARCHAR(64) NOT NULL, PRIMARY KEY (id) CLUSTERED)");
        ItDb.admin(SdpDatabase.BIZ).execute("CREATE TABLE " + MP_TABLE + " (id BIGINT NOT NULL, "
                + "thing_name VARCHAR(64) NOT NULL, unit_price DECIMAL(18,2) NOT NULL, created_at DATETIME(3) NOT NULL, "
                + "PRIMARY KEY (id) CLUSTERED) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin");
    }

    @AfterAll
    static void dropTables() {
        ItDb.drop(SdpDatabase.BIZ, TX_TABLE, MP_TABLE);
    }

    @TestFactory
    Stream<DynamicTest> 六个应用各自用自己的账号连自己能用的库_不能用的库没有数据源() {
        return Stream.of(SdpApp.values()).map(app -> DynamicTest.dynamicTest(app.artifactId(), () -> runner(app)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    for (SdpDatabase database : SdpDatabase.values()) {
                        if (!database.inTransactionalDatabase()) {
                            // 事实库的连接不在这里建，在聚合引擎模块里
                            assertThat(context.containsBean("factDataSource")).isFalse();
                            continue;
                        }
                        String dataSourceName = SdpDataSources.dataSource(database);
                        if (!app.allowedDatabases().contains(database)) {
                            assertThat(context.containsBean(dataSourceName)).as(dataSourceName).isFalse();
                            assertThat(context.containsBean(SdpDataSources.jdbcTemplate(database))).isFalse();
                            assertThat(context.containsBean(SdpDataSources.transactionManager(database))).isFalse();
                            assertThat(context.containsBean(SdpDataSources.sqlSessionFactory(database))).isFalse();
                            continue;
                        }
                        assertThat(context.getBean(dataSourceName)).isInstanceOf(DataSource.class);
                        assertThat(context.getBean(SdpDataSources.transactionManager(database)))
                                .isInstanceOf(PlatformTransactionManager.class);
                        assertThat(context.getBean(SdpDataSources.transactionTemplate(database)))
                                .isInstanceOf(TransactionTemplate.class);
                        assertThat(context.getBean(SdpDataSources.namedJdbcTemplate(database)))
                                .isInstanceOf(NamedParameterJdbcTemplate.class);
                        assertThat(context.getBean(SdpDataSources.sqlSessionFactory(database)))
                                .isInstanceOf(SqlSessionFactory.class);
                        JdbcTemplate jdbc = context.getBean(SdpDataSources.jdbcTemplate(database), JdbcTemplate.class);
                        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class))
                                .isEqualTo(database.schema());
                        assertThat(jdbc.queryForObject("SELECT CURRENT_USER()", String.class))
                                .startsWith(app.transactionalAccount() + "@");
                    }
                })));
    }

    @TestFactory
    Stream<DynamicTest> 应用配置了不该用的库_启动失败() {
        List<DynamicTest> tests = new ArrayList<>();
        for (SdpApp app : SdpApp.values()) {
            for (SdpDatabase forbidden : app.forbiddenDatabases()) {
                tests.add(DynamicTest.dynamicTest(app.artifactId() + " 配 " + forbidden.segment(), () -> {
                    String prefix = "sdp.datasource." + forbidden.segment() + ".";
                    String url = forbidden.inTransactionalDatabase() ? ENV.tidbUrl(forbidden) : ENV.starrocksUrl();
                    runner(app).withPropertyValues(prefix + "url=" + url, prefix + "username=sdp_processor",
                            prefix + "password=" + ENV.tidbPassword("sdp_processor")).run(context -> {
                                assertThat(context).hasFailed();
                                assertThat(context.getStartupFailure())
                                        .isInstanceOf(SdpDataSourceConfigException.class)
                                        .hasMessageContaining("不允许使用" + forbidden.displayName());
                            });
                }));
            }
        }
        assertThat(tests).hasSize(4 + 2 + 0 + 1 + 2 + 3);
        return tests.stream();
    }

    @Test
    void 应用用迁移账号或管理员账号_启动失败() {
        for (String account : List.of("sdp_migrator", "root")) {
            runner(SdpApp.BIZ_API).withPropertyValues("sdp.datasource.biz.username=" + account,
                    "sdp.datasource.biz.password=" + ENV.tidbPassword(account)).run(context -> {
                        assertThat(context).hasFailed();
                        assertThat(context.getStartupFailure()).isInstanceOf(SdpDataSourceConfigException.class);
                    });
        }
    }

    @Test
    void 没有配置数据源的应用_照常启动_没有任何数据源() {
        new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(SdpDataSourceAutoConfiguration.class))
                .withPropertyValues("spring.application.name=sdp-biz-api")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(DataSource.class);
                });
    }

    @Test
    void 数据库连不上时应用也能起来_用到时才报错() {
        runner(SdpApp.BIZ_API).withPropertyValues("sdp.datasource.biz.url=jdbc:mysql://127.0.0.1:1/sdp_biz",
                "sdp.datasource.biz.connection-timeout=1s").run(context -> {
                    assertThat(context).hasNotFailed();
                    JdbcTemplate jdbc = context.getBean(SdpDataSources.BIZ_JDBC, JdbcTemplate.class);
                    assertThatThrownBy(() -> jdbc.queryForObject("SELECT 1", Integer.class))
                            .isInstanceOf(org.springframework.dao.DataAccessException.class);
                });
    }

    @Test
    void 一个应用有多个库_注入时必须写明是哪个库() {
        runner(SdpApp.BIZ_API).run(context -> {
            assertThatThrownBy(() -> context.getBean(DataSource.class))
                    .isInstanceOf(NoUniqueBeanDefinitionException.class);
            assertThatThrownBy(() -> context.getBean(PlatformTransactionManager.class))
                    .isInstanceOf(NoUniqueBeanDefinitionException.class);
        });
    }

    @Test
    void Mapper按所在的包连到对应的库() {
        runner(SdpApp.BIZ_API).run(context -> {
            assertThat(context).hasNotFailed();
            ItBizMapper biz = context.getBean(ItBizMapper.class);
            assertThat(biz.currentDatabase()).isEqualTo("sdp_biz");
            // 写在 mapper/biz/ 下的 XML 也生效
            assertThat(biz.currentUser()).startsWith("sdp_biz@");
            assertThat(context.getBean(ItAuditMapper.class).currentDatabase()).isEqualTo("sdp_audit");
        });
        // 网关只有业务库：审计库的 Mapper 不会被登记
        runner(SdpApp.GATEWAY).run(context -> {
            assertThat(context.getBean(ItBizMapper.class).currentUser()).startsWith("sdp_gateway@");
            assertThat(context).doesNotHaveBean(ItAuditMapper.class);
        });
    }

    @Test
    void MyBatisPlus的通用增删改查在TiDB上可用_主键由代码给出_金额和时间不走样() {
        runner(SdpApp.BIZ_API).run(context -> {
            ItThingMapper mapper = context.getBean(ItThingMapper.class);
            ItThing thing = new ItThing();
            thing.setId(7_300_000_000_000_000_001L);
            thing.setThingName("螺纹钢 HRB400E");
            thing.setUnitPrice(new BigDecimal("4285.50"));
            thing.setCreatedAt(LocalDateTime.of(2026, 11, 28, 9, 30, 15, 123_000_000));
            assertThat(mapper.insert(thing)).isEqualTo(1);

            ItThing loaded = mapper.selectById(thing.getId());
            assertThat(loaded.getThingName()).isEqualTo("螺纹钢 HRB400E");
            assertThat(loaded.getUnitPrice()).isEqualTo(new BigDecimal("4285.50"));
            assertThat(loaded.getCreatedAt()).isEqualTo(thing.getCreatedAt());

            // 没给主键时不会偷偷生成一个：数据库拒绝
            ItThing noId = new ItThing();
            noId.setThingName("x");
            noId.setUnitPrice(BigDecimal.ONE);
            noId.setCreatedAt(LocalDateTime.now());
            assertThatThrownBy(() -> mapper.insert(noId)).isInstanceOf(RuntimeException.class);
            assertThat(mapper.deleteById(thing.getId())).isEqualTo(1);
        });
    }

    @Test
    void 会话时区是东八区() {
        runner(SdpApp.BIZ_API).run(context -> {
            JdbcTemplate jdbc = context.getBean(SdpDataSources.BIZ_JDBC, JdbcTemplate.class);
            assertThat(jdbc.queryForObject("SELECT @@session.time_zone", String.class))
                    .isIn("Asia/Shanghai", "+08:00");
            // 写进去的时间和读出来的一样，不被时区换算
            assertThat(jdbc.queryForObject("SELECT CAST(? AS DATETIME(3))", LocalDateTime.class,
                    LocalDateTime.of(2026, 11, 28, 23, 59, 59, 999_000_000)))
                    .isEqualTo(LocalDateTime.of(2026, 11, 28, 23, 59, 59, 999_000_000));
        });
    }

    @Test
    void 事务回滚和提交_用各库自己的事务管理器() {
        runner(SdpApp.BIZ_API).run(context -> {
            JdbcTemplate jdbc = context.getBean(SdpDataSources.BIZ_JDBC, JdbcTemplate.class);
            TransactionTemplate tx = context.getBean(SdpDataSources.BIZ_TX_TEMPLATE, TransactionTemplate.class);
            jdbc.update("DELETE FROM " + TX_TABLE + " WHERE id IN (1, 2)");

            assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
                jdbc.update("INSERT INTO " + TX_TABLE + " (id, note) VALUES (1, '回滚')");
                throw new IllegalStateException("故意失败");
            })).isInstanceOf(IllegalStateException.class);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + TX_TABLE + " WHERE id = 1", Integer.class))
                    .isZero();

            tx.executeWithoutResult(status -> jdbc.update("INSERT INTO " + TX_TABLE + " (id, note) VALUES (2, '提交')"));
            assertThat(jdbc.queryForObject("SELECT note FROM " + TX_TABLE + " WHERE id = 2", String.class))
                    .isEqualTo("提交");

            // 审计库的事务管理器管不到业务库的连接：在审计库的事务里写业务库，回滚不了
            TransactionTemplate auditTx = context.getBean(SdpDataSources.AUDIT_TX_TEMPLATE, TransactionTemplate.class);
            assertThat(auditTx.getTransactionManager())
                    .isNotSameAs(context.getBean(SdpDataSources.BIZ_TX, PlatformTransactionManager.class));
            jdbc.update("DELETE FROM " + TX_TABLE + " WHERE id = 2");
        });
    }

    @Test
    void 应用账号不能建表改表_只有迁移账号能() {
        runner(SdpApp.BIZ_API).run(context -> {
            JdbcTemplate jdbc = context.getBean(SdpDataSources.BIZ_JDBC, JdbcTemplate.class);
            assertThatThrownBy(() -> jdbc.execute("CREATE TABLE it_should_not_exist (id BIGINT PRIMARY KEY)"))
                    .hasStackTraceContaining("denied");
            assertThatThrownBy(() -> jdbc.execute("ALTER TABLE " + TX_TABLE + " ADD COLUMN x INT"))
                    .hasStackTraceContaining("denied");
            assertThatThrownBy(() -> jdbc.execute("DROP TABLE " + TX_TABLE)).hasStackTraceContaining("denied");
        });
    }
}
