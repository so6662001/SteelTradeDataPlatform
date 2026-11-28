package com.sdp.engine.persistence.fact;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.app.SdpApp;
import com.sdp.common.app.SdpDatabase;
import com.sdp.common.datasource.SdpDataSourceAutoConfiguration;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnv;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * 分析库访问组件，连真的 StarRocks：查询走 MySQL 协议，导入走 Stream Load。
 * 用管理员建一张 it_ 开头的临时主键表，测完删掉，不动正式的表。
 */
@SdpIntegrationTest
class StreamLoadIT {

    private static final SdpTestEnv ENV = SdpTestEnv.get();
    private static final String TABLE = "it_fact_load";
    private static final FactTableSpec SPEC = FactTableSpec.primaryKeyTable(TABLE,
            List.of("biz_date", "enterprise_id", "dim_key"), List.of("qty", "amount", "note"))
            .deleteFiller("qty", BigDecimal.ZERO);
    private static final LocalDate DAY = LocalDate.of(2026, 11, 28);

    private static JdbcTemplate admin;
    private static FactDatabase reader;
    private static final AtomicLong BATCH_NO = new AtomicLong(System.currentTimeMillis());

    private static FactSettings settings(String account) {
        FactSettings settings = new FactSettings();
        settings.setUrl(ENV.starrocksUrl());
        settings.setUsername(account);
        settings.setPassword(ENV.starrocksPassword(account));
        settings.setStreamLoadUrl(ENV.starrocksLoadUrl());
        return settings;
    }

    private static StreamLoadClient client(String account, Duration minInterval) {
        return new StreamLoadClient(ENV.starrocksLoadUrl(), SdpDatabase.FACT.schema(), account,
                ENV.starrocksPassword(account), minInterval, Duration.ofSeconds(60));
    }

    private static StreamLoadClient writer() {
        return client("sdp_fact_writer", Duration.ZERO);
    }

    private static String nextBatchNo() {
        return String.valueOf(BATCH_NO.incrementAndGet());
    }

