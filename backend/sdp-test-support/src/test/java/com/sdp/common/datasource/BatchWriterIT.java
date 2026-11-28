package com.sdp.common.datasource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.app.SdpApp;
import com.sdp.common.app.SdpDatabase;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.it.ItDb;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 批量写入工具，连真的 TiDB，用数据处理应用的账号写明细库里的临时表。
 */
@SdpIntegrationTest
class BatchWriterIT {

    private static final String TABLE = "it_batch_write";

    private record Row(long enterpriseId, LocalDate bizDate, long id, BigDecimal qty, String note) {
    }

    /** 数一数执行了多少条写入语句。 */
    private static final class CountingJdbcTemplate extends JdbcTemplate {
        private final AtomicInteger statements = new AtomicInteger();
        private final List<Integer> argCounts = new ArrayList<>();

        CountingJdbcTemplate(javax.sql.DataSource dataSource) {
            super(dataSource);
        }

        @Override
        public int update(String sql, Object... args) {
            statements.incrementAndGet();
            argCounts.add(args.length);
            return super.update(sql, args);
        }
    }

    /** 数一数开了多少个事务。 */
    private static final class CountingTransaction implements TransactionOperations {
        private final TransactionTemplate delegate;
        private final AtomicInteger transactions = new AtomicInteger();

        CountingTransaction(TransactionTemplate delegate) {
            this.delegate = delegate;
        }

        @Override
        public <T> T execute(TransactionCallback<T> action) throws TransactionException {
            transactions.incrementAndGet();
            return delegate.execute(action);
        }
    }

    private CountingJdbcTemplate jdbc;
    private CountingTransaction transaction;

    @BeforeAll
    static void createTable() {
        ItDb.drop(SdpDatabase.DETAIL, TABLE);
        ItDb.admin(SdpDatabase.DETAIL).execute("CREATE TABLE " + TABLE + " (enterprise_id BIGINT NOT NULL, "
                + "biz_date DATE NOT NULL, id BIGINT NOT NULL, qty DECIMAL(18,3) NOT NULL, note VARCHAR(64) NULL, "
                + "PRIMARY KEY (enterprise_id, biz_date, id) CLUSTERED) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin");
    }

    @AfterAll
    static void dropTable() {
        ItDb.drop(SdpDatabase.DETAIL, TABLE);
    }

    @BeforeEach
    void setUp() {
        ItDb.admin(SdpDatabase.DETAIL).execute("TRUNCATE TABLE " + TABLE);
        javax.sql.DataSource dataSource = ItDb.as(SdpApp.PROCESSOR.transactionalAccount(), SdpDatabase.DETAIL)
                .getDataSource();
        // 事务要在同一个连接上，这里用一个只有一个连接的数据源
        org.springframework.jdbc.datasource.SingleConnectionDataSource single;
        try {
            single = new org.springframework.jdbc.datasource.SingleConnectionDataSource(dataSource.getConnection(), true);
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException(e);
        }
        jdbc = new CountingJdbcTemplate(single);
        transaction = new CountingTransaction(new TransactionTemplate(new DataSourceTransactionManager(single)));
    }

