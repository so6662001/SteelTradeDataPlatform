package com.sdp.notify.persistence.biz;

import com.sdp.notify.NotifyTables;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 发送尝试 notify_delivery_attempt：外部通道每发一次、每拿到一次回执各一行，只追加，按事件日期分月分区。
 * 站内信写库即送达，不记尝试。
 */
public final class JdbcNotifyAttemptStore {

    public static final String DEFAULT_TABLE = "notify_delivery_attempt";

    public static final String KIND_SEND = "SEND";
    public static final String KIND_RECEIPT = "RECEIPT";

    private static final String COLUMNS = "enterprise_id, event_date, attempt_id, delivery_id, kind, attempt_no, "
            + "idempotency_key, outcome, failure_code, will_retry, attempted_at";

    private static final RowMapper<Row> MAPPER = (rs, rowNum) -> new Row(rs.getLong("enterprise_id"),
            rs.getObject("event_date", LocalDate.class), rs.getLong("attempt_id"), rs.getLong("delivery_id"),
            rs.getString("kind"), rs.getInt("attempt_no"), rs.getString("idempotency_key"),
            rs.getString("outcome"), rs.getString("failure_code"), rs.getInt("will_retry") == 1,
            rs.getObject("attempted_at", LocalDateTime.class));

    private final JdbcTemplate jdbcTemplate;
    private final String insertSql;
    private final String byDeliverySql;

    public JdbcNotifyAttemptStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, DEFAULT_TABLE);
    }

    public JdbcNotifyAttemptStore(JdbcTemplate bizJdbcTemplate, String table) {
        NotifyTables.requireTable(table, DEFAULT_TABLE);
        this.jdbcTemplate = bizJdbcTemplate;
        this.insertSql = "INSERT INTO " + table + " (" + COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        this.byDeliverySql = "SELECT " + COLUMNS + " FROM " + table
                + " WHERE enterprise_id = ? AND event_date = ? AND delivery_id = ? ORDER BY attempt_id LIMIT ?";
    }

    public void insert(Row row) {
        jdbcTemplate.update(insertSql, row.enterpriseId(), row.eventDate(), row.attemptId(), row.deliveryId(),
                row.kind(), row.attemptNo(), row.idempotencyKey(), row.outcome(), row.failureCode(),
                row.willRetry() ? 1 : 0, row.attemptedAt());
    }

    /** 一条发送记录的全部尝试，按先后。 */
    public List<Row> findByDelivery(long enterpriseId, LocalDate eventDate, long deliveryId, int limit) {
        return jdbcTemplate.query(byDeliverySql, MAPPER, enterpriseId, eventDate, deliveryId, limit);
    }

    /** 给执行计划的自检用。 */
    String byDeliverySql() {
        return byDeliverySql;
    }

    /**
     * 一次发送尝试。
     *
     * @param enterpriseId   接收企业；平台人员记 0
     * @param eventDate      事件日期（分区列）
     * @param attemptId      尝试标识
     * @param deliveryId     哪条发送记录
     * @param kind           SEND 发送；RECEIPT 查到了回执
     * @param attemptNo      第几次发送
     * @param idempotencyKey 这一次给通知端口的幂等键
     * @param outcome        结果：ACCEPTED、DELIVERED、FAILED（通道给出了失败）、ERROR（调用出错）、TIMEOUT（回执等不到）
     * @param failureCode    失败原因的编码；没有失败为空串
     * @param willRetry      之后还会不会再发
     * @param attemptedAt    什么时候
     */
    public record Row(long enterpriseId, LocalDate eventDate, long attemptId, long deliveryId, String kind,
                      int attemptNo, String idempotencyKey, String outcome, String failureCode, boolean willRetry,
                      LocalDateTime attemptedAt) {
    }
}
