package com.sdp.masterdata.dimension.persistence.biz;

import com.sdp.common.paging.KeysetCursor;
import com.sdp.common.paging.KeysetPage;
import com.sdp.common.paging.KeysetSpec;
import com.sdp.masterdata.dimension.DimensionChangeLogEntry;
import com.sdp.masterdata.dimension.DimensionChangeLogEntry.ChangeType;
import com.sdp.masterdata.dimension.DimensionChangeLogEntry.HistoryHandling;
import com.sdp.masterdata.dimension.DimensionChangeLogEntry.ObjectType;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 统计维度、分段与取值表的变更日志（业务库的 md_dim_change_log）。和变更在同一个事务里写。
 */
public final class JdbcDimensionChangeLogStore {

    public static final String DEFAULT_LOG = "md_dim_change_log";

    /** 回补批次一次最多取多少条待回补的变更。 */
    public static final int MAX_BACKFILL_FETCH = 500;

    private static final String COLUMNS = "log_id, change_type, from_pending, object_type, object_id, object_name, "
            + "product_id, dim_id, enterprise_id, raw_text, target_code, history_handling, content, impact, "
            + "change_ref, operator_name, reviewed_at, occurred_at";
    private static final KeysetSpec ORDER = KeysetSpec.descending("log_id");

    private static final RowMapper<DimensionChangeLogEntry> MAPPER = (rs, rowNum) -> new DimensionChangeLogEntry(
            rs.getLong("log_id"), ChangeType.valueOf(rs.getString("change_type")), rs.getBoolean("from_pending"),
            ObjectType.valueOf(rs.getString("object_type")), rs.getString("object_id"), rs.getString("object_name"),
            rs.getLong("product_id"), rs.getLong("dim_id"), rs.getLong("enterprise_id"), rs.getString("raw_text"),
            rs.getString("target_code"), HistoryHandling.valueOf(rs.getString("history_handling")),
            rs.getString("content"), rs.getString("impact"), rs.getString("change_ref"),
            rs.getString("operator_name"), rs.getObject("reviewed_at", LocalDateTime.class),
            rs.getObject("occurred_at", LocalDateTime.class));

    private final JdbcTemplate jdbc;
    private final String log;

    public JdbcDimensionChangeLogStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, DEFAULT_LOG);
    }

    /** 表名可以换，只是为了测试时用临时表，不动正式的表。 */
    public JdbcDimensionChangeLogStore(JdbcTemplate bizJdbcTemplate, String log) {
        this.jdbc = bizJdbcTemplate;
        this.log = DimTables.checked(log);
    }

    /**
     * 记一条。文字太长的截断。要在调用方的事务里。
     *
     * @param entry      要记的内容；生效时间不用给，按数据库的时钟
     * @param operatorId 提交这次变更的人的用户标识
     */
    public void insert(DimensionChangeLogEntry entry, long operatorId) {
        jdbc.update("INSERT INTO " + log + " (log_id, change_type, from_pending, object_type, object_id, object_name, "
                + "product_id, dim_id, enterprise_id, raw_text, target_code, history_handling, content, impact, "
                + "change_ref, operator_id, operator_name, reviewed_at, occurred_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(3))", entry.logId(),
                entry.changeType().name(), entry.fromPending(), entry.objectType().name(), entry.objectId(),
                DimTables.limit(entry.objectName(), 64), entry.productId(), entry.dimId(), entry.enterpriseId(),
                DimTables.limit(entry.rawText(), 64), DimTables.limit(entry.targetCode(), 64),
                entry.historyHandling().name(), DimTables.limit(entry.content(), 500),
                DimTables.limit(entry.impact(), 200), DimTables.limit(entry.changeRef(), 64), operatorId,
                DimTables.limit(entry.operatorName(), 64),
                entry.reviewedAt() == null ? null : Timestamp.valueOf(entry.reviewedAt()));
    }

    /** 从新到旧。 */
    public KeysetPage<DimensionChangeLogEntry> page(String cursor, int pageSize) {
        long before = cursor == null ? Long.MAX_VALUE : (Long) KeysetCursor.decode(cursor, Long.class).get(0);
        List<DimensionChangeLogEntry> rows = jdbc.query(pageSql(ORDER.fetchSize(pageSize)), MAPPER, before);
        return ORDER.page(rows, pageSize, row -> List.of(row.logId()));
    }

    /** 按标识取一条：归一回补批次引用的就是它。 */
    public Optional<DimensionChangeLogEntry> find(long logId) {
        return jdbc.query(findSql(), MAPPER, logId).stream().findFirst();
    }

    /**
     * 某一条之后生效的、在历史回补适用范围内的变更，从旧到新。归一回补批次（T-M1-05、T-M4-10）攒下一批待回补项时用：
     * 记住上次取到的最后一个 logId，下次从它之后接着取。
     *
     * @param afterLogId 从哪一条之后取；第一次给 0
     * @param limit      最多取多少条，不超过 {@link #MAX_BACKFILL_FETCH}
     */
    public List<DimensionChangeLogEntry> backfillAfter(long afterLogId, int limit) {
        if (limit < 1 || limit > MAX_BACKFILL_FETCH) {
            throw new IllegalArgumentException("一次取 1 到 " + MAX_BACKFILL_FETCH + " 条");
        }
        return jdbc.query(backfillAfterSql(limit), MAPPER, afterLogId);
    }

    String pageSql(int limit) {
        // 标识都是正数；带上下界，第一页也是主键上的一段范围，不是“全表扫描加上限”
        return "SELECT " + COLUMNS + " FROM " + log + " WHERE log_id > 0 AND " + ORDER.predicate() + " ORDER BY "
                + ORDER.orderBy() + " LIMIT " + limit;
    }

    String findSql() {
        return "SELECT " + COLUMNS + " FROM " + log + " WHERE log_id = ?";
    }

    String backfillAfterSql(int limit) {
        // 要回补的只占日志的一小部分。不指定索引时优化器会沿主键往后扫、边扫边筛，日志越多、要回补的越稀，扫得越多；
        // 指定“历史怎么办 + 标识”这个索引，只读要回补的那几行
        return "SELECT /*+ USE_INDEX(" + log + ", idx_md_dim_change_log_history) */ " + COLUMNS + " FROM " + log
                + " WHERE history_handling = 'BACKFILL' AND log_id > ? ORDER BY log_id LIMIT " + limit;
    }
}
