package com.sdp.common.datasource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 批量写入工具生成的语句和参数检查。真正写库的测试在 sdp-test-support 的 BatchWriterIT。
 */
class BatchWriterSqlTest {

    private static BatchWriter.Builder<Object[]> builder() {
        return BatchWriter.insertInto("it_t", "enterprise_id", "id", "qty");
    }

    private static BatchWriter<Object[]> build(BatchWriter.Builder<Object[]> builder) {
        return builder.build(new JdbcTemplate(), TransactionOperations.withoutTransaction(), row -> row);
    }

    @Test
    void 一条语句带多行() {
        assertThat(build(builder()).sql(3)).isEqualTo(
                "INSERT INTO it_t (enterprise_id, id, qty) VALUES (?, ?, ?), (?, ?, ?), (?, ?, ?)");
    }

    @Test
    void 冲突时覆盖() {
        assertThat(build(builder().onDuplicateKeyUpdate("qty")).sql(1)).isEqualTo(
                "INSERT INTO it_t (enterprise_id, id, qty) VALUES (?, ?, ?) ON DUPLICATE KEY UPDATE qty = VALUES(qty)");
    }

    @Test
    void 冲突时跳过() {
        assertThat(build(builder().ignoreDuplicates()).sql(1)).startsWith("INSERT IGNORE INTO it_t ");
        assertThatThrownBy(() -> build(builder().ignoreDuplicates().onDuplicateKeyUpdate("qty")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 每条语句和每个事务都不超过一千行() {
        assertThat(BatchWriter.MAX_ROWS).isEqualTo(1000);
        assertThat(BatchWriter.DEFAULT_ROWS_PER_STATEMENT).isBetween(500, 1000);
        assertThatThrownBy(() -> builder().rowsPerStatement(1001)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> builder().rowsPerTransaction(1001)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> builder().rowsPerStatement(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> build(builder().rowsPerStatement(800).rowsPerTransaction(500)))
                .isInstanceOf(IllegalArgumentException.class);
        List<Object[]> tooMany = java.util.Collections.nCopies(1001, new Object[] {1L, 1L, 1});
        assertThatThrownBy(() -> build(builder()).writeInCurrentTransaction(tooMany))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("最多写 1000 行");
    }

    @Test
    void 表名列名不合法_拒绝() {
        assertThatThrownBy(() -> BatchWriter.insertInto("t; DROP TABLE x", "a"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> BatchWriter.insertInto("t", "a, b")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> BatchWriter.insertInto("t")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> builder().onDuplicateKeyUpdate("qty = 1"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
