package com.sdp.enterprise.listing.persistence.biz;

import com.sdp.enterprise.admission.DeclaredCategory;
import com.sdp.enterprise.listing.DelistReason;
import com.sdp.enterprise.listing.Listing;
import com.sdp.enterprise.listing.ListingActor;
import com.sdp.enterprise.listing.ListingChange;
import com.sdp.enterprise.listing.ListingChangeType;
import com.sdp.enterprise.listing.ListingCoverage;
import com.sdp.enterprise.listing.ListingMode;
import com.sdp.enterprise.listing.ListingProfile;
import com.sdp.enterprise.listing.ListingStatus;
import com.sdp.enterprise.listing.ListingTransition;
import com.sdp.enterprise.listing.NonSteelBand;
import com.sdp.enterprise.listing.ProfileState;
import com.sdp.enterprise.listing.ReviewConclusion;
import com.sdp.enterprise.listing.SteelScaleBand;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 上架情况、指定厂家的名单、画像的各个版本、变更记录的存取。四张都不是大表。
 *
 * <p>上架情况的每一次修改都是带条件的更新（状态和版本号还是读到的那个才更新），并发时只有一个成功。
 */
public class JdbcListingStore {

    public static final String DEFAULT_LISTING = "listing";
    public static final String DEFAULT_TARGET = "listing_target";
    public static final String DEFAULT_PROFILE = "listing_profile_version";
    public static final String DEFAULT_CHANGE = "listing_change_log";

    /** 一次按标识取的企业数上限。 */
    public static final int MAX_IDS = 200;

    /** 名单一次写入的上限（和服务里名单的上限一致）。 */
    public static final int MAX_TARGETS = 200;

    static final String COLUMNS = "enterprise_id, status, version, status_changed_at, mode, requested_mode, "
            + "profile_version, pending_profile_version, latest_profile_version, applied_by, applied_at, "
            + "review_conclusion, review_note, reviewed_by, reviewed_at, listed_at, delist_reason, delist_note, "
            + "delisted_at";

    static final RowMapper<Listing> MAPPER = (rs, rowNum) -> new Listing(rs.getLong("enterprise_id"),
            ListingStatus.valueOf(rs.getString("status")), rs.getLong("version"),
            rs.getObject("status_changed_at", LocalDateTime.class), ListingMode.valueOf(rs.getString("mode")),
            rs.getString("requested_mode") == null ? null : ListingMode.valueOf(rs.getString("requested_mode")),
            rs.getInt("profile_version"), rs.getObject("pending_profile_version", Integer.class),
            rs.getInt("latest_profile_version"), rs.getObject("applied_by", Long.class),
            rs.getObject("applied_at", LocalDateTime.class),
            rs.getString("review_conclusion") == null ? null
                    : ReviewConclusion.valueOf(rs.getString("review_conclusion")),
            rs.getString("review_note"), rs.getObject("reviewed_by", Long.class),
            rs.getObject("reviewed_at", LocalDateTime.class), rs.getObject("listed_at", LocalDateTime.class),
            rs.getString("delist_reason") == null ? null : DelistReason.valueOf(rs.getString("delist_reason")),
            rs.getString("delist_note"), rs.getObject("delisted_at", LocalDateTime.class));

    static final String PROFILE_COLUMNS = "enterprise_id, version, state, province_code, city_code, category_codes, "
            + "brand_codes, steel_scale_band, nonsteel_lower_wan, nonsteel_upper_wan, coverage, provides_price, "
            + "confirmed_by, confirmed_by_name, confirmed_at, effective_at";

