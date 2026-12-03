package com.sdp.enterprise.persistence.biz;

import com.sdp.common.paging.KeysetCursor;
import com.sdp.common.paging.KeysetPage;
import com.sdp.common.paging.KeysetSpec;
import com.sdp.enterprise.buyer.AffiliationBasis;
import com.sdp.enterprise.buyer.Buyer;
import com.sdp.enterprise.buyer.BuyerMember;
import com.sdp.enterprise.buyer.BuyerStatus;
import com.sdp.enterprise.buyer.BuyerType;
import com.sdp.enterprise.buyer.MemberRole;
import com.sdp.enterprise.buyer.MemberStatus;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 购买主体和集团归并关系的读写。
 */
public final class JdbcBuyerStore {

    public static final String DEFAULT_BUYER = "buyer";
    public static final String DEFAULT_MEMBER = "buyer_member";

    /** 一次按标识取最多取多少个。 */
    public static final int MAX_IDS = 200;

    static final String BUYER_COLUMNS = "buyer_id, buyer_type, name, principal_enterprise_id, status, "
            + "merged_into_buyer_id, version";

    static final String MEMBER_COLUMNS = "member_id, buyer_id, enterprise_id, member_role, basis, note, status, "
            + "registered_by, registered_at, reviewed_by, reviewed_at, ended_by, ended_at, end_reason";

    static final RowMapper<Buyer> BUYER_MAPPER = (rs, rowNum) -> new Buyer(rs.getLong("buyer_id"),
            BuyerType.valueOf(rs.getString("buyer_type")), rs.getString("name"),
            rs.getLong("principal_enterprise_id"), BuyerStatus.valueOf(rs.getString("status")),
            rs.getObject("merged_into_buyer_id", Long.class), rs.getLong("version"));

    static final RowMapper<BuyerMember> MEMBER_MAPPER = (rs, rowNum) -> new BuyerMember(rs.getLong("member_id"),
            rs.getLong("buyer_id"), rs.getLong("enterprise_id"), MemberRole.valueOf(rs.getString("member_role")),
            AffiliationBasis.valueOf(rs.getString("basis")), rs.getString("note"),
            MemberStatus.valueOf(rs.getString("status")), rs.getLong("registered_by"),
            rs.getObject("registered_at", LocalDateTime.class), rs.getObject("reviewed_by", Long.class),
            rs.getObject("reviewed_at", LocalDateTime.class), rs.getObject("ended_by", Long.class),
            rs.getObject("ended_at", LocalDateTime.class), rs.getString("end_reason"));

    private final JdbcTemplate jdbc;
    private final String buyer;
    private final String member;

