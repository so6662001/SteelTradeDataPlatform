package com.sdp.masterdata.category.persistence.biz;

import com.sdp.common.paging.KeysetCursor;
import com.sdp.common.paging.KeysetPage;
import com.sdp.common.paging.KeysetSpec;
import com.sdp.masterdata.category.CategoryChangeLogEntry;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 品类树的变更日志（业务库的 md_category_change_log）。和变更在同一个事务里写。
 */
public final class JdbcCategoryChangeLogStore {

    public static final String DEFAULT_LOG = "md_category_change_log";

    private static final String COLUMNS = "log_id, object_type, object_id, object_name, action, content, impact, "
            + "change_ref, operator_name, occurred_at";
    private static final KeysetSpec ORDER = KeysetSpec.descending("log_id");

    private static final RowMapper<CategoryChangeLogEntry> MAPPER = (rs, rowNum) -> new CategoryChangeLogEntry(
            rs.getLong("log_id"), CategoryChangeLogEntry.ObjectType.valueOf(rs.getString("object_type")),
            rs.getString("object_id"), rs.getString("object_name"),
            CategoryChangeLogEntry.Action.valueOf(rs.getString("action")), rs.getString("content"),
            rs.getString("impact"), rs.getString("change_ref"), rs.getString("operator_name"),
            rs.getObject("occurred_at", LocalDateTime.class));

    private final JdbcTemplate jdbc;
    private final String log;

    public JdbcCategoryChangeLogStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, DEFAULT_LOG);
    }

    /** 表名可以换，只是为了测试时用临时表，不动正式的表。 */
    public JdbcCategoryChangeLogStore(JdbcTemplate bizJdbcTemplate, String log) {
        this.jdbc = bizJdbcTemplate;
        this.log = Tables.checked(log);
    }

    /**
     * 记一条。文字太长的截断。要在调用方的事务里。
     *
     * @param entry      要记的内容；生效时间不用给，按数据库的时钟
     * @param operatorId 提交这次变更的人的用户标识
     */
    public void insert(CategoryChangeLogEntry entry, long operatorId) {
        jdbc.update("INSERT INTO " + log + " (log_id, object_type, object_id, object_name, action, content, impact, "
                + "change_ref, operator_id, operator_name, occurred_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(3))",
                entry.logId(), entry.objectType().name(), entry.objectId(), limit(entry.objectName(), 64),
                entry.action().name(), limit(entry.content(), 500), limit(entry.impact(), 200),
                limit(entry.changeRef(), 64), operatorId, limit(entry.operatorName(), 64));
    }

    /** 从新到旧。 */
    public KeysetPage<CategoryChangeLogEntry> page(String cursor, int pageSize) {
        long before = cursor == null ? Long.MAX_VALUE : (Long) KeysetCursor.decode(cursor, Long.class).get(0);
        List<CategoryChangeLogEntry> rows = jdbc.query(pageSql(ORDER.fetchSize(pageSize)), MAPPER, before);
        return ORDER.page(rows, pageSize, row -> List.of(row.logId()));
    }

    String pageSql(int limit) {
        // 标识都是正数；带上下界，第一页也是主键上的一段范围，不是“全表扫描加上限”
        return "SELECT " + COLUMNS + " FROM " + log + " WHERE log_id > 0 AND " + ORDER.predicate() + " ORDER BY "
                + ORDER.orderBy() + " LIMIT " + limit;
    }

    private static String limit(String text, int max) {
        if (text == null || text.length() <= max) {
            return text;
        }
        return text.substring(0, max - 1) + "…";
    }
}
