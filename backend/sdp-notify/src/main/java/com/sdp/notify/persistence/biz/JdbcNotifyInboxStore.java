package com.sdp.notify.persistence.biz;

import com.sdp.common.paging.KeysetSpec;
import com.sdp.notify.NotifyTables;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 站内信 notify_inbox：一个接收人一条消息一行，按消息日期分月分区。
 *
 * <p>每个方法都带着企业、用户、所在的端三个条件：一个人只能读、只能标自己在当前这一端的消息。
 * 这三个值由调用方从登录态里取，不从请求里取。
 */
public final class JdbcNotifyInboxStore {

    public static final String DEFAULT_TABLE = "notify_inbox";

    /** 列表的排序：新的在前。 */
    public static final KeysetSpec ORDER = KeysetSpec.descending("msg_date", "message_id");

    private static final String COLUMNS = "enterprise_id, msg_date, message_id, user_id, portal_side, event_code, "
            + "event_id, level, title, body, link_page, read_flag, read_at, created_at";

    /** “我在这一端的消息”：三个条件缺一不可。 */
    private static final String MINE = " WHERE enterprise_id = ? AND user_id = ? AND portal_side = ?";
    private static final String WINDOW = " AND msg_date >= ? AND msg_date <= ?";
    private static final String NEWEST_FIRST = " ORDER BY msg_date DESC, message_id DESC LIMIT ?";

    private static final RowMapper<Row> MAPPER = (rs, rowNum) -> new Row(rs.getLong("enterprise_id"),
            rs.getObject("msg_date", LocalDate.class), rs.getLong("message_id"), rs.getLong("user_id"),
            rs.getString("portal_side"), rs.getString("event_code"), rs.getLong("event_id"), rs.getString("level"),
            rs.getString("title"), rs.getString("body"), rs.getString("link_page"), rs.getInt("read_flag") == 1,
            rs.getObject("read_at", LocalDateTime.class), rs.getObject("created_at", LocalDateTime.class));

    private final JdbcTemplate jdbcTemplate;
    private final String insertSql;
    private final String listSql;
    private final String listUnreadSql;
    private final String listAfterSql;
    private final String listUnreadAfterSql;
    private final String unreadIdsSql;
    private final String markReadSql;
    private final String markAllReadSql;

