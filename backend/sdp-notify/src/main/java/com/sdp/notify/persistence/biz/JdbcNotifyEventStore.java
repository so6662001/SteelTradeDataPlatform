package com.sdp.notify.persistence.biz;

import com.sdp.notify.NotifyTables;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 通知事件记录 notify_event：每个投递了的事件一行，按事件日期分月分区。
 * 唯一键（企业、事件日期、事件编码、幂等键）保证同一件事只投递一次。
 */
public final class JdbcNotifyEventStore {

    public static final String DEFAULT_TABLE = "notify_event";

    public static final String OUTCOME_DISPATCHED = "DISPATCHED";
    public static final String OUTCOME_NO_RECIPIENT = "NO_RECIPIENT";

    private static final String COLUMNS = "enterprise_id, event_date, event_id, event_code, dedup_key, variables, "
            + "outcome, recipient_count, source_app, published_at, created_at";

    private static final RowMapper<Row> MAPPER = (rs, rowNum) -> new Row(rs.getLong("enterprise_id"),
            rs.getObject("event_date", LocalDate.class), rs.getLong("event_id"), rs.getString("event_code"),
            rs.getString("dedup_key"), rs.getString("variables"), rs.getString("outcome"),
            rs.getInt("recipient_count"), rs.getString("source_app"),
            rs.getObject("published_at", LocalDateTime.class), rs.getObject("created_at", LocalDateTime.class));

    private final JdbcTemplate jdbcTemplate;
    private final String insertSql;
    private final String byDedupSql;

    public JdbcNotifyEventStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, DEFAULT_TABLE);
    }

    public JdbcNotifyEventStore(JdbcTemplate bizJdbcTemplate, String table) {
        NotifyTables.requireTable(table, DEFAULT_TABLE);
        this.jdbcTemplate = bizJdbcTemplate;
        this.insertSql = "INSERT INTO " + table + " (" + COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        this.byDedupSql = "SELECT " + COLUMNS + " FROM " + table
                + " WHERE enterprise_id = ? AND event_date = ? AND event_code = ? AND dedup_key = ?";
    }

    /**
     * 写一行。同一件事已经有记录时抛 {@code DuplicateKeyException}，由调用方当作“已经投递过”处理。
     * 故意不用 INSERT IGNORE：它会把“没有对应的分区”这类错误也吞掉。
     */
    public void insert(Row row) {
        jdbcTemplate.update(insertSql, row.enterpriseId(), row.eventDate(), row.eventId(), row.eventCode(),
                row.dedupKey(), row.variables(), row.outcome(), row.recipientCount(), row.sourceApp(),
                row.publishedAt(), row.createdAt());
    }

    /** 按幂等键找事件记录。 */
    public Optional<Row> findByDedupKey(long enterpriseId, LocalDate eventDate, String eventCode, String dedupKey) {
        List<Row> rows = jdbcTemplate.query(byDedupSql, MAPPER, enterpriseId, eventDate, eventCode, dedupKey);
        return rows.stream().findFirst();
    }

    /** 按幂等键查的语句，给执行计划的自检用。 */
    String byDedupSql() {
        return byDedupSql;
    }

    /**
     * 一个通知事件。
     *
     * @param enterpriseId   接收企业；给平台人员的、平台发起的记 0
     * @param eventDate      事情发生的日期（分区列）
     * @param eventId        事件标识
     * @param eventCode      通知事件编码
     * @param dedupKey       幂等键
     * @param variables      变量（JSON）。发布时已经检查过：没有数量、价格、金额
     * @param outcome        投递结果：DISPATCHED 已经分给接收人；NO_RECIPIENT 没有找到接收人
     * @param recipientCount 接收人数
     * @param sourceApp      哪个应用发布的
     * @param publishedAt    发布时间
     * @param createdAt      投递时间
     */
    public record Row(long enterpriseId, LocalDate eventDate, long eventId, String eventCode, String dedupKey,
                      String variables, String outcome, int recipientCount, String sourceApp,
                      LocalDateTime publishedAt, LocalDateTime createdAt) {
    }
}