    static final RowMapper<ListingProfile> PROFILE_MAPPER = (rs, rowNum) -> {
        Integer lower = rs.getObject("nonsteel_lower_wan", Integer.class);
        Integer price = rs.getObject("provides_price", Integer.class);
        return new ListingProfile(rs.getLong("enterprise_id"), rs.getInt("version"),
                ProfileState.valueOf(rs.getString("state")), rs.getString("province_code"),
                rs.getString("city_code"), categories(rs.getString("category_codes")),
                split(rs.getString("brand_codes")),
                rs.getString("steel_scale_band") == null ? null
                        : SteelScaleBand.valueOf(rs.getString("steel_scale_band")),
                lower == null ? null : new NonSteelBand(lower, rs.getObject("nonsteel_upper_wan", Integer.class)),
                ListingCoverage.valueOf(rs.getString("coverage")), price == null ? null : price == 1,
                rs.getLong("confirmed_by"), rs.getString("confirmed_by_name"),
                rs.getObject("confirmed_at", LocalDateTime.class), rs.getObject("effective_at", LocalDateTime.class));
    };

    static final String CHANGE_COLUMNS = "enterprise_id, change_id, change_type, transition, from_status, to_status, "
            + "mode, profile_version, summary, effective_at, actor_type, actor_user_id, actor_name, occurred_at";

    static final RowMapper<ListingChange> CHANGE_MAPPER = (rs, rowNum) -> new ListingChange(
            rs.getLong("enterprise_id"), rs.getLong("change_id"),
            ListingChangeType.valueOf(rs.getString("change_type")),
            rs.getString("transition") == null ? null : ListingTransition.valueOf(rs.getString("transition")),
            ListingStatus.valueOf(rs.getString("from_status")), ListingStatus.valueOf(rs.getString("to_status")),
            ListingMode.valueOf(rs.getString("mode")), rs.getObject("profile_version", Integer.class),
            rs.getString("summary"), rs.getObject("effective_at", LocalDateTime.class),
            ListingActor.valueOf(rs.getString("actor_type")), rs.getObject("actor_user_id", Long.class),
            rs.getString("actor_name"), rs.getObject("occurred_at", LocalDateTime.class));

    private final JdbcTemplate jdbc;
    private final String listing;
    private final String target;
    private final String profile;
    private final String change;