    public JdbcNotifyInboxStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, DEFAULT_TABLE);
    }

    public JdbcNotifyInboxStore(JdbcTemplate bizJdbcTemplate, String table) {
        NotifyTables.requireTable(table, DEFAULT_TABLE);
        this.jdbcTemplate = bizJdbcTemplate;
        this.insertSql = "INSERT INTO " + table + " (" + COLUMNS
                + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, NULL, ?)";
        this.listSql = "SELECT " + COLUMNS + " FROM " + table + MINE + WINDOW + NEWEST_FIRST;
        this.listUnreadSql = "SELECT " + COLUMNS + " FROM " + table + MINE + " AND read_flag = 0" + WINDOW
                + NEWEST_FIRST;
        this.listAfterSql = "SELECT " + COLUMNS + " FROM " + table + MINE + WINDOW
                + " AND (msg_date, message_id) < (?, ?)" + NEWEST_FIRST;
        this.listUnreadAfterSql = "SELECT " + COLUMNS + " FROM " + table + MINE + " AND read_flag = 0" + WINDOW
                + " AND (msg_date, message_id) < (?, ?)" + NEWEST_FIRST;
        this.unreadIdsSql = "SELECT message_id FROM " + table + MINE + " AND read_flag = 0" + WINDOW + " LIMIT ?";
        this.markReadSql = "UPDATE " + table + " SET read_flag = 1, read_at = ? WHERE enterprise_id = ? "
                + "AND msg_date = ? AND message_id = ? AND user_id = ? AND portal_side = ? AND read_flag = 0";
        this.markAllReadSql = "UPDATE " + table + " SET read_flag = 1, read_at = ?" + MINE + " AND read_flag = 0"
                + WINDOW + " LIMIT ?";
    }

    public void insertAll(List<Row> rows) {
        if (rows.isEmpty()) {
            return;
        }
        jdbcTemplate.batchUpdate(insertSql, rows, 200, (ps, row) -> {
            ps.setLong(1, row.enterpriseId());
            ps.setObject(2, row.msgDate());
            ps.setLong(3, row.messageId());
            ps.setLong(4, row.userId());
            ps.setString(5, row.portalSide());
            ps.setString(6, row.eventCode());
            ps.setLong(7, row.eventId());
            ps.setString(8, row.level());
            ps.setString(9, row.title());
            ps.setString(10, row.body());
            ps.setString(11, row.linkPage());
            ps.setObject(12, row.createdAt());
        });
    }

    /**
     * 一个人在一端的消息，新的在前。
     *
     * @param from       从哪天起（含）
     * @param to         到哪天止（含）
     * @param after      上一页最后一行的（消息日期、消息标识）；第一页为 null
     * @param unreadOnly 只要未读的
     * @param fetchSize  最多取多少行
     */
    public List<Row> list(long enterpriseId, long userId, String portalSide, LocalDate from, LocalDate to,
            List<Object> after, boolean unreadOnly, int fetchSize) {
        List<Object> args = new ArrayList<>(List.of(enterpriseId, userId, portalSide, from, to));
        String sql;
        if (after == null) {
            sql = unreadOnly ? listUnreadSql : listSql;
        } else {
            sql = unreadOnly ? listUnreadAfterSql : listAfterSql;
            args.addAll(after);
        }
        args.add(fetchSize);
        return jdbcTemplate.query(sql, MAPPER, args.toArray());
    }

    /**
     * 未读消息有多少条，最多数到 cap。只取标识在应用里数：未读数只用来显示角标，超过上限显示成“上限+”就够了，
     * 不为了一个准确的大数去扫很多行。
     */
    public int countUnread(long enterpriseId, long userId, String portalSide, LocalDate from, LocalDate to, int cap) {
        return jdbcTemplate.queryForList(unreadIdsSql, Long.class, enterpriseId, userId, portalSide, from, to, cap)
                .size();
    }

    /**
     * 把一条消息标成已读。
     *
     * @return 标了没有。不是自己的、不在这一端的、已经读过的都是 false
     */
    public boolean markRead(long enterpriseId, long userId, String portalSide, LocalDate msgDate, long messageId,
            LocalDateTime readAt) {
        return jdbcTemplate.update(markReadSql, readAt, enterpriseId, msgDate, messageId, userId, portalSide) == 1;
    }

    /**
     * 把一段日期里的未读消息标成已读，一次最多 batch 行。
     *
     * @return 这一次标了多少行；等于 batch 说明可能还有，调用方接着调
     */
    public int markAllRead(long enterpriseId, long userId, String portalSide, LocalDate from, LocalDate to,
            LocalDateTime readAt, int batch) {
        return jdbcTemplate.update(markAllReadSql, readAt, enterpriseId, userId, portalSide, from, to, batch);
    }

    /** 给执行计划的自检用。 */
    String listSql() {
        return listSql;
    }

    String listUnreadSql() {
        return listUnreadSql;
    }

    String listAfterSql() {
        return listAfterSql;
    }

    String listUnreadAfterSql() {
        return listUnreadAfterSql;
    }

    String unreadIdsSql() {
        return unreadIdsSql;
    }

    String markReadSql() {
        return markReadSql;
    }

    String markAllReadSql() {
        return markAllReadSql;
    }

    /**
     * 一条站内信。
     *
     * @param enterpriseId 接收人的企业；平台人员记 0
     * @param msgDate      消息日期（分区列）：投递的那一天
     * @param messageId    消息标识
     * @param userId       接收人
     * @param portalSide   发到哪一端：UPSTREAM、DOWNSTREAM、PLATFORM
     * @param eventCode    通知事件编码
     * @param eventId      事件标识
     * @param level        级别：INFO、WARN、ERROR
     * @param title        标题
     * @param body         正文
     * @param linkPage     点开以后去哪个页面（PRD 07 的页面编号）；没有为空串
     * @param read         读过没有
     * @param readAt       什么时候读的；没读过为 null
     * @param createdAt    写入时间
     */
    public record Row(long enterpriseId, LocalDate msgDate, long messageId, long userId, String portalSide,
                      String eventCode, long eventId, String level, String title, String body, String linkPage,
                      boolean read, LocalDateTime readAt, LocalDateTime createdAt) {
    }
}
