package com.sdp.notify.persistence.biz;

import com.sdp.notify.NotifyTables;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 后台改过的模板和通道开关 notify_template：一个事件一个通道最多一行。没有行就用代码里登记的默认值，
 * 恢复默认就是把行删掉。行数不超过“事件数乘通道数”（两百多行），是小表。
 *
 * <p>改和删都带着版本号：两个人同时改同一行，后保存的那个会被拒绝。
 */
public final class JdbcNotifyTemplateStore {

    public static final String DEFAULT_TABLE = "notify_template";

    /** 一次全读最多多少行。远大于“事件数乘通道数”，只是不让一条 SQL 没有上限。 */
    private static final int MAX_ROWS = 2000;

    private static final String COLUMNS = "event_code, channel, enabled, title_template, body_template, "
            + "channel_template_code, version, updated_by, updated_at";

    private static final RowMapper<Row> MAPPER = (rs, rowNum) -> new Row(rs.getString("event_code"),
            rs.getString("channel"), rs.getInt("enabled") == 1, rs.getString("title_template"),
            rs.getString("body_template"), rs.getString("channel_template_code"), rs.getInt("version"),
            rs.getLong("updated_by"), rs.getObject("updated_at", LocalDateTime.class));

    private final JdbcTemplate jdbcTemplate;
    private final String allSql;
    private final String oneSql;
    private final String insertSql;
    private final String updateSql;
    private final String deleteSql;

    public JdbcNotifyTemplateStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, DEFAULT_TABLE);
    }

    public JdbcNotifyTemplateStore(JdbcTemplate bizJdbcTemplate, String table) {
        NotifyTables.requireTable(table, DEFAULT_TABLE);
        this.jdbcTemplate = bizJdbcTemplate;
        this.allSql = "SELECT " + COLUMNS + " FROM " + table + " ORDER BY event_code, channel LIMIT " + MAX_ROWS;
        this.oneSql = "SELECT " + COLUMNS + " FROM " + table + " WHERE event_code = ? AND channel = ?";
        this.insertSql = "INSERT INTO " + table + " (" + COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, 1, ?, ?)";
        this.updateSql = "UPDATE " + table + " SET enabled = ?, title_template = ?, body_template = ?, "
                + "channel_template_code = ?, version = version + 1, updated_by = ?, updated_at = ? "
                + "WHERE event_code = ? AND channel = ? AND version = ?";
        this.deleteSql = "DELETE FROM " + table + " WHERE event_code = ? AND channel = ? AND version = ?";
    }

    public List<Row> findAll() {
        return jdbcTemplate.query(allSql, MAPPER);
    }

    public Optional<Row> find(String eventCode, String channel) {
        return jdbcTemplate.query(oneSql, MAPPER, eventCode, channel).stream().findFirst();
    }

    /** 第一次自定义：新增一行，版本号从 1 起。已经有行时抛 {@code DuplicateKeyException}。 */
    public void insert(String eventCode, String channel, boolean enabled, String title, String body,
            String channelTemplateCode, long updatedBy, LocalDateTime updatedAt) {
        jdbcTemplate.update(insertSql, eventCode, channel, enabled ? 1 : 0, title, body, channelTemplateCode,
                updatedBy, updatedAt);
    }

    /**
     * @return 改了没有。false 是版本号对不上：别人已经改过或者恢复了默认
     */
    public boolean update(String eventCode, String channel, int expectedVersion, boolean enabled, String title,
            String body, String channelTemplateCode, long updatedBy, LocalDateTime updatedAt) {
        return jdbcTemplate.update(updateSql, enabled ? 1 : 0, title, body, channelTemplateCode, updatedBy,
                updatedAt, eventCode, channel, expectedVersion) == 1;
    }

    /**
     * @return 删了没有。false 是版本号对不上
     */
    public boolean delete(String eventCode, String channel, int expectedVersion) {
        return jdbcTemplate.update(deleteSql, eventCode, channel, expectedVersion) == 1;
    }

    /**
     * 后台改过的一行。
     *
     * @param eventCode           通知事件编码
     * @param channel             通道：INBOX、SMS、EMAIL、WECHAT
     * @param enabled             这个事件走不走这个通道
     * @param titleTemplate       站内信的标题模板；外部通道为空串
     * @param bodyTemplate        站内信的正文模板；外部通道为空串
     * @param channelTemplateCode 外部通道在货袋子那边报备的模板编码；站内信为空串
     * @param version             版本号，每改一次加一
     * @param updatedBy           谁改的
     * @param updatedAt           什么时候改的
     */
    public record Row(String eventCode, String channel, boolean enabled, String titleTemplate, String bodyTemplate,
                      String channelTemplateCode, int version, long updatedBy, LocalDateTime updatedAt) {
    }
}
