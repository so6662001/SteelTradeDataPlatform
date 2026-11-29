package com.sdp.notify.persistence.biz;

import com.sdp.notify.NotifyTables;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 发送记录 notify_delivery：一个事件、一个接收人、一个通道一行，按事件日期分月分区。
 *
 * <p>状态：PENDING 待发送 → ACCEPTED 通道已受理 → DELIVERED 已送达 / FAILED 发送失败；
 * PENDING 也可以直接到 DELIVERED 或 FAILED。DELIVERED、FAILED 是终态，{@link #update} 不会改终态的行。
 */
public final class JdbcNotifyDeliveryStore {

    public static final String DEFAULT_TABLE = "notify_delivery";

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_ACCEPTED = "ACCEPTED";
    public static final String STATUS_DELIVERED = "DELIVERED";
    public static final String STATUS_FAILED = "FAILED";

    public static final String RECIPIENT_USER = "USER";
    public static final String RECIPIENT_EXTERNAL_MOBILE = "EXTERNAL_MOBILE";

    private static final String COLUMNS = "enterprise_id, event_date, delivery_id, event_id, event_code, channel, "
            + "recipient_type, user_id, portal_side, recipient_masked, status, attempts, failure_code, "
            + "port_delivery_id, created_at, updated_at, completed_at";

    private static final RowMapper<Row> MAPPER = (rs, rowNum) -> new Row(rs.getLong("enterprise_id"),
            rs.getObject("event_date", LocalDate.class), rs.getLong("delivery_id"), rs.getLong("event_id"),
            rs.getString("event_code"), rs.getString("channel"), rs.getString("recipient_type"),
            rs.getLong("user_id"), rs.getString("portal_side"), rs.getString("recipient_masked"),
            rs.getString("status"), rs.getInt("attempts"), rs.getString("failure_code"),
            rs.getString("port_delivery_id"), rs.getObject("created_at", LocalDateTime.class),
            rs.getObject("updated_at", LocalDateTime.class), rs.getObject("completed_at", LocalDateTime.class));

    private final JdbcTemplate jdbcTemplate;
    private final String insertSql;
    private final String updateSql;
    private final String byEventSql;
    private final String byIdSql;

    public JdbcNotifyDeliveryStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, DEFAULT_TABLE);
    }

    public JdbcNotifyDeliveryStore(JdbcTemplate bizJdbcTemplate, String table) {
        NotifyTables.requireTable(table, DEFAULT_TABLE);
        this.jdbcTemplate = bizJdbcTemplate;
        this.insertSql = "INSERT INTO " + table + " (" + COLUMNS
                + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        this.updateSql = "UPDATE " + table + " SET status = ?, attempts = ?, failure_code = ?, port_delivery_id = ?, "
                + "updated_at = ?, completed_at = ? WHERE enterprise_id = ? AND event_date = ? AND delivery_id = ? "
                + "AND status IN ('PENDING', 'ACCEPTED')";
        this.byEventSql = "SELECT " + COLUMNS + " FROM " + table
                + " WHERE enterprise_id = ? AND event_date = ? AND event_id = ? ORDER BY delivery_id LIMIT ?";
        this.byIdSql = "SELECT " + COLUMNS + " FROM " + table
                + " WHERE enterprise_id = ? AND event_date = ? AND delivery_id = ?";
    }

    public void insertAll(List<Row> rows) {
        if (rows.isEmpty()) {
            return;
        }
        jdbcTemplate.batchUpdate(insertSql, rows, 200, (ps, row) -> {
            ps.setLong(1, row.enterpriseId());
            ps.setObject(2, row.eventDate());
            ps.setLong(3, row.deliveryId());
            ps.setLong(4, row.eventId());
            ps.setString(5, row.eventCode());
            ps.setString(6, row.channel());
            ps.setString(7, row.recipientType());
            ps.setLong(8, row.userId());
            ps.setString(9, row.portalSide());
            ps.setString(10, row.recipientMasked());
            ps.setString(11, row.status());
            ps.setInt(12, row.attempts());
            ps.setString(13, row.failureCode());
            ps.setString(14, row.portDeliveryId());
            ps.setObject(15, row.createdAt());
            ps.setObject(16, row.updatedAt());
            ps.setObject(17, row.completedAt());
        });
    }

    /**
     * 记下一次发送之后的情况。
     *
     * @return 改了没有；已经是终态的行不改，返回 false
     */
    public boolean update(long enterpriseId, LocalDate eventDate, long deliveryId, String status, int attempts,
            String failureCode, String portDeliveryId, LocalDateTime updatedAt, LocalDateTime completedAt) {
        return jdbcTemplate.update(updateSql, status, attempts, failureCode, portDeliveryId, updatedAt, completedAt,
                enterpriseId, eventDate, deliveryId) == 1;
    }

    /** 一个事件的发送记录。 */
    public List<Row> findByEvent(long enterpriseId, LocalDate eventDate, long eventId, int limit) {
        return jdbcTemplate.query(byEventSql, MAPPER, enterpriseId, eventDate, eventId, limit);
    }

    public Optional<Row> find(long enterpriseId, LocalDate eventDate, long deliveryId) {
        return jdbcTemplate.query(byIdSql, MAPPER, enterpriseId, eventDate, deliveryId).stream().findFirst();
    }

    /** 给执行计划的自检用。 */
    String byEventSql() {
        return byEventSql;
    }

    String byIdSql() {
        return byIdSql;
    }

    String updateSql() {
        return updateSql;
    }

    /**
     * 一条发送记录。
     *
     * @param enterpriseId    接收企业；平台人员记 0
     * @param eventDate       事件日期（分区列）
     * @param deliveryId      发送记录标识
     * @param eventId         事件标识
     * @param eventCode       通知事件编码
     * @param channel         通道：INBOX、SMS、EMAIL、WECHAT
     * @param recipientType   USER 已注册的用户；EXTERNAL_MOBILE 未注册的联系人
     * @param userId          接收用户；未注册的联系人记 0
     * @param portalSide      接收人在哪一端；未注册的联系人为空串
     * @param recipientMasked 接收人的写法，打过码：用户是 u 加标识，手机号只留前三后四
     * @param status          状态
     * @param attempts        发了几次
     * @param failureCode     失败原因的编码；没有失败为空串
     * @param portDeliveryId  通知端口返回的发送记录标识；没有为空串
     * @param createdAt       创建时间
     * @param updatedAt       最近一次变化的时间
     * @param completedAt     到终态的时间；还没到为 null
     */
    public record Row(long enterpriseId, LocalDate eventDate, long deliveryId, long eventId, String eventCode,
                      String channel, String recipientType, long userId, String portalSide, String recipientMasked,
                      String status, int attempts, String failureCode, String portDeliveryId,
                      LocalDateTime createdAt, LocalDateTime updatedAt, LocalDateTime completedAt) {
    }
}