    private static byte[] csv(String... rows) {
        StringBuilder data = new StringBuilder();
        for (String row : rows) {
            data.append(row.replace('|', StreamLoadClient.COLUMN_SEPARATOR)).append(StreamLoadClient.ROW_DELIMITER);
        }
        return data.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static int count() {
        return reader.jdbc().queryForObject("SELECT COUNT(*) FROM " + TABLE, Integer.class);
    }

    @BeforeAll
    static void createTable() {
        ENV.requireUp();
        admin = new JdbcTemplate(new DriverManagerDataSource(ENV.starrocksUrl(), ENV.starrocksAdminAccount(),
                ENV.starrocksPassword(ENV.starrocksAdminAccount())));
        admin.execute("DROP TABLE IF EXISTS " + SdpTestEnv.requireItName(TABLE) + " FORCE");
        admin.execute("CREATE TABLE " + TABLE + " (biz_date DATE NOT NULL, enterprise_id BIGINT NOT NULL, "
                + "dim_key VARCHAR(32) NOT NULL, qty DECIMAL(18,3) NOT NULL, amount DECIMAL(18,2) NULL, "
                + "note VARCHAR(64) NULL) PRIMARY KEY (biz_date, enterprise_id, dim_key) "
                + "DISTRIBUTED BY HASH(enterprise_id) BUCKETS 1 PROPERTIES ('replication_num' = '1')");
        reader = new FactDatabase(settings("sdp_fact_reader"));
    }

    @AfterAll
    static void dropTable() {
        reader.close();
        admin.execute("DROP TABLE IF EXISTS " + SdpTestEnv.requireItName(TABLE) + " FORCE");
    }

    @BeforeEach
    void clean() {
        admin.execute("TRUNCATE TABLE " + TABLE);
    }

    @Test
    void 导入以后用只读账号走MySQL协议查得到_金额不走样() {
        String label = StreamLoadClient.label(TABLE, nextBatchNo());
        StreamLoadResult result = writer().load(TABLE, label, SPEC.columns(), csv(
                "2026-11-28|9300001|D01|12.500|53568.75|螺纹钢",
                "2026-11-28|9300002|D01|3.000|\\N|\\N"));

        assertThat(result.alreadyLoaded()).isFalse();
        assertThat(result.loadedRows()).isEqualTo(2);
        assertThat(reader.jdbc().queryForObject("SELECT amount FROM " + TABLE + " WHERE enterprise_id = ? "
                + "AND biz_date = ?", BigDecimal.class, 9300001L, DAY)).isEqualTo(new BigDecimal("53568.75"));
        assertThat(reader.jdbc().queryForObject("SELECT note FROM " + TABLE + " WHERE enterprise_id = 9300001",
                String.class)).isEqualTo("螺纹钢");
        assertThat(reader.jdbc().queryForObject("SELECT amount FROM " + TABLE + " WHERE enterprise_id = 9300002",
                BigDecimal.class)).isNull();
        assertThat(reader.namedJdbc().queryForObject("SELECT COUNT(*) FROM " + TABLE + " WHERE biz_date = :day",
                Map.of("day", DAY), Integer.class)).isEqualTo(2);
    }

    @Test
    void 同一个标签重试_不会重复导入() {
        String label = StreamLoadClient.label(TABLE, nextBatchNo());
        byte[] data = csv("2026-11-28|9300001|D01|1.000|10.00|第一次");
        assertThat(writer().load(TABLE, label, SPEC.columns(), data).alreadyLoaded()).isFalse();

        // 重试时就算内容不一样（比如调用方重新算了一遍），已经成功的标签也不会再导一次
        StreamLoadResult retried = writer().load(TABLE, label, SPEC.columns(),
                csv("2026-11-28|9300001|D01|2.000|20.00|第二次", "2026-11-28|9300009|D01|2.000|20.00|多出来的"));
        assertThat(retried.alreadyLoaded()).isTrue();
        assertThat(retried.loadedRows()).isZero();
        assertThat(count()).isEqualTo(1);
        assertThat(reader.jdbc().queryForObject("SELECT note FROM " + TABLE, String.class)).isEqualTo("第一次");
    }

    @Test
    void 标签由表名和批次号生成_同一个批次得到同一个标签() {
        assertThat(StreamLoadClient.label(TABLE, "7300000000000000001"))
                .isEqualTo("sdp_it_fact_load_7300000000000000001")
                .isEqualTo(StreamLoadClient.label(TABLE, "7300000000000000001"));
        assertThatThrownBy(() -> StreamLoadClient.label(TABLE, "a b")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> StreamLoadClient.label(TABLE, "x".repeat(200)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 有一行不合格_整批失败_一行也不进去() {
        String label = StreamLoadClient.label(TABLE, nextBatchNo());
        assertThatThrownBy(() -> writer().load(TABLE, label, SPEC.columns(), csv(
                "2026-11-28|9300001|D01|1.000|10.00|好的",
                "不是日期|9300002|D01|1.000|10.00|坏的")))
                .isInstanceOfSatisfying(StreamLoadException.class, e -> {
                    assertThat(e.isRetryable()).isFalse();
                    assertThat(e.getMessage()).contains(label).doesNotContain("好的").doesNotContain("坏的");
                });
        assertThat(count()).isZero();
    }

    @Test
    void 只读账号不能导入() {
        String label = StreamLoadClient.label(TABLE, nextBatchNo());
        assertThatThrownBy(() -> client("sdp_fact_reader", Duration.ZERO).load(TABLE, label, SPEC.columns(),
                csv("2026-11-28|9300001|D01|1.000|10.00|x")))
                .isInstanceOfSatisfying(StreamLoadException.class, e -> assertThat(e.isRetryable()).isFalse());
        assertThat(count()).isZero();
    }

    @Test
    void 密码不对_导入被拒绝_提示里没有密码() {
        StreamLoadClient wrong = new StreamLoadClient(ENV.starrocksLoadUrl(), "sdp_fact", "sdp_fact_writer",
                "Wrong_Password_1", Duration.ZERO, Duration.ofSeconds(30));
        assertThatThrownBy(() -> wrong.load(TABLE, StreamLoadClient.label(TABLE, nextBatchNo()), SPEC.columns(),
                csv("2026-11-28|9300001|D01|1.000|10.00|x")))
                .isInstanceOfSatisfying(StreamLoadException.class,
                        e -> assertThat(e.getMessage()).doesNotContain("Wrong_Password_1"));
        assertThat(count()).isZero();
    }

    @Test
    void 表不存在_明确报错() {
        assertThatThrownBy(() -> writer().load("it_no_such_table", StreamLoadClient.label("it_no_such_table",
                nextBatchNo()), SPEC.columns(), csv("2026-11-28|9300001|D01|1.000|10.00|x")))
                .isInstanceOf(StreamLoadException.class);
    }

    @Test
    void 同一批里既有覆盖也有删除() {
        StreamLoadBatcher batcher = new StreamLoadBatcher(writer(), SPEC, StreamLoadIT::nextBatchNo, 1000,
                Duration.ofMinutes(1));
        batcher.upsert(DAY, 9300001L, "D01", new BigDecimal("1.000"), new BigDecimal("10.00"), "保留");
        batcher.upsert(DAY, 9300002L, "D01", new BigDecimal("2.000"), new BigDecimal("20.00"), "要被覆盖");
        batcher.upsert(DAY, 9300003L, "D01", new BigDecimal("3.000"), new BigDecimal("30.00"), "要被删除");
        assertThat(batcher.flush()).isEqualTo(1);
        assertThat(count()).isEqualTo(3);

        // 第二批：覆盖一行，删除一行，新增一行，新增后又删除一行，删除后又新增一行
        batcher.upsert(DAY, 9300002L, "D01", new BigDecimal("2.500"), null, "覆盖后");
        batcher.delete(DAY, 9300003L, "D01");
        batcher.upsert(DAY, 9300004L, "D01", new BigDecimal("4.000"), new BigDecimal("40.00"), "新增");
        batcher.upsert(DAY, 9300005L, "D01", new BigDecimal("5.000"), new BigDecimal("50.00"), "先增后删");
        batcher.delete(DAY, 9300005L, "D01");
        batcher.delete(DAY, 9300001L, "D01");
        batcher.upsert(DAY, 9300001L, "D01", new BigDecimal("1.100"), new BigDecimal("11.00"), "先删后增");
        assertThat(batcher.pendingRows()).isEqualTo(5);
        assertThat(batcher.flush()).isEqualTo(1);
        assertThat(batcher.pendingRows()).isZero();

        List<Map<String, Object>> rows = reader.jdbc().queryForList("SELECT enterprise_id, qty, amount, note FROM "
                + TABLE + " WHERE biz_date = ? ORDER BY enterprise_id", DAY);
        assertThat(rows).extracting(row -> row.get("enterprise_id")).containsExactly(9300001L, 9300002L, 9300004L);
        assertThat(rows.get(0).get("note")).isEqualTo("先删后增");
        assertThat((BigDecimal) rows.get(0).get("qty")).isEqualByComparingTo("1.100");
        assertThat(rows.get(1).get("note")).isEqualTo("覆盖后");
        assertThat(rows.get(1).get("amount")).isNull();
        assertThat(rows.get(2).get("note")).isEqualTo("新增");
    }

    @Test
    void 攒够行数自动导入_不够的留着等() {
        StreamLoadBatcher batcher = new StreamLoadBatcher(writer(), SPEC, StreamLoadIT::nextBatchNo, 100,
                Duration.ofMinutes(1));
        for (int i = 0; i < 250; i++) {
            batcher.upsert(DAY, 9310000L + i, "D01", new BigDecimal("1.000"), new BigDecimal("1.00"), null);
        }
        // 250 行、每批 100 行：自动导了两批，剩 50 行攒着
        assertThat(count()).isEqualTo(200);
        assertThat(batcher.pendingRows()).isEqualTo(50);
        batcher.flushIfDue();
        assertThat(count()).isEqualTo(200);
        assertThat(batcher.flush()).isEqualTo(1);
        assertThat(count()).isEqualTo(250);
    }

    @Test
    void 同一张表两次导入之间至少隔开设定的时间() {
        StreamLoadClient paced = client("sdp_fact_writer", Duration.ofMillis(1500));
        long start = System.nanoTime();
        paced.load(TABLE, StreamLoadClient.label(TABLE, nextBatchNo()), SPEC.columns(),
                csv("2026-11-28|9300001|D01|1.000|10.00|a"));
        long afterFirst = System.nanoTime();
        paced.load(TABLE, StreamLoadClient.label(TABLE, nextBatchNo()), SPEC.columns(),
                csv("2026-11-28|9300002|D01|1.000|10.00|b"));
        long afterSecond = System.nanoTime();
        assertThat(Duration.ofNanos(afterSecond - afterFirst)).isGreaterThanOrEqualTo(Duration.ofMillis(1500));
        assertThat(Duration.ofNanos(afterFirst - start)).as("第一次不用等").isLessThan(Duration.ofMillis(1500));
        assertThat(count()).isEqualTo(2);
    }

    @Test
    void 两个分析库账号都不能建表删表_只读账号不能写() {
        FactDatabase writerDb = new FactDatabase(settings("sdp_fact_writer"));
        try {
            for (FactDatabase database : List.of(writerDb, reader)) {
                assertThatThrownBy(() -> database.jdbc().execute("CREATE TABLE it_should_not_exist (id BIGINT) "
                        + "DISTRIBUTED BY HASH(id) BUCKETS 1 PROPERTIES ('replication_num' = '1')"))
                        .hasStackTraceContaining("denied");
                assertThatThrownBy(() -> database.jdbc().execute("DROP TABLE " + TABLE))
                        .hasStackTraceContaining("denied");
            }
            assertThatThrownBy(() -> reader.jdbc().update("INSERT INTO " + TABLE
                    + " VALUES ('2026-11-28', 1, 'x', 1, 1, 'x')")).hasStackTraceContaining("denied");
            assertThat(writerDb.isReachable()).isTrue();
        } finally {
            writerDb.close();
        }
    }

    @Test
    void 分析库连不上时_连通性检查返回不正常_不抛异常() {
        FactSettings settings = settings("sdp_fact_reader");
        settings.setUrl("jdbc:mysql://127.0.0.1:1/sdp_fact");
        settings.setConnectionTimeout(Duration.ofSeconds(1));
        try (FactDatabase unreachable = new FactDatabase(settings)) {
            assertThat(unreachable.isReachable()).isFalse();
            assertThat(new FactHealthIndicator(unreachable).health().getStatus().getCode()).isEqualTo("DOWN");
            assertThat(new FactHealthIndicator(unreachable).health().getDetails()).isEmpty();
        }
        assertThat(new FactHealthIndicator(reader).health().getStatus().getCode()).isEqualTo("UP");
    }

    // ------------------------------------------------------------ 自动配置

    private static ApplicationContextRunner runner(SdpApp app) {
        ApplicationContextRunner runner = new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(
                SdpDataSourceAutoConfiguration.class, SdpFactAutoConfiguration.class));
        for (Map.Entry<String, String> entry : ENV.dataSourceProperties(app).entrySet()) {
            runner = runner.withPropertyValues(entry.getKey() + "=" + entry.getValue());
        }
        return runner;
    }

    @Test
    void 聚合应用有查询和导入组件_上游查询只有查询组件_其他应用都没有() {
        runner(SdpApp.AGGREGATOR).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(FactDatabase.class).hasSingleBean(StreamLoadClient.class)
                    .hasSingleBean(FactHealthIndicator.class);
            assertThat(context.getBean(FactDatabase.class).jdbc().queryForObject("SELECT CURRENT_USER()", String.class))
                    .contains("sdp_fact_writer");
        });
        runner(SdpApp.UPSTREAM_API).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(FactDatabase.class).doesNotHaveBean(StreamLoadClient.class);
            assertThat(context.getBean(FactDatabase.class).jdbc().queryForObject("SELECT CURRENT_USER()", String.class))
                    .contains("sdp_fact_reader");
        });
        for (SdpApp app : List.of(SdpApp.GATEWAY, SdpApp.PROCESSOR, SdpApp.DOWNSTREAM_API, SdpApp.BIZ_API)) {
            runner(app).run(context -> {
                assertThat(context).hasNotFailed();
                assertThat(context).doesNotHaveBean(FactDatabase.class).doesNotHaveBean(StreamLoadClient.class);
            });
        }
    }

    @Test
    void 事实库的连接池不是Spring里的数据源_别的模块注入不到() {
        runner(SdpApp.UPSTREAM_API).run(context -> {
            assertThat(context.getBeansOfType(javax.sql.DataSource.class).keySet())
                    .containsExactlyInAnyOrder("bizDataSource", "auditDataSource", "poolDataSource");
            assertThat(context.getBeansOfType(JdbcTemplate.class).keySet())
                    .containsExactlyInAnyOrder("bizJdbcTemplate", "auditJdbcTemplate", "poolJdbcTemplate");
        });
    }

    @Test
    void 没有分析库账号的应用配了事实库_启动失败() {
        runner(SdpApp.BIZ_API).withPropertyValues("sdp.datasource.fact.url=" + ENV.starrocksUrl(),
                "sdp.datasource.fact.username=sdp_fact_reader",
                "sdp.datasource.fact.password=" + ENV.starrocksPassword("sdp_fact_reader"))
                .run(context -> assertThat(context).hasFailed());
        // 上游查询用了能导入的账号，也不行
        runner(SdpApp.UPSTREAM_API).withPropertyValues("sdp.datasource.fact.username=sdp_fact_writer",
                "sdp.datasource.fact.password=" + ENV.starrocksPassword("sdp_fact_writer"))
                .run(context -> assertThat(context).hasFailed());
    }
}