    public JdbcListingStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, ListingTables.DEFAULT);
    }

    public JdbcListingStore(JdbcTemplate bizJdbcTemplate, ListingTables tables) {
        this.jdbc = bizJdbcTemplate;
        this.listing = tables.listing();
        this.target = tables.target();
        this.profile = tables.profile();
        this.change = tables.changeLog();
    }

    // ------------------------------------------------------------ 上架情况

    public Optional<Listing> find(long enterpriseId) {
        return jdbc.query(findSql(), MAPPER, enterpriseId).stream().findFirst();
    }

    /** 一次取多家；没有上架记录的不在结果里。最多 {@link #MAX_IDS} 家。 */
    public List<Listing> findByIds(Collection<Long> enterpriseIds) {
        if (enterpriseIds.isEmpty()) {
            return List.of();
        }
        requireWithinLimit(enterpriseIds.size(), MAX_IDS);
        return jdbc.query("SELECT " + COLUMNS + " FROM " + listing + " WHERE enterprise_id IN ("
                + marks(enterpriseIds.size()) + ")", MAPPER, enterpriseIds.toArray());
    }

    /** 新建上架记录。这家企业已经有了，抛 DuplicateKeyException。 */
    public void insert(Listing created, LocalDateTime now) {
        jdbc.update("INSERT INTO " + listing + " (" + COLUMNS + ", created_at, updated_at) VALUES "
                + "(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                created.enterpriseId(), created.status().name(), created.version(), created.statusChangedAt(),
                created.mode().name(), name(created.requestedMode()), created.profileVersion(),
                created.pendingProfileVersion(), created.latestProfileVersion(), created.appliedBy(),
                created.appliedAt(), name(created.reviewConclusion()), created.reviewNote(), created.reviewedBy(),
                created.reviewedAt(), created.listedAt(), name(created.delistReason()), created.delistNote(),
                created.delistedAt(), now, now);
    }

    /**
     * 把上架记录改成 next 的样子：库里还是 expected 那个状态和版本号才更新。
     *
     * @return 更新到了没有
     */
    public boolean update(Listing expected, Listing next, LocalDateTime now) {
        return jdbc.update("UPDATE " + listing + " SET status = ?, version = ?, status_changed_at = ?, mode = ?, "
                + "requested_mode = ?, profile_version = ?, pending_profile_version = ?, latest_profile_version = ?, "
                + "applied_by = ?, applied_at = ?, review_conclusion = ?, review_note = ?, reviewed_by = ?, "
                + "reviewed_at = ?, listed_at = ?, delist_reason = ?, delist_note = ?, delisted_at = ?, "
                + "updated_at = ? WHERE enterprise_id = ? AND status = ? AND version = ?",
                next.status().name(), next.version(), next.statusChangedAt(), next.mode().name(),
                name(next.requestedMode()), next.profileVersion(), next.pendingProfileVersion(),
                next.latestProfileVersion(), next.appliedBy(), next.appliedAt(), name(next.reviewConclusion()),
                next.reviewNote(), next.reviewedBy(), next.reviewedAt(), next.listedAt(), name(next.delistReason()),
                next.delistNote(), next.delistedAt(), now, expected.enterpriseId(), expected.status().name(),
                expected.version()) == 1;
    }

    /**
     * 某个状态的企业，按（进入这个状态的时间，企业标识）从新到旧，最多 limit 家。
     *
     * @param beforeChangedAt 从哪里接着取（上一批最后一家进入这个状态的时间）；第一批传 null
     * @param beforeId        上一批最后一家的企业标识；第一批不用
     */
    public List<Listing> pageByStatus(ListingStatus status, LocalDateTime beforeChangedAt, long beforeId,
            int limit) {
        if (beforeChangedAt == null) {
            return jdbc.query(statusFirstPageSql(), MAPPER, status.name(), limit);
        }
        return jdbc.query(statusNextPageSql(), MAPPER, status.name(), beforeChangedAt, beforeId, limit);
    }

    /**
     * 某个状态的企业，按（进入这个状态的时间，企业标识）从旧到新，最多 limit 家。给分批处理用（给新的购买主体补匿名编号）。
     *
     * @param afterChangedAt 上一批最后一家进入这个状态的时间；第一批传 null
     * @param afterId        上一批最后一家的企业标识；第一批不用
     */
    public List<Listing> scanByStatus(ListingStatus status, LocalDateTime afterChangedAt, long afterId, int limit) {
        if (afterChangedAt == null) {
            return jdbc.query(statusScanFirstSql(), MAPPER, status.name(), limit);
        }
        return jdbc.query(statusScanNextSql(), MAPPER, status.name(), afterChangedAt, afterId, limit);
    }

    /** 不分状态，按企业标识从大到小，最多 limit 家。第一批 beforeId 传 Long.MAX_VALUE。 */
    public List<Listing> pageAll(long beforeId, int limit) {
        return jdbc.query(allPageSql(), MAPPER, beforeId, limit);
    }

    // ------------------------------------------------------------ 指定厂家的名单

    /** 这家企业现在的名单，按购买主体的标识升序。 */
    public List<Long> targets(long enterpriseId) {
        return jdbc.queryForList(targetsSql(), Long.class, enterpriseId);
    }

    /** 这个购买主体现在在不在这家企业的名单里。 */
    public boolean isTarget(long enterpriseId, long buyerId) {
        return !jdbc.queryForList("SELECT buyer_id FROM " + target
                + " WHERE enterprise_id = ? AND buyer_id = ? AND active = 1", Long.class, enterpriseId, buyerId)
                .isEmpty();
    }

    /**
     * 把名单整份换成 buyerIds（可以是空的）：现有的都标成不在名单里，新名单里的写进来。要在事务里调用。
     * 最多 {@link #MAX_TARGETS} 家。
     */
    public void replaceTargets(long enterpriseId, Collection<Long> buyerIds, LocalDateTime now) {
        requireWithinLimit(buyerIds.size(), MAX_TARGETS);
        jdbc.update("UPDATE " + target + " SET active = 0, updated_at = ? WHERE enterprise_id = ? AND active = 1",
                now, enterpriseId);
        if (buyerIds.isEmpty()) {
            return;
        }
        List<Object> args = new ArrayList<>();
        for (Long buyerId : buyerIds) {
            args.add(enterpriseId);
            args.add(buyerId);
            args.add(now);
            args.add(now);
        }
        jdbc.update("INSERT INTO " + target + " (enterprise_id, buyer_id, active, created_at, updated_at) VALUES "
                + "(?, ?, 1, ?, ?), ".repeat(buyerIds.size() - 1) + "(?, ?, 1, ?, ?)"
                + " ON DUPLICATE KEY UPDATE active = 1, updated_at = VALUES(updated_at)", args.toArray());
    }

    // ------------------------------------------------------------ 画像的各个版本

    public void insertProfile(ListingProfile created, LocalDateTime now) {
        NonSteelBand band = created.nonSteelBand();
        jdbc.update("INSERT INTO " + profile + " (" + PROFILE_COLUMNS + ", created_at, updated_at) VALUES "
                + "(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                created.enterpriseId(), created.version(), created.state().name(), created.provinceCode(),
                created.cityCode(), String.join(",", created.categoryCodes()),
                created.brandCodes().isEmpty() ? null : String.join(",", created.brandCodes()),
                name(created.steelScaleBand()), band == null ? null : band.lowerWan(),
                band == null ? null : band.upperWan(), created.coverage().name(),
                created.providesPrice() == null ? null : (created.providesPrice() ? 1 : 0), created.confirmedBy(),
                created.confirmedByName(), created.confirmedAt(), created.effectiveAt(), now, now);
    }

    public Optional<ListingProfile> findProfile(long enterpriseId, int version) {
        return jdbc.query(findProfileSql(), PROFILE_MAPPER, enterpriseId, version).stream().findFirst();
    }

    /** 一批企业的现行画像和等待审核的画像（别的状态的不取）。最多 {@link #MAX_IDS} 家。 */
    public List<ListingProfile> openProfilesOf(Collection<Long> enterpriseIds) {
        if (enterpriseIds.isEmpty()) {
            return List.of();
        }
        requireWithinLimit(enterpriseIds.size(), MAX_IDS);
        return jdbc.query("SELECT " + PROFILE_COLUMNS + " FROM " + profile + " WHERE enterprise_id IN ("
                + marks(enterpriseIds.size()) + ") AND state IN ('PENDING', 'EFFECTIVE')", PROFILE_MAPPER,
                enterpriseIds.toArray());
    }

    /**
     * 改一版画像的状态：库里还是 expected 那个状态才更新。
     *
     * @param effectiveAt 成为现行画像的时间；不是变成现行时传 null（原来的生效时间留着）
     * @return 更新到了没有
     */
    public boolean changeProfileState(long enterpriseId, int version, ProfileState expected, ProfileState next,
            LocalDateTime effectiveAt, LocalDateTime now) {
        return jdbc.update("UPDATE " + profile + " SET state = ?, effective_at = COALESCE(?, effective_at), "
                + "updated_at = ? WHERE enterprise_id = ? AND version = ? AND state = ?", next.name(), effectiveAt,
                now, enterpriseId, version, expected.name()) == 1;
    }

    // ------------------------------------------------------------ 变更记录

    public void insertChange(ListingChange created) {
        jdbc.update("INSERT INTO " + change + " (" + CHANGE_COLUMNS + ") VALUES "
                + "(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                created.enterpriseId(), created.changeId(), created.type().name(), name(created.transition()),
                created.fromStatus().name(), created.toStatus().name(), created.mode().name(),
                created.profileVersion(), created.summary(), created.effectiveAt(), created.actorType().name(),
                created.actorUserId(), created.actorName(), created.occurredAt());
    }

    /** 一家企业的变更记录，新的在前，最多 limit 条。第一批 beforeChangeId 传 Long.MAX_VALUE。 */
    public List<ListingChange> pageChanges(long enterpriseId, long beforeChangeId, int limit) {
        return jdbc.query(changesSql(), CHANGE_MAPPER, enterpriseId, beforeChangeId, limit);
    }

    /** 一家企业在 afterChangeId 之后的变更记录，旧的在前，最多 limit 条。给补读事件用。 */
    public List<ListingChange> changesAfter(long enterpriseId, long afterChangeId, int limit) {
        return jdbc.query("SELECT " + CHANGE_COLUMNS + " FROM " + change
                + " WHERE enterprise_id = ? AND change_id > ? ORDER BY change_id LIMIT ?", CHANGE_MAPPER,
                enterpriseId, afterChangeId, limit);
    }

    // ------------------------------------------------------------ SQL

    String findSql() {
        return "SELECT " + COLUMNS + " FROM " + listing + " WHERE enterprise_id = ?";
    }

    String statusFirstPageSql() {
        return "SELECT " + statusIndexHint() + COLUMNS + " FROM " + listing + " WHERE status = ?"
                + " ORDER BY status_changed_at DESC, enterprise_id DESC LIMIT ?";
    }

    String statusNextPageSql() {
        return "SELECT " + statusIndexHint() + COLUMNS + " FROM " + listing + " WHERE status = ?"
                + " AND (status_changed_at, enterprise_id) < (?, ?)"
                + " ORDER BY status_changed_at DESC, enterprise_id DESC LIMIT ?";
    }

    String statusScanFirstSql() {
        return "SELECT " + statusIndexHint() + COLUMNS + " FROM " + listing + " WHERE status = ?"
                + " ORDER BY status_changed_at, enterprise_id LIMIT ?";
    }

    String statusScanNextSql() {
        return "SELECT " + statusIndexHint() + COLUMNS + " FROM " + listing + " WHERE status = ?"
                + " AND (status_changed_at, enterprise_id) > (?, ?)"
                + " ORDER BY status_changed_at, enterprise_id LIMIT ?";
    }

    /**
     * 指定走（状态，进入状态的时间，企业标识）索引：索引的顺序就是要的顺序，读到 limit 行就停。
     * 不指定时，某个状态的企业占的比例一高，优化器会改成扫全表再排序。
     */
    private String statusIndexHint() {
        return "/*+ USE_INDEX(" + listing + ", idx_listing_status) */ ";
    }

    /** 写上大于 0：只有“小于”一个条件、给的又是最大值时，优化器把它当成全表扫描。 */
    String allPageSql() {
        return "SELECT " + COLUMNS + " FROM " + listing + " WHERE enterprise_id > 0 AND enterprise_id < ?"
                + " ORDER BY enterprise_id DESC LIMIT ?";
    }

    String targetsSql() {
        return "SELECT buyer_id FROM " + target + " WHERE enterprise_id = ? AND active = 1 ORDER BY buyer_id";
    }

    String findProfileSql() {
        return "SELECT " + PROFILE_COLUMNS + " FROM " + profile + " WHERE enterprise_id = ? AND version = ?";
    }

    String changesSql() {
        return "SELECT " + CHANGE_COLUMNS + " FROM " + change
                + " WHERE enterprise_id = ? AND change_id < ? ORDER BY change_id DESC LIMIT ?";
    }

    // ------------------------------------------------------------ 小工具

    /** 画像里的大类清单：逗号分开，第一个是主营。 */
    static List<DeclaredCategory> categories(String joined) {
        List<DeclaredCategory> categories = new ArrayList<>();
        for (String code : split(joined)) {
            categories.add(new DeclaredCategory(code, categories.isEmpty()));
        }
        return categories;
    }

    static List<String> split(String joined) {
        if (joined == null || joined.isEmpty()) {
            return List.of();
        }
        return List.of(joined.split(","));
    }

    static String marks(int count) {
        return "?, ".repeat(count - 1) + "?";
    }

    static void requireWithinLimit(int size, int limit) {
        if (size > limit) {
            throw new IllegalArgumentException("一次最多 " + limit + " 个，调用方要分批");
        }
    }

    private static String name(Enum<?> value) {
        return value == null ? null : value.name();
    }
}
