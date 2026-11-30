package com.sdp.enterprise.listing.persistence.biz;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 匿名编号的存取（PV-73）。这是一张大表（上架企业数乘以购买主体数）：每一条读都带企业标识，走主键；
 * “这个购买主体下面有没有这个序号”不查，由唯一键回答（撞了的那一行插不进去）。只插入，不修改不删除。
 */
public class JdbcAnonymousCodeStore {

    public static final String DEFAULT_CODE = "listing_anonymous_code";

    /** 一条语句最多写、最多按标识取多少行。 */
    public static final int MAX_ROWS = 500;

    /** 要写的一行。 */
    public record NewCode(long enterpriseId, long buyerId, String codeSuffix) {
    }

    /** 读到的一行。 */
    public record StoredCode(long enterpriseId, long buyerId, String codeSuffix) {
    }

    private final JdbcTemplate jdbc;
    private final String code;

    public JdbcAnonymousCodeStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, ListingTables.DEFAULT);
    }

    public JdbcAnonymousCodeStore(JdbcTemplate bizJdbcTemplate, ListingTables tables) {
        this.jdbc = bizJdbcTemplate;
        this.code = tables.anonymousCode();
    }

    /** 这家企业在这个购买主体那里的序号。 */
    public Optional<String> find(long enterpriseId, long buyerId) {
        return jdbc.queryForList(findSql(), String.class, enterpriseId, buyerId).stream().findFirst();
    }

    /** 这家企业在这些购买主体那里的序号：购买主体 → 序号；还没有的不在结果里。最多 {@link #MAX_ROWS} 个。 */
    public Map<Long, String> findForBuyers(long enterpriseId, Collection<Long> buyerIds) {
        Map<Long, String> found = new LinkedHashMap<>();
        if (buyerIds.isEmpty()) {
            return found;
        }
        JdbcListingStore.requireWithinLimit(buyerIds.size(), MAX_ROWS);
        List<Object> args = new ArrayList<>();
        args.add(enterpriseId);
        args.addAll(buyerIds);
        jdbc.query("SELECT buyer_id, code_suffix FROM " + code + " WHERE enterprise_id = ? AND buyer_id IN ("
                + JdbcListingStore.marks(buyerIds.size()) + ")",
                rs -> {
                    found.put(rs.getLong("buyer_id"), rs.getString("code_suffix"));
                }, args.toArray());
        return found;
    }

    /** 这些企业在这个购买主体那里的序号：企业 → 序号；还没有的不在结果里。最多 {@link #MAX_ROWS} 家。 */
    public Map<Long, String> findForEnterprises(Collection<Long> enterpriseIds, long buyerId) {
        Map<Long, String> found = new LinkedHashMap<>();
        if (enterpriseIds.isEmpty()) {
            return found;
        }
        JdbcListingStore.requireWithinLimit(enterpriseIds.size(), MAX_ROWS);
        List<Object> args = new ArrayList<>(enterpriseIds);
        args.add(buyerId);
        jdbc.query("SELECT enterprise_id, code_suffix FROM " + code + " WHERE enterprise_id IN ("
                + JdbcListingStore.marks(enterpriseIds.size()) + ") AND buyer_id = ?",
                rs -> {
                    found.put(rs.getLong("enterprise_id"), rs.getString("code_suffix"));
                }, args.toArray());
        return found;
    }

    /** 这家企业的编号，按购买主体的标识升序，最多 limit 个。第一批 afterBuyerId 传 0。 */
    public List<StoredCode> page(long enterpriseId, long afterBuyerId, int limit) {
        return jdbc.query(pageSql(), (rs, rowNum) -> new StoredCode(rs.getLong("enterprise_id"),
                rs.getLong("buyer_id"), rs.getString("code_suffix")), enterpriseId, afterBuyerId, limit);
    }

    /**
     * 写一批编号。已经有编号的（企业，购买主体）、序号在那个购买主体下面已经被用了的，那一行插不进去，不报错；
     * 调用方回头查哪些还没有，换序号再写。一次最多 {@link #MAX_ROWS} 行。
     *
     * @return 真的写进去了几行
     */
    public int insertIgnore(List<NewCode> rows, LocalDateTime now) {
        if (rows.isEmpty()) {
            return 0;
        }
        JdbcListingStore.requireWithinLimit(rows.size(), MAX_ROWS);
        List<Object> args = new ArrayList<>();
        for (NewCode row : rows) {
            args.addAll(List.of(row.enterpriseId(), row.buyerId(), row.codeSuffix(), now));
        }
        return jdbc.update("INSERT IGNORE INTO " + code + " (enterprise_id, buyer_id, code_suffix, created_at) VALUES "
                + "(?, ?, ?, ?), ".repeat(rows.size() - 1) + "(?, ?, ?, ?)", args.toArray());
    }

    String findSql() {
        return "SELECT code_suffix FROM " + code + " WHERE enterprise_id = ? AND buyer_id = ?";
    }

    String pageSql() {
        return "SELECT enterprise_id, buyer_id, code_suffix FROM " + code
                + " WHERE enterprise_id = ? AND buyer_id > ? ORDER BY buyer_id LIMIT ?";
    }
}
