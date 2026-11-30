package com.sdp.access.persistence.biz;

import com.sdp.access.AccessCallLog;
import com.sdp.access.AccessEnv;
import com.sdp.common.datasource.BatchWriter;
import com.sdp.common.paging.KeysetSpec;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 调用日志 access_call_log 的存取。大表：每条语句都带企业标识和调用日期的范围，列表用键集翻页。
 *
 * <p>列表有四种走法，各走各的索引：
 * <ul>
 *   <li>只按环境：主键（企业、环境、日期、调用标识）的范围扫描；</li>
 *   <li>加“成功 / 失败”：idx_access_call_result；</li>
 *   <li>加应用（页面上是按来源系统筛选，一个来源系统在一个环境里只有一个应用）：idx_access_call_app；</li>
 *   <li>应用和成败都选了：走 idx_access_call_app，成败在取到的行里再筛。</li>
 * </ul>
 * 企业标识由调用方从登录态里取。
 */
public final class JdbcAccessCallLogStore {

    public static final String DEFAULT_LOG = "access_call_log";

    /** 列表的排序：新的在前。调用标识是受理时生成的雪花标识，同一天里按它排就是按时间排。 */
    public static final KeysetSpec ORDER = KeysetSpec.descending("call_date", "call_id");

    private static final String COLUMNS = "enterprise_id, env, call_date, call_id, app_id, source_system, called_at, "
            + "api, batch_no, row_count, http_status, result_code, result_message, success, hint_codes, duration_ms, "
            + "request_id";

    private static final String MINE = " WHERE enterprise_id = ? AND env = ? AND call_date >= ? AND call_date <= ?";
    private static final String AFTER = " AND (call_date, call_id) < (?, ?)";
    private static final String NEWEST_FIRST = " ORDER BY call_date DESC, call_id DESC LIMIT ?";

    private static final RowMapper<AccessCallLog> MAPPER = (rs, rowNum) -> {
        String hints = rs.getString("hint_codes");
        int rowCount = rs.getInt("row_count");
        Integer rows = rs.wasNull() ? null : rowCount;
        return new AccessCallLog(rs.getLong("enterprise_id"), AccessEnv.valueOf(rs.getString("env")),
                rs.getObject("call_date", LocalDate.class), rs.getLong("call_id"), rs.getLong("app_id"),
                rs.getString("source_system"), rs.getObject("called_at", LocalDateTime.class), rs.getString("api"),
                rs.getString("batch_no"), rows, rs.getInt("http_status"), rs.getInt("result_code"),
                rs.getString("result_message"), rs.getInt("success") == 1,
                hints == null || hints.isEmpty() ? List.of() : Arrays.asList(hints.split(",")),
                rs.getInt("duration_ms"), rs.getString("request_id"));
    };

    private final JdbcTemplate jdbcTemplate;
    private final BatchWriter<Row> writer;
    private final String listSql;
    private final String listAfterSql;
    private final String listByResultSql;
    private final String listByResultAfterSql;
    private final String listByAppSql;
    private final String listByAppAfterSql;
    private final String listByAppResultSql;
    private final String listByAppResultAfterSql;
    private final String lastCalledSql;

    public JdbcAccessCallLogStore(JdbcTemplate bizJdbcTemplate, TransactionOperations bizTransaction) {
        this(bizJdbcTemplate, bizTransaction, AccessTables.DEFAULT);
    }