    private static List<Row> rows(int count) {
        List<Row> rows = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            rows.add(new Row(9_000_001L + i % 3, LocalDate.of(2026, 11, 1).plusDays(i % 28), 7_000_000_000L + i,
                    new BigDecimal(i).movePointLeft(3), i % 5 == 0 ? null : "第" + i + "行"));
        }
        return rows;
    }

    private BatchWriter.Builder<Row> builder() {
        return BatchWriter.insertInto(TABLE, "enterprise_id", "biz_date", "id", "qty", "note");
    }

    private BatchWriter<Row> build(BatchWriter.Builder<Row> builder) {
        return builder.build(jdbc, transaction,
                row -> new Object[] {row.enterpriseId(), row.bizDate(), row.id(), row.qty(), row.note()});
    }

    private int count() {
        return ItDb.admin(SdpDatabase.DETAIL).queryForObject("SELECT COUNT(*) FROM " + TABLE, Integer.class);
    }

    @Test
    void 两千三百行_每条语句五百行_每个事务一千行() {
        assertThat(build(builder()).write(rows(2300))).isEqualTo(2300);

        assertThat(count()).isEqualTo(2300);
        // 1000 + 1000 + 300 行，三个事务；每个事务里每 500 行一条语句：2 + 2 + 1 条
        assertThat(transaction.transactions.get()).isEqualTo(3);
        assertThat(jdbc.statements.get()).isEqualTo(5);
        assertThat(jdbc.argCounts).containsExactly(2500, 2500, 2500, 2500, 1500);
    }

    @Test
    void 内容写进去不走样_数量是定点小数_空值还是空值() {
        build(builder()).write(rows(10));
        JdbcTemplate admin = ItDb.admin(SdpDatabase.DETAIL);
        assertThat(admin.queryForObject("SELECT qty FROM " + TABLE + " WHERE id = ?", BigDecimal.class, 7_000_000_007L))
                .isEqualTo(new BigDecimal("0.007"));
        assertThat(admin.queryForObject("SELECT note FROM " + TABLE + " WHERE id = ?", String.class, 7_000_000_007L))
                .isEqualTo("第7行");
        assertThat(admin.queryForObject("SELECT note FROM " + TABLE + " WHERE id = ?", String.class, 7_000_000_005L))
                .isNull();
    }

    @Test
    void 冲突时覆盖_同一批重写一遍结果不变() {
        BatchWriter<Row> writer = build(builder().onDuplicateKeyUpdate("qty", "note"));
        writer.write(rows(1200));
        writer.write(rows(1200));
        assertThat(count()).isEqualTo(1200);

        List<Row> changed = List.of(new Row(9_000_001L, LocalDate.of(2026, 11, 1), 7_000_000_000L,
                new BigDecimal("99.500"), "改过"));
        writer.write(changed);
        assertThat(count()).isEqualTo(1200);
        assertThat(ItDb.admin(SdpDatabase.DETAIL).queryForObject("SELECT qty FROM " + TABLE + " WHERE id = ?",
                BigDecimal.class, 7_000_000_000L)).isEqualTo(new BigDecimal("99.500"));
    }

    @Test
    void 冲突时跳过_保留已有的行() {
        build(builder()).write(rows(3));
        BatchWriter<Row> writer = build(builder().ignoreDuplicates());
        writer.write(List.of(new Row(9_000_001L, LocalDate.of(2026, 11, 1), 7_000_000_000L, new BigDecimal("5.000"),
                "新的"), new Row(9_000_009L, LocalDate.of(2026, 11, 1), 1L, new BigDecimal("1.000"), "另一行")));
        assertThat(count()).isEqualTo(4);
        assertThat(ItDb.admin(SdpDatabase.DETAIL).queryForObject("SELECT qty FROM " + TABLE + " WHERE id = ?",
                BigDecimal.class, 7_000_000_000L)).isEqualTo(new BigDecimal("0.000"));
    }

    @Test
    void 不带冲突处理时主键重复会失败_失败的那个事务整个回滚_前面已经提交的事务不回滚() {
        List<Row> rows = rows(1500);
        // 第 1200 行和第 1100 行主键相同：落在第二个事务里
        rows.set(1200, rows.get(1100));
        assertThatThrownBy(() -> build(builder()).write(rows))
                .isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
        assertThat(count()).isEqualTo(1000);
    }

    @Test
    void 可以调小每条语句和每个事务的行数() {
        build(builder().rowsPerStatement(100).rowsPerTransaction(200)).write(rows(450));
        assertThat(count()).isEqualTo(450);
        assertThat(transaction.transactions.get()).isEqualTo(3);
        assertThat(jdbc.statements.get()).isEqualTo(5);
    }

    @Test
    void 没有行_什么也不做() {
        assertThat(build(builder()).write(List.of())).isZero();
        assertThat(transaction.transactions.get()).isZero();
    }
}
