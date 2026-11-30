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

    /**
     * 接着上一页最后一行往下翻时，先取“同一天里调用标识更小的”。
     * 不写成 (call_date, call_id) &lt; (?, ?)：这个版本的 TiDB 对这种写法只会把日期收窄到那一天，
     * 那一天里排在游标前面的行还是要读一遍再丢掉；一家企业一天可能有几万次调用，翻得越深读得越多。
     * 拆成“那一天里接着读”和“更早的日子”两条，每一条都是从游标的位置直接往下读。
     */
    private static final String SAME_DAY = " WHERE enterprise_id = ? AND env = ? AND call_date = ? AND call_id < ?";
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
    private final String listSameDaySql;
    private final String listByResultSql;
    private final String listByResultSameDaySql;
    private final String listByAppSql;
    private final String listByAppSameDaySql;
    private final String listByAppResultSql;
    private final String listByAppResultSameDaySql;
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
        String range = "SELECT " + COLUMNS + " FROM " + log + MINE;
        String sameDay = "SELECT " + COLUMNS + " FROM " + log + SAME_DAY;
        this.listSql = range + NEWEST_FIRST;
        this.listSameDaySql = sameDay + NEWEST_FIRST;
        this.listByResultSql = range + " AND success = ?" + NEWEST_FIRST;
        this.listByResultSameDaySql = sameDay + " AND success = ?" + NEWEST_FIRST;
        this.listByAppSql = range + " AND app_id = ?" + NEWEST_FIRST;
        this.listByAppSameDaySql = sameDay + " AND app_id = ?" + NEWEST_FIRST;
        this.listByAppResultSql = range + " AND app_id = ? AND success = ?" + NEWEST_FIRST;
        this.listByAppResultSameDaySql = sameDay + " AND app_id = ? AND success = ?" + NEWEST_FIRST;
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
        if (after == null) {
            return range(enterpriseId, env, from, to, appId, success, fetchSize);
        }
        LocalDate day = (LocalDate) after.get(0);
        long callId = ((Number) after.get(1)).longValue();
        if (day.isAfter(to)) {
            // 游标比这次的日期范围还新（隔了一天接着翻）：从范围的头上读起
            return range(enterpriseId, env, from, to, appId, success, fetchSize);
        }
        List<AccessCallLog> rows = new ArrayList<>();
        if (!day.isBefore(from)) {
            rows.addAll(query(appId, success, listSameDaySql, listByResultSameDaySql, listByAppSameDaySql,
                    listByAppResultSameDaySql, List.of(enterpriseId, env.name(), day, callId), fetchSize));
        }
        LocalDate before = day.minusDays(1);
        if (rows.size() < fetchSize && !before.isBefore(from)) {
            rows.addAll(range(enterpriseId, env, from, before, appId, success, fetchSize - rows.size()));
        }
        return rows;
    }

    private List<AccessCallLog> range(long enterpriseId, AccessEnv env, LocalDate from, LocalDate to, Long appId,
            Boolean success, int limit) {
        return query(appId, success, listSql, listByResultSql, listByAppSql, listByAppResultSql,
                List.of(enterpriseId, env.name(), from, to), limit);
    }

    private List<AccessCallLog> query(Long appId, Boolean success, String plain, String byResult, String byApp,
            String byAppResult, List<Object> head, int limit) {
        List<Object> args = new ArrayList<>(head);
        String sql;
        if (appId != null) {
            args.add(appId);
            if (success != null) {
                args.add(success ? 1 : 0);
                sql = byAppResult;
            } else {
                sql = byApp;
            }
        } else if (success != null) {
            args.add(success ? 1 : 0);
            sql = byResult;
        } else {
            sql = plain;
        }
        args.add(limit);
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

    String listSameDaySql() {
        return listSameDaySql;
    }

    String listByResultSql() {
        return listByResultSql;
    }

    String listByResultSameDaySql() {
        return listByResultSameDaySql;
    }

    String listByAppSql() {
        return listByAppSql;
    }

    String listByAppSameDaySql() {
        return listByAppSameDaySql;
    }

    String listByAppResultSql() {
        return listByAppResultSql;
    }

    String listByAppResultSameDaySql() {
        return listByAppResultSameDaySql;
    }

    String lastCalledSql() {
        return lastCalledSql;
    }
}