    public JdbcBuyerStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, EnterpriseTables.DEFAULT);
    }

    public JdbcBuyerStore(JdbcTemplate bizJdbcTemplate, EnterpriseTables tables) {
        this.jdbc = bizJdbcTemplate;
        this.buyer = tables.buyer();
        this.member = tables.member();
    }

    public Optional<Buyer> findBuyer(long buyerId) {
        return jdbc.query(findBuyerSql(), BUYER_MAPPER, buyerId).stream().findFirst();
    }

    /** 以这家企业为本部的购买主体（不管状态）。 */
    public Optional<Buyer> findBuyerByPrincipal(long enterpriseId) {
        return jdbc.query(findBuyerByPrincipalSql(), BUYER_MAPPER, enterpriseId).stream().findFirst();
    }

    public List<Buyer> findBuyersByIds(Collection<Long> buyerIds) {
        if (buyerIds.isEmpty()) {
            return List.of();
        }
        requireWithinLimit(buyerIds);
        return jdbc.query(buyersByIdsSql(buyerIds.size()), BUYER_MAPPER, buyerIds.toArray());
    }

    /**
     * 下面几个“加锁读”是给改归并关系的事务用的。事务里普通的查询看到的是事务开始那一刻的数据，
     * 等别的事务提交以后再查也看不到它刚写的；加锁读看到的是最新的已提交数据，并且把读到的行锁到事务结束。
     * 改归并关系的每一步判断都要基于最新数据，所以都用加锁读。
     */
    public Optional<Buyer> findBuyerForUpdate(long buyerId) {
        return jdbc.query("SELECT " + BUYER_COLUMNS + " FROM " + buyer + " WHERE buyer_id = ? FOR UPDATE",
                BUYER_MAPPER, buyerId).stream().findFirst();
    }

    public Optional<Buyer> findBuyerByPrincipalForUpdate(long enterpriseId) {
        return jdbc.query("SELECT " + BUYER_COLUMNS + " FROM " + buyer
                + " WHERE principal_enterprise_id = ? FOR UPDATE", BUYER_MAPPER, enterpriseId).stream().findFirst();
    }

    public Optional<BuyerMember> findMemberForUpdate(long memberId) {
        return jdbc.query("SELECT " + MEMBER_COLUMNS + " FROM " + member + " WHERE member_id = ? FOR UPDATE",
                MEMBER_MAPPER, memberId).stream().findFirst();
    }

    public Optional<BuyerMember> findOpenMemberOfForUpdate(long enterpriseId) {
        return jdbc.query("SELECT " + MEMBER_COLUMNS + " FROM " + member
                + " WHERE enterprise_id = ? AND open_marker = 1 FOR UPDATE", MEMBER_MAPPER, enterpriseId).stream()
                .findFirst();
    }

    public int countMembersForUpdate(long buyerId, MemberStatus status) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM " + member
                + " WHERE buyer_id = ? AND status = ? FOR UPDATE", Integer.class, buyerId, status.name());
        return count == null ? 0 : count;
    }

    /** 新建购买主体。这家企业已经是某个购买主体的本部，抛 DuplicateKeyException。 */
    public void insertBuyer(Buyer created, LocalDateTime now) {
        jdbc.update("INSERT INTO " + buyer + " (" + BUYER_COLUMNS + ", created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)", created.buyerId(), created.type().name(), created.name(),
                created.principalEnterpriseId(), created.status().name(), created.mergedIntoBuyerId(),
                created.version(), now, now);
    }

    /** 按版本号做条件更新购买主体，版本号加 1。版本号已经变了返回 false。 */
    public boolean updateBuyer(Buyer next, long expectedVersion, LocalDateTime now) {
        return jdbc.update("UPDATE " + buyer + " SET buyer_type = ?, name = ?, status = ?, merged_into_buyer_id = ?, "
                + "version = ?, updated_at = ? WHERE buyer_id = ? AND version = ?", next.type().name(), next.name(),
                next.status().name(), next.mergedIntoBuyerId(), expectedVersion + 1, now, next.buyerId(),
                expectedVersion) == 1;
    }

    /** 有效的购买主体，按标识从大到小（新建的在前）翻页。 */
    public KeysetPage<Buyer> pageActiveBuyers(String cursor, int pageSize) {
        KeysetSpec spec = KeysetSpec.descending("buyer_id");
        List<Object> args = new ArrayList<>();
        String sql = activeBuyersSql(spec, cursor, pageSize, args);
        List<Buyer> rows = jdbc.query(sql, BUYER_MAPPER, args.toArray());
        return spec.page(rows, pageSize, row -> List.of(row.buyerId()));
    }

    /** “家数”：有效的购买主体有多少个。一个集团算一家。 */
    public long countActiveBuyers() {
        Long count = jdbc.queryForObject(countActiveBuyersSql(), Long.class);
        return count == null ? 0 : count;
    }

    public Optional<BuyerMember> findMember(long memberId) {
        return jdbc.query("SELECT " + MEMBER_COLUMNS + " FROM " + member + " WHERE member_id = ?", MEMBER_MAPPER,
                memberId).stream().findFirst();
    }

    /** 这家企业没结束的那条归并关系（待复核或已生效），最多一条。 */
    public Optional<BuyerMember> findOpenMemberOf(long enterpriseId) {
        return jdbc.query(openMemberOfSql(), MEMBER_MAPPER, enterpriseId).stream().findFirst();
    }

    /** 一组企业各自没结束的归并关系。 */
    public List<BuyerMember> findOpenMembersOf(Collection<Long> enterpriseIds) {
        if (enterpriseIds.isEmpty()) {
            return List.of();
        }
        requireWithinLimit(enterpriseIds);
        return jdbc.query(openMembersOfSql(enterpriseIds.size()), MEMBER_MAPPER, enterpriseIds.toArray());
    }

    /** 一个购买主体下某个状态的归并关系，按关系标识从小到大，最多 limit 条。 */
    public List<BuyerMember> findMembers(long buyerId, MemberStatus status, int limit) {
        return jdbc.query(membersSql(), MEMBER_MAPPER, buyerId, status.name(), limit);
    }

    /** 一组购买主体各有多少家已生效的关联企业。没有的不在结果里。 */
    public Map<Long, Integer> countActiveMembers(Collection<Long> buyerIds) {
        Map<Long, Integer> counts = new LinkedHashMap<>();
        if (buyerIds.isEmpty()) {
            return counts;
        }
        requireWithinLimit(buyerIds);
        jdbc.query(countActiveMembersSql(buyerIds.size()),
                rs -> {
                    counts.put(rs.getLong("buyer_id"), rs.getInt("member_count"));
                }, buyerIds.toArray());
        return counts;
    }

    /** 登记一条归并关系。这家企业已经有没结束的关系，抛 DuplicateKeyException。 */
    public void insertMember(BuyerMember created, LocalDateTime now) {
        jdbc.update("INSERT INTO " + member + " (" + MEMBER_COLUMNS + ", open_marker, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", created.memberId(), created.buyerId(),
                created.enterpriseId(), created.role().name(), created.basis().name(), created.note(),
                created.status().name(), created.registeredBy(), created.registeredAt(), created.reviewedBy(),
                created.reviewedAt(), created.endedBy(), created.endedAt(), created.endReason(),
                created.status().open() ? 1 : null, now);
    }

    /** 把一条关系从 expected 状态改成 next 的样子。状态已经不是 expected 了返回 false。 */
    public boolean updateMember(BuyerMember next, MemberStatus expected, LocalDateTime now) {
        return jdbc.update("UPDATE " + member + " SET status = ?, open_marker = ?, reviewed_by = ?, reviewed_at = ?, "
                + "ended_by = ?, ended_at = ?, end_reason = ?, updated_at = ? WHERE member_id = ? AND status = ?",
                next.status().name(), next.status().open() ? 1 : null, next.reviewedBy(), next.reviewedAt(),
                next.endedBy(), next.endedAt(), next.endReason(), now, next.memberId(), expected.name()) == 1;
    }

    /** 查询用的语句，给执行计划的自检用。 */
    String findBuyerSql() {
        return "SELECT " + BUYER_COLUMNS + " FROM " + buyer + " WHERE buyer_id = ?";
    }

    String findBuyerByPrincipalSql() {
        return "SELECT " + BUYER_COLUMNS + " FROM " + buyer + " WHERE principal_enterprise_id = ?";
    }

    String buyersByIdsSql(int count) {
        return "SELECT " + BUYER_COLUMNS + " FROM " + buyer + " WHERE buyer_id IN (" + marks(count) + ")";
    }

    String activeBuyersSql(KeysetSpec spec, String cursor, int pageSize, List<Object> args) {
        // 指定走 (status, buyer_id) 索引：有效的购买主体占绝大多数时优化器会改成扫主键再筛状态，
        // 那样已归并的购买主体一多，读的行数就跟着变多
        StringBuilder sql = new StringBuilder("SELECT /*+ USE_INDEX(" + buyer + ", idx_buyer_status) */ "
                + BUYER_COLUMNS + " FROM " + buyer + " WHERE status = 'ACTIVE'");
        if (cursor != null && !cursor.isBlank()) {
            sql.append(" AND ").append(spec.predicate());
            args.addAll(KeysetCursor.decode(cursor, Long.class));
        }
        sql.append(" ORDER BY ").append(spec.orderBy()).append(" LIMIT ?");
        args.add(spec.fetchSize(pageSize));
        return sql.toString();
    }

    String countActiveBuyersSql() {
        return "SELECT COUNT(*) FROM " + buyer + " WHERE status = 'ACTIVE'";
    }

    String openMemberOfSql() {
        return "SELECT " + MEMBER_COLUMNS + " FROM " + member + " WHERE enterprise_id = ? AND open_marker = 1";
    }

    String openMembersOfSql(int count) {
        return "SELECT " + MEMBER_COLUMNS + " FROM " + member + " WHERE enterprise_id IN (" + marks(count)
                + ") AND open_marker = 1";
    }

    String countActiveMembersSql(int count) {
        return "SELECT /*+ USE_INDEX(" + member + ", idx_bm_buyer) */ buyer_id, COUNT(*) AS member_count FROM "
                + member + " WHERE buyer_id IN (" + marks(count)
                + ") AND status = 'ACTIVE' GROUP BY buyer_id";
    }

    String membersSql() {
        // 归并关系表很小，不指定的话优化器会选全表扫描；指定走 (buyer_id, status) 索引，读的行数只跟这个购买主体有关
        return "SELECT /*+ USE_INDEX(" + member + ", idx_bm_buyer) */ " + MEMBER_COLUMNS + " FROM " + member
                + " WHERE buyer_id = ? AND status = ? ORDER BY member_id LIMIT ?";
    }

    private static void requireWithinLimit(Collection<Long> ids) {
        if (ids.size() > MAX_IDS) {
            throw new IllegalArgumentException("一次最多取 " + MAX_IDS + " 个");
        }
    }

    private static String marks(int count) {
        return "?, ".repeat(count - 1) + "?";
    }
}
