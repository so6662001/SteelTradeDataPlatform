package com.sdp.audit.persistence.audit;

import com.sdp.audit.AuditStore;
import com.sdp.audit.AuditStoreException;
import com.sdp.audit.Stamped;
import com.sdp.common.datasource.BatchWriter;
import java.sql.SQLException;
import java.util.List;
import java.util.function.Function;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 往一张审计表里追加：一批一个事务，一条语句带多行。两张审计表的存储类共用。
 *
 * <p>这里只有 INSERT。审计库不许改、不许删：应用账号本来也没有这两个权限，这里从代码上再保证一次——
 * 不用“主键冲突时覆盖”（它要 UPDATE 权限，而且就是在改），也不用“冲突时忽略”（会把链上的序号悄悄跳过去）。
 */
final class AppendOnlyTable<T> implements AuditStore<T> {

    private final BatchWriter<Stamped<T>> writer;

    AppendOnlyTable(JdbcTemplate auditJdbcTemplate, TransactionOperations auditTransaction, String defaultTable,
            String table, List<String> columns, Function<Stamped<T>, Object[]> rowMapper) {
        if (!table.equals(defaultTable) && !table.matches("it_audit_[a-z0-9_]+")) {
            throw new IllegalArgumentException("表名只能是正式的表，或者 it_audit_ 开头的测试表");
        }
        this.writer = BatchWriter.<Stamped<T>>insertInto(table, columns.toArray(String[]::new))
                .rowsPerStatement(BatchWriter.DEFAULT_ROWS_PER_STATEMENT)
                .rowsPerTransaction(BatchWriter.MAX_ROWS)
                .build(auditJdbcTemplate, auditTransaction, rowMapper);
    }

    @Override
    public void append(List<Stamped<T>> rows) {
        if (rows.size() > MAX_ROWS) {
            throw new IllegalArgumentException("一次最多追加 " + MAX_ROWS + " 行");
        }
        try {
            writer.write(rows);
        } catch (DuplicateKeyException e) {
            throw new AuditStoreException(true, describe(e));
        } catch (RuntimeException e) {
            throw new AuditStoreException(false, describe(e));
        }
    }

    /**
     * 只留各层异常的类名，和数据库给的错误号、状态码。不留报错的文字：里面可能带着被拒绝的那段内容。
     */
    static String describe(Throwable error) {
        StringBuilder text = new StringBuilder();
        int depth = 0;
        for (Throwable cause = error; cause != null && depth < 6; cause = cause.getCause(), depth++) {
            if (depth > 0) {
                text.append(" <- ");
            }
            text.append(cause.getClass().getSimpleName());
            if (cause instanceof SQLException sql) {
                text.append("(错误号 ").append(sql.getErrorCode()).append("，状态码 ").append(sql.getSQLState())
                        .append(')');
            }
        }
        return text.toString();
    }
}
