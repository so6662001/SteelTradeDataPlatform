package com.sdp.notify.persistence.biz;

import com.sdp.notify.NotifyTables;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 发件箱 notify_outbox：业务事务里写进来的通知事件，等着投递。投递成功就删，所以表一直很小。
 *
 * <p>上游查询服务、下游业务服务、数据处理服务的数据库账号对这张表只有插入权限，所以 {@link #insertAll} 只用 INSERT；
 * 其余方法只有业务后台（投递在那里跑）调用。
 */
public final class JdbcNotifyOutboxStore {

    public static final String DEFAULT_TABLE = "notify_outbox";

    public static final String STATE_PENDING = "PENDING";
    public static final String STATE_DEAD = "DEAD";

    private static final RowMapper<Row> MAPPER = (rs, rowNum) -> new Row(rs.getLong("outbox_id"),
            rs.getLong("enterprise_id"), rs.getString("event_code"), rs.getObject("occurred_on", LocalDate.class),
            rs.getString("dedup_key"), rs.getString("payload"), rs.getString("source_app"), rs.getInt("attempts"),
            rs.getObject("next_attempt_at", LocalDateTime.class), rs.getObject("created_at", LocalDateTime.class));

    private final JdbcTemplate jdbcTemplate;
    private final String insertSql;
    private final String dueSql;
    private final String deleteSql;
    private final String rescheduleSql;
    private final String deadSql;
    private final String stateSql;

    public JdbcNotifyOutboxStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, DEFAULT_TABLE);
    }

    public JdbcNotifyOutboxStore(JdbcTemplate bizJdbcTemplate, String table) {
        NotifyTables.requireTable(table, DEFAULT_TABLE);
        this.jdbcTemplate = bizJdbcTemplate;
        this.insertSql = "INSERT INTO " + table + " (outbox_id, enterprise_id, event_code, occurred_on, dedup_key, "
                + "payload, source_app, state, attempts, next_attempt_at, last_error, created_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, 'PENDING', 0, ?, '', ?)";
        this.dueSql = "SELECT outbox_id, enterprise_id, event_code, occurred_on, dedup_key, payload, source_app, "
                + "attempts, next_attempt_at, created_at FROM " + table
                + " WHERE state = 'PENDING' AND next_attempt_at <= ? ORDER BY next_attempt_at, outbox_id LIMIT ?";
        this.deleteSql = "DELETE FROM " + table + " WHERE outbox_id = ? AND state = 'PENDING'";
        this.rescheduleSql = "UPDATE " + table + " SET attempts = ?, next_attempt_at = ?, last_error = ? "
                + "WHERE outbox_id = ? AND state = 'PENDING'";
        this.deadSql = "UPDATE " + table + " SET state = 'DEAD', attempts = ?, last_error = ? "
                + "WHERE outbox_id = ? AND state = 'PENDING'";
        this.stateSql = "SELECT state FROM " + table + " WHERE outbox_id = ?";
    }

    /** 写进发件箱。在调用方当前的业务库事务里执行：事务回滚，这些行也没有。 */
    public void insertAll(List<Row> rows) {
        if (rows.isEmpty()) {
            return;
        }
        jdbcTemplate.batchUpdate(insertSql, rows, 200, (ps, row) -> {
            ps.setLong(1, row.outboxId());
            ps.setLong(2, row.enterpriseId());
            ps.setString(3, row.eventCode());
            ps.setObject(4, row.occurredOn());
            ps.setString(5, row.dedupKey());
            ps.setString(6, row.payload());
            ps.setString(7, row.sourceApp());
            ps.setObject(8, row.nextAttemptAt());
            ps.setObject(9, row.createdAt());
        });
    }

    /** 到了处理时间的行，最早的在前。 */
    public List<Row> findDue(LocalDateTime now, int limit) {
        return jdbcTemplate.query(dueSql, MAPPER, now, limit);
    }

    /**
     * 抢占并删除一行。要在投递的事务里调用：返回 false 是别的实例已经处理了这一行，调用方应当放弃这一次投递。
     */
    public boolean delete(long outboxId) {
        return jdbcTemplate.update(deleteSql, outboxId) == 1;
    }

    /** 这一次没有投递成功，过一会儿再试。 */
    public void reschedule(long outboxId, int attempts, LocalDateTime nextAttemptAt, String lastError) {
        jdbcTemplate.update(rescheduleSql, attempts, nextAttemptAt, lastError, outboxId);
    }

    /** 试了很多次都投递不了，不再自动重试，留着等人看。 */
    public void markDead(long outboxId, int attempts, String lastError) {
        jdbcTemplate.update(deadSql, attempts, lastError, outboxId);
    }

    /** 一行现在的状态；已经投递（删除）了的没有。给测试和排查用。 */
    public List<String> stateOf(long outboxId) {
        return jdbcTemplate.queryForList(stateSql, String.class, outboxId);
    }

    /** 查到期行的语句，给执行计划的自检用。 */
    String dueSql() {
        return dueSql;
    }

    /**
     * 发件箱里的一行。
     *
     * @param outboxId      行标识
     * @param enterpriseId  接收企业；给平台人员的、平台发起的记 0
     * @param eventCode     通知事件编码
     * @param occurredOn    事情发生的日期
     * @param dedupKey      幂等键
     * @param payload       变量和发布方指定的接收人（JSON）
     * @param sourceApp     哪个应用发布的
     * @param attempts      已经试过几次投递
     * @param nextAttemptAt 下一次什么时候处理
     * @param createdAt     发布时间
     */
    public record Row(long outboxId, long enterpriseId, String eventCode, LocalDate occurredOn, String dedupKey,
                      String payload, String sourceApp, int attempts, LocalDateTime nextAttemptAt,
                      LocalDateTime createdAt) {
    }
}
