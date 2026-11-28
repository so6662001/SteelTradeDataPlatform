package com.sdp.common.datasource;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 批量写入：一条语句带多行（INSERT INTO t (...) VALUES (...),(...)...），一个事务提交若干条语句。
 *
 * <p>依据 docs/dev/architecture.md 第 3.3 节：每条语句 500 到 1000 行，一个事务不超过 1000 行，不许逐行提交。
 * 所以这里默认每条语句 500 行、每个事务 1000 行，上限分别是 1000 行。
 *
 * <p>一批数据很大时分成多个事务提交：前面的事务已经提交，后面的失败不会回滚前面的。
 * 调用方要让写入可以重来（比如带上“主键冲突时覆盖”），或者自己记住做到哪里了。
 *
 * <p>用法：
 * <pre>
 * BatchWriter&lt;Row&gt; writer = BatchWriter.&lt;Row&gt;insertInto("detail_x", "enterprise_id", "biz_date", "id", "qty")
 *         .onDuplicateKeyUpdate("qty")
 *         .build(detailJdbcTemplate, detailTransactionTemplate, r -&gt; new Object[] {r.enterpriseId(), ...});
 * writer.write(rows);
 * </pre>
 */
public final class BatchWriter<T> {

    /** 每条语句、每个事务的行数上限（docs/dev/architecture.md 第 3.3 节）。 */
    public static final int MAX_ROWS = 1000;
    public static final int DEFAULT_ROWS_PER_STATEMENT = 500;
    public static final int DEFAULT_ROWS_PER_TRANSACTION = 1000;

    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)?");

    private final JdbcTemplate jdbcTemplate;
    private final TransactionOperations transaction;
    private final Function<T, Object[]> rowMapper;
    private final String head;
    private final String rowPlaceholders;
    private final String tail;
    private final int columnCount;
    private final int rowsPerStatement;
    private final int rowsPerTransaction;

    private BatchWriter(Builder<T> builder, JdbcTemplate jdbcTemplate, TransactionOperations transaction,
            Function<T, Object[]> rowMapper) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate);
        this.transaction = Objects.requireNonNull(transaction);
        this.rowMapper = Objects.requireNonNull(rowMapper);
        this.columnCount = builder.columns.length;
        this.rowsPerStatement = builder.rowsPerStatement;
        this.rowsPerTransaction = builder.rowsPerTransaction;
        this.head = (builder.ignoreDuplicates ? "INSERT IGNORE INTO " : "INSERT INTO ") + builder.table + " ("
                + String.join(", ", builder.columns) + ") VALUES ";
        this.rowPlaceholders = "(" + "?, ".repeat(columnCount - 1) + "?)";
        if (builder.updateColumns.length == 0) {
            this.tail = "";
        } else {
            List<String> assignments = new ArrayList<>();
            for (String column : builder.updateColumns) {
                assignments.add(column + " = VALUES(" + column + ")");
            }
            this.tail = " ON DUPLICATE KEY UPDATE " + String.join(", ", assignments);
        }
    }

    public static <T> Builder<T> insertInto(String table, String... columns) {
        return new Builder<>(table, columns);
    }

    /**
     * 写入全部行。
     *
     * @return 写了多少行（传进来的行数）
     */
    public int write(List<T> rows) {
        int written = 0;
        for (int from = 0; from < rows.size(); from += rowsPerTransaction) {
            List<T> chunk = rows.subList(from, Math.min(rows.size(), from + rowsPerTransaction));
            transaction.executeWithoutResult(status -> writeInCurrentTransaction(chunk));
            written += chunk.size();
        }
        return written;
    }

    /**
     * 在调用方已经开好的事务里写。一次最多 {@link #MAX_ROWS} 行，超过就该分成多个事务，用 {@link #write(List)}。
     */
    public void writeInCurrentTransaction(List<T> rows) {
        if (rows.size() > MAX_ROWS) {
            throw new IllegalArgumentException("一个事务最多写 " + MAX_ROWS + " 行，这次是 " + rows.size() + " 行");
        }
        for (int from = 0; from < rows.size(); from += rowsPerStatement) {
            List<T> statementRows = rows.subList(from, Math.min(rows.size(), from + rowsPerStatement));
            Object[] args = new Object[statementRows.size() * columnCount];
            int index = 0;
            for (T row : statementRows) {
                Object[] values = rowMapper.apply(row);
                if (values.length != columnCount) {
                    throw new IllegalArgumentException("每行应当有 " + columnCount + " 个值，实际是 " + values.length + " 个");
                }
                System.arraycopy(values, 0, args, index, columnCount);
                index += columnCount;
            }
            jdbcTemplate.update(sql(statementRows.size()), args);
        }
    }

    /** 带 n 行的语句。 */
    String sql(int rows) {
        StringBuilder sql = new StringBuilder(head.length() + rows * (rowPlaceholders.length() + 2) + tail.length());
        sql.append(head);
        for (int i = 0; i < rows; i++) {
            if (i > 0) {
                sql.append(", ");
            }
            sql.append(rowPlaceholders);
        }
        return sql.append(tail).toString();
    }

    public static final class Builder<T> {

        private final String table;
        private final String[] columns;
        private String[] updateColumns = new String[0];
        private boolean ignoreDuplicates;
        private int rowsPerStatement = DEFAULT_ROWS_PER_STATEMENT;
        private int rowsPerTransaction = DEFAULT_ROWS_PER_TRANSACTION;

        private Builder(String table, String[] columns) {
            requireIdentifier(table);
            if (columns.length == 0) {
                throw new IllegalArgumentException("至少要有一列");
            }
            for (String column : columns) {
                requireIdentifier(column);
            }
            this.table = table;
            this.columns = columns.clone();
        }

        /** 主键或唯一键冲突时，用新值覆盖这几列。同一批数据重写一遍，结果不变。 */
        public Builder<T> onDuplicateKeyUpdate(String... updateColumns) {
            for (String column : updateColumns) {
                requireIdentifier(column);
            }
            this.updateColumns = updateColumns.clone();
            return this;
        }

        /** 主键或唯一键冲突时，保留已有的行，跳过新行。 */
        public Builder<T> ignoreDuplicates() {
            this.ignoreDuplicates = true;
            return this;
        }

        public Builder<T> rowsPerStatement(int rows) {
            if (rows < 1 || rows > MAX_ROWS) {
                throw new IllegalArgumentException("每条语句的行数要在 1 到 " + MAX_ROWS + " 之间");
            }
            this.rowsPerStatement = rows;
            return this;
        }

        public Builder<T> rowsPerTransaction(int rows) {
            if (rows < 1 || rows > MAX_ROWS) {
                throw new IllegalArgumentException("每个事务的行数要在 1 到 " + MAX_ROWS + " 之间");
            }
            this.rowsPerTransaction = rows;
            return this;
        }

        /**
         * @param jdbcTemplate 要写的库的 JdbcTemplate
         * @param transaction  同一个库的事务模板
         * @param rowMapper    把一行对象变成各列的值，顺序和列名一致
         */
        public BatchWriter<T> build(JdbcTemplate jdbcTemplate, TransactionOperations transaction,
                Function<T, Object[]> rowMapper) {
            if (ignoreDuplicates && updateColumns.length > 0) {
                throw new IllegalArgumentException("冲突时覆盖和冲突时跳过只能选一个");
            }
            if (rowsPerStatement > rowsPerTransaction) {
                throw new IllegalArgumentException("每条语句的行数不能比每个事务的行数多");
            }
            return new BatchWriter<>(this, jdbcTemplate, transaction, rowMapper);
        }

        private static void requireIdentifier(String name) {
            if (name == null || !IDENTIFIER.matcher(name).matches()) {
                throw new IllegalArgumentException("表名、列名只能由字母、数字、下划线组成：" + name);
            }
        }
    }
}
