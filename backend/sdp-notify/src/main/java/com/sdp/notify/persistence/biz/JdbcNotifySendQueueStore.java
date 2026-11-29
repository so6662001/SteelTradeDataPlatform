package com.sdp.notify.persistence.biz;

import com.sdp.notify.NotifyTables;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 外部通道的发送队列 notify_send_queue：还没有最终结果的发送，一条发送记录一行；有了结果就删，所以表一直很小。
 *
 * <p>多个实例不重复发：处理一行之前先 {@link #claim}，把“下一次处理时间”从读到的值改成租约到期的时间，
 * 改成功的那个实例才去发。实例中途死掉的，租约到期以后别的实例接手，用同一个幂等键重发，通知端口不会真的发两条。
 */
public final class JdbcNotifySendQueueStore {

    public static final String DEFAULT_TABLE = "notify_send_queue";

    public static final String PHASE_SEND = "SEND";
    public static final String PHASE_RECEIPT = "RECEIPT";

    private static final String COLUMNS = "delivery_id, enterprise_id, event_date, channel, phase, round_no, "
            + "attempts, payload, port_delivery_id, accepted_at, next_attempt_at, created_at";

    private static final RowMapper<Row> MAPPER = (rs, rowNum) -> new Row(rs.getLong("delivery_id"),
            rs.getLong("enterprise_id"), rs.getObject("event_date", LocalDate.class), rs.getString("channel"),
            rs.getString("phase"), rs.getInt("round_no"), rs.getInt("attempts"), rs.getString("payload"),
            rs.getString("port_delivery_id"), rs.getObject("accepted_at", LocalDateTime.class),
            rs.getObject("next_attempt_at", LocalDateTime.class), rs.getObject("created_at", LocalDateTime.class));

    private final JdbcTemplate jdbcTemplate;
    private final String insertSql;
    private final String dueSql;
    private final String claimSql;
    private final String saveSql;
    private final String deleteSql;
    private final String byIdSql;

    public JdbcNotifySendQueueStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, DEFAULT_TABLE);
    }

    public JdbcNotifySendQueueStore(JdbcTemplate bizJdbcTemplate, String table) {
        NotifyTables.requireTable(table, DEFAULT_TABLE);
        this.jdbcTemplate = bizJdbcTemplate;
        this.insertSql = "INSERT INTO " + table + " (" + COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        this.dueSql = "SELECT " + COLUMNS + " FROM " + table
                + " WHERE next_attempt_at <= ? ORDER BY next_attempt_at, delivery_id LIMIT ?";
        this.claimSql = "UPDATE " + table + " SET next_attempt_at = ? WHERE delivery_id = ? AND next_attempt_at = ?";
        this.saveSql = "UPDATE " + table + " SET phase = ?, round_no = ?, attempts = ?, port_delivery_id = ?, "
                + "accepted_at = ?, next_attempt_at = ? WHERE delivery_id = ? AND next_attempt_at = ?";
        this.deleteSql = "DELETE FROM " + table + " WHERE delivery_id = ? AND next_attempt_at = ?";
        this.byIdSql = "SELECT " + COLUMNS + " FROM " + table + " WHERE delivery_id = ?";
    }

    public void insertAll(List<Row> rows) {
        if (rows.isEmpty()) {
            return;
        }
        jdbcTemplate.batchUpdate(insertSql, rows, 200, (ps, row) -> {
            ps.setLong(1, row.deliveryId());
            ps.setLong(2, row.enterpriseId());
            ps.setObject(3, row.eventDate());
            ps.setString(4, row.channel());
            ps.setString(5, row.phase());
            ps.setInt(6, row.roundNo());
            ps.setInt(7, row.attempts());
            ps.setString(8, row.payload());
            ps.setString(9, row.portDeliveryId());
            ps.setObject(10, row.acceptedAt());
            ps.setObject(11, row.nextAttemptAt());
            ps.setObject(12, row.createdAt());
        });
    }

    /** 到了处理时间的行，最早的在前。 */
    public List<Row> findDue(LocalDateTime now, int limit) {
        return jdbcTemplate.query(dueSql, MAPPER, now, limit);
    }

    /**
     * 抢占一行：把下一次处理时间从读到的值改成租约到期的时间。
     *
     * @return 抢到没有。没抢到是别的实例已经在处理
     */
    public boolean claim(long deliveryId, LocalDateTime seenNextAttemptAt, LocalDateTime leaseUntil) {
        return jdbcTemplate.update(claimSql, leaseUntil, deliveryId, seenNextAttemptAt) == 1;
    }

    /**
     * 记下处理之后的情况，并定下一次处理时间。只有租约还是自己的才改。
     *
     * @return 改了没有。false 是租约已经过期、被别的实例接手了，调用方应当放弃自己这一次的结果
     */
    public boolean save(long deliveryId, LocalDateTime leaseUntil, String phase, int roundNo, int attempts,
            String portDeliveryId, LocalDateTime acceptedAt, LocalDateTime nextAttemptAt) {
        return jdbcTemplate.update(saveSql, phase, roundNo, attempts, portDeliveryId, acceptedAt, nextAttemptAt,
                deliveryId, leaseUntil) == 1;
    }

    /** 有了最终结果，从队列里拿掉。只有租约还是自己的才删。 */
    public boolean delete(long deliveryId, LocalDateTime leaseUntil) {
        return jdbcTemplate.update(deleteSql, deliveryId, leaseUntil) == 1;
    }

    /** 一条发送在队列里的情况；已经有最终结果的没有。给测试和排查用。 */
    public List<Row> find(long deliveryId) {
        return jdbcTemplate.query(byIdSql, MAPPER, deliveryId);
    }

    /** 查到期行的语句，给执行计划的自检用。 */
    String dueSql() {
        return dueSql;
    }

    /**
     * 队列里的一行。
     *
     * @param deliveryId     发送记录标识
     * @param enterpriseId   接收企业；平台人员、平台发起的记 0
     * @param eventDate      事件日期（找发送记录要用）
     * @param channel        通道：SMS、EMAIL、WECHAT
     * @param phase          SEND 要发送；RECEIPT 已受理，等回执
     * @param roundNo        第几轮。通道明确给出失败以后再发要换一个幂等键，轮次加一；调用出错的重试不换
     * @param attempts       发了几次
     * @param payload        发送要用的内容（JSON）：通道模板编码、模板参数、接收人
     * @param portDeliveryId 通知端口返回的发送记录标识；还没有为空串
     * @param acceptedAt     通道受理的时间；还没有受理为 null
     * @param nextAttemptAt  下一次处理时间；正在处理时是租约到期的时间
     * @param createdAt      创建时间
     */
    public record Row(long deliveryId, long enterpriseId, LocalDate eventDate, String channel, String phase,
                      int roundNo, int attempts, String payload, String portDeliveryId, LocalDateTime acceptedAt,
                      LocalDateTime nextAttemptAt, LocalDateTime createdAt) {
    }
}