    public JdbcAccessCallLogStore(JdbcTemplate bizJdbcTemplate, TransactionOperations bizTransaction,
            AccessTables tables) {
        this.jdbcTemplate = bizJdbcTemplate;
        String log = tables.log();
        this.writer = BatchWriter.<Row>insertInto(log, "enterprise_id", "env", "call_date", "call_id", "app_id",
                        "source_system", "called_at", "api", "batch_no", "row_count", "http_status", "result_code",
                        "result_message", "success", "hint_codes", "duration_ms", "request_id", "created_at")
                .build(bizJdbcTemplate, bizTransaction, Row::values);
        String select = "SELECT " + COLUMNS + " FROM " + log + MINE;
        this.listSql = select + NEWEST_FIRST;
        this.listAfterSql = select + AFTER + NEWEST_FIRST;
        this.listByResultSql = select + " AND success = ?" + NEWEST_FIRST;
        this.listByResultAfterSql = select + " AND success = ?" + AFTER + NEWEST_FIRST;
        this.listByAppSql = select + " AND app_id = ?" + NEWEST_FIRST;
        this.listByAppAfterSql = select + " AND app_id = ?" + AFTER + NEWEST_FIRST;
        this.listByAppResultSql = select + " AND app_id = ? AND success = ?" + NEWEST_FIRST;
        this.listByAppResultAfterSql = select + " AND app_id = ? AND success = ?" + AFTER + NEWEST_FIRST;
        this.lastCalledSql = "SELECT called_at FROM " + log + " WHERE enterprise_id = ? AND app_id = ? "
                + "AND call_date >= ? AND call_date <= ? ORDER BY call_date DESC, call_id DESC LIMIT 1";
    }

    /** 要写入的一行：一条日志加写入时间。 */
    public record Row(AccessCallLog log, LocalDateTime createdAt) {

        Object[] values() {
            return new Object[] {log.enterpriseId(), log.env().name(), log.callDate(), log.callId(), log.appId(),
                    log.sourceSystem(), log.calledAt(), log.api(), log.batchNo(), log.rowCount(), log.httpStatus(),
                    log.resultCode(), log.resultMessage(), log.success() ? 1 : 0, String.join(",", log.hintCodes()),
                    log.durationMs(), log.requestId(), createdAt};
        }
    }

    /** 成批写入：一条语句 500 行，一个事务 1000 行（{@link BatchWriter} 的默认值）。 */
    public void insertAll(List<Row> rows) {
        if (!rows.isEmpty()) {
            writer.write(rows);
        }
    }

    /**
     * 一家企业在一个环境里的调用日志，新的在前。
     *
     * @param from      从哪天起（含）
     * @param to        到哪天止（含）
     * @param appId     只要这个应用的；不限为 null
     * @param success   只要成功的（true）或失败的（false）；不限为 null
     * @param after     上一页最后一行的（调用日期、调用标识）；第一页为 null
     * @param fetchSize 最多取多少行
     */
    public List<AccessCallLog> list(long enterpriseId, AccessEnv env, LocalDate from, LocalDate to, Long appId,
            Boolean success, List<Object> after, int fetchSize) {
        List<Object> args = new ArrayList<>(List.of(enterpriseId, env.name(), from, to));
        String sql;
        if (appId != null) {
            args.add(appId);
            if (success != null) {
                args.add(success ? 1 : 0);
                sql = after == null ? listByAppResultSql : listByAppResultAfterSql;
            } else {
                sql = after == null ? listByAppSql : listByAppAfterSql;
            }
        } else if (success != null) {
            args.add(success ? 1 : 0);
            sql = after == null ? listByResultSql : listByResultAfterSql;
        } else {
            sql = after == null ? listSql : listAfterSql;
        }
        if (after != null) {
            args.addAll(after);
        }
        args.add(fetchSize);
        return jdbcTemplate.query(sql, MAPPER, args.toArray());
    }

    /** 一个应用在这段日期里最近一次调用的时间；这段日期里没有调用为空。 */
    public Optional<LocalDateTime> lastCalledAt(long enterpriseId, long appId, LocalDate from, LocalDate to) {
        return jdbcTemplate.queryForList(lastCalledSql, LocalDateTime.class, enterpriseId, appId, from, to).stream()
                .findFirst();
    }

    /** 给执行计划的自检用。 */
    String listSql() {
        return listSql;
    }

    String listAfterSql() {
        return listAfterSql;
    }

    String listByResultSql() {
        return listByResultSql;
    }

    String listByResultAfterSql() {
        return listByResultAfterSql;
    }

    String listByAppSql() {
        return listByAppSql;
    }

    String listByAppAfterSql() {
        return listByAppAfterSql;
    }

    String listByAppResultSql() {
        return listByAppResultSql;
    }

    String listByAppResultAfterSql() {
        return listByAppResultAfterSql;
    }

    String lastCalledSql() {
        return lastCalledSql;
    }
}
