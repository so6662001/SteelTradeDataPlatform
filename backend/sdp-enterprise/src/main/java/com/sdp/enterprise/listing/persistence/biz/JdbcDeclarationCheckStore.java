package com.sdp.enterprise.listing.persistence.biz;

import com.sdp.enterprise.listing.CategoryShare;
import com.sdp.enterprise.listing.CheckStatus;
import com.sdp.enterprise.listing.DeclarationCheck;
import com.sdp.enterprise.listing.RemindChannel;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 申报核对的结果和跟进的存取（DQ-28）。不是大表：只有对不上的企业才有行。
 *
 * <p>每一次修改都是带条件的更新（版本号还是读到的那个才更新），并发时只有一个成功。
 */
public class JdbcDeclarationCheckStore {

    public static final String DEFAULT_RESULT = "listing_declaration_check";

    static final String COLUMNS = "enterprise_id, status, version, months, share_percent, declared_codes, "
            + "no_data_codes, undeclared_codes, distribution, remind_count, last_reminded_at, last_remind_channel, "
            + "note, noted_by, noted_at, checked_at";

    static final RowMapper<DeclarationCheck> MAPPER = (rs, rowNum) -> new DeclarationCheck(
            rs.getLong("enterprise_id"), CheckStatus.valueOf(rs.getString("status")), rs.getLong("version"),
            rs.getInt("months"), rs.getInt("share_percent"), JdbcListingStore.split(rs.getString("declared_codes")),
            JdbcListingStore.split(rs.getString("no_data_codes")),
            JdbcListingStore.split(rs.getString("undeclared_codes")), shares(rs.getString("distribution")),
            rs.getInt("remind_count"), rs.getObject("last_reminded_at", LocalDateTime.class),
            JdbcListingStore.split(rs.getString("last_remind_channel")).stream().map(RemindChannel::valueOf).toList(),
            rs.getString("note"), rs.getObject("noted_by", Long.class),
            rs.getObject("noted_at", LocalDateTime.class), rs.getObject("checked_at", LocalDateTime.class));

    private final JdbcTemplate jdbc;
    private final String result;

    public JdbcDeclarationCheckStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, ListingTables.DEFAULT);
    }

    public JdbcDeclarationCheckStore(JdbcTemplate bizJdbcTemplate, ListingTables tables) {
        this.jdbc = bizJdbcTemplate;
        this.result = tables.declarationCheck();
    }

    public Optional<DeclarationCheck> find(long enterpriseId) {
        return jdbc.query(findSql(), MAPPER, enterpriseId).stream().findFirst();
    }

    /** 新建一家企业的核对结果。已经有了，抛 DuplicateKeyException。 */
    public void insert(DeclarationCheck created, LocalDateTime now) {
        jdbc.update("INSERT INTO " + result + " (" + COLUMNS + ", created_at, updated_at) VALUES "
                + "(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                created.enterpriseId(), created.status().name(), created.version(), created.months(),
                created.sharePercent(), String.join(",", created.declaredCodes()), joined(created.noDataCodes()),
                joined(created.undeclaredCodes()), distribution(created.distribution()), created.remindCount(),
                created.lastRemindedAt(), channels(created.lastRemindChannels()), created.note(), created.notedBy(),
                created.notedAt(), created.checkedAt(), now, now);
    }

    /**
     * 把核对结果改成 next 的样子：库里的版本号还是 expected 的才更新。
     *
     * @return 更新到了没有
     */
    public boolean update(DeclarationCheck expected, DeclarationCheck next, LocalDateTime now) {
        return jdbc.update("UPDATE " + result + " SET status = ?, version = ?, months = ?, share_percent = ?, "
                + "declared_codes = ?, no_data_codes = ?, undeclared_codes = ?, distribution = ?, remind_count = ?, "
                + "last_reminded_at = ?, last_remind_channel = ?, note = ?, noted_by = ?, noted_at = ?, "
                + "checked_at = ?, updated_at = ? WHERE enterprise_id = ? AND version = ?",
                next.status().name(), next.version(), next.months(), next.sharePercent(),
                String.join(",", next.declaredCodes()), joined(next.noDataCodes()), joined(next.undeclaredCodes()),
                distribution(next.distribution()), next.remindCount(), next.lastRemindedAt(),
                channels(next.lastRemindChannels()), next.note(), next.notedBy(), next.notedAt(), next.checkedAt(),
                now, expected.enterpriseId(), expected.version()) == 1;
    }

    /** 全部结果，按企业标识从大到小，最多 limit 家。第一批 beforeId 传 Long.MAX_VALUE。 */
    public List<DeclarationCheck> pageAll(long beforeId, int limit) {
        return jdbc.query(allPageSql(), MAPPER, beforeId, limit);
    }

    /** 某个跟进状态的结果，按企业标识从大到小，最多 limit 家。第一批 beforeId 传 Long.MAX_VALUE。 */
    public List<DeclarationCheck> pageByStatus(CheckStatus status, long beforeId, int limit) {
        return jdbc.query(statusPageSql(), MAPPER, status.name(), beforeId, limit);
    }

    String findSql() {
        return "SELECT " + COLUMNS + " FROM " + result + " WHERE enterprise_id = ?";
    }

    /** 写上大于 0：只有“小于”一个条件、给的又是最大值时，优化器把它当成全表扫描。 */
    String allPageSql() {
        return "SELECT " + COLUMNS + " FROM " + result + " WHERE enterprise_id > 0 AND enterprise_id < ?"
                + " ORDER BY enterprise_id DESC LIMIT ?";
    }

    String statusPageSql() {
        return "SELECT /*+ USE_INDEX(" + result + ", idx_ldc_status) */ " + COLUMNS + " FROM " + result
                + " WHERE status = ? AND enterprise_id < ? ORDER BY enterprise_id DESC LIMIT ?";
    }

    private static String joined(List<String> codes) {
        return codes.isEmpty() ? null : String.join(",", codes);
    }

    private static String channels(List<RemindChannel> channels) {
        return channels.isEmpty() ? null : channels.stream().map(Enum::name).collect(Collectors.joining(","));
    }

    /** 表里的写法：大类编码=占比，逗号分开。 */
    static String distribution(List<CategoryShare> shares) {
        return shares.stream().map(share -> share.categoryCode() + "=" + share.percent().toPlainString())
                .collect(Collectors.joining(","));
    }

    static List<CategoryShare> shares(String joined) {
        List<CategoryShare> shares = new ArrayList<>();
        for (String item : JdbcListingStore.split(joined)) {
            int at = item.indexOf('=');
            shares.add(new CategoryShare(item.substring(0, at), new BigDecimal(item.substring(at + 1))));
        }
        return shares;
    }
}
