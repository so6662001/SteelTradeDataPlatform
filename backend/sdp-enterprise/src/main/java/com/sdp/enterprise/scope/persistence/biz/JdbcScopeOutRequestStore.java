package com.sdp.enterprise.scope.persistence.biz;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 对范围外品类的请求（按天合计）的存取。一天、一家企业、一个账号、一个大类、一个入口一行，同一天再来只把次数加上去。
 */
public final class JdbcScopeOutRequestStore {

    /** 正式的表名。字段 table 只在集成测试里换成 it_scp_ 开头的临时表。 */
    public static final String DEFAULT_TABLE = "scope_out_request_daily";

    private final JdbcTemplate jdbc;
    private final String table;

    public JdbcScopeOutRequestStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, ScopeTables.DEFAULT);
    }

    public JdbcScopeOutRequestStore(JdbcTemplate bizJdbcTemplate, ScopeTables tables) {
        this.jdbc = bizJdbcTemplate;
        this.table = tables.outRequest();
    }

    /**
     * 记一次请求。
     *
     * @return 是不是这一天这个键的第一次（第一次才要告警，后面的只加次数）
     */
    public boolean add(LocalDate day, long enterpriseId, String accountKey, String categoryCode, String entry,
            String enterpriseName, String accountLabel, LocalDateTime now) {
        // 插入一行返回 1；撞了主键改成加次数返回 2
        return jdbc.update("INSERT INTO " + table + " (stat_date, enterprise_id, account_key, category_code, entry, "
                + "enterprise_name, account_label, request_count, last_at, created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, 1, ?, ?, ?) ON DUPLICATE KEY UPDATE "
                + "request_count = request_count + 1, enterprise_name = VALUES(enterprise_name), "
                + "account_label = VALUES(account_label), last_at = VALUES(last_at), updated_at = VALUES(updated_at)",
                day, enterpriseId, accountKey, categoryCode, entry, enterpriseName, accountLabel, now, now,
                now) == 1;
    }

    /** since 那天起各个（企业、账号、大类、入口）合计的次数，最近的在前，最多 limit 条。 */
    public List<OutRequest> since(LocalDate since, int limit) {
        return jdbc.query(sinceSql(), (rs, rowNum) -> new OutRequest(rs.getLong("enterprise_id"),
                rs.getString("enterprise_name"), rs.getString("account_key"), rs.getString("account_label"),
                rs.getString("category_code"), rs.getString("entry"), rs.getLong("total"),
                rs.getObject("last_at", LocalDateTime.class)), since, limit);
    }

    /** since 那天起一共多少次、涉及多少家企业。 */
    public Totals totals(LocalDate since) {
        return jdbc.queryForObject(totalsSql(),
                (rs, rowNum) -> new Totals(rs.getLong("total"), rs.getLong("enterprises")), since);
    }

    String sinceSql() {
        return "SELECT enterprise_id, account_key, category_code, entry, MAX(enterprise_name) AS enterprise_name, "
                + "MAX(account_label) AS account_label, SUM(request_count) AS total, MAX(last_at) AS last_at FROM "
                + table + " WHERE stat_date >= ? GROUP BY enterprise_id, account_key, category_code, entry "
                + "ORDER BY last_at DESC, enterprise_id, account_key, category_code, entry LIMIT ?";
    }

    String totalsSql() {
        return "SELECT COALESCE(SUM(request_count), 0) AS total, COUNT(DISTINCT enterprise_id) AS enterprises FROM "
                + table + " WHERE stat_date >= ?";
    }

    /** 一个（企业、账号、大类、入口）在窗口里的合计。 */
    public record OutRequest(long enterpriseId, String enterpriseName, String accountKey, String accountLabel,
            String categoryCode, String entry, long count, LocalDateTime lastAt) {
    }

    /** 窗口里的总数。 */
    public record Totals(long requests, long enterprises) {
    }
}
