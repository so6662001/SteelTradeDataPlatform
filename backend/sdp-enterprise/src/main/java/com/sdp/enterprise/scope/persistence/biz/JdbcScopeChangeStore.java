package com.sdp.enterprise.scope.persistence.biz;

import com.sdp.enterprise.scope.ScopeChange;
import com.sdp.enterprise.scope.ScopeChangeAction;
import com.sdp.enterprise.scope.ScopeChangeActor;
import com.sdp.enterprise.scope.ScopeChangeCategory;
import com.sdp.enterprise.scope.ScopeChangeOrigin;
import com.sdp.enterprise.scope.ScopeChangeRecord;
import com.sdp.enterprise.scope.ScopeChangeStatus;
import com.sdp.enterprise.scope.ScopeChangeType;
import com.sdp.enterprise.scope.ScopeImpact;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 可见范围变更单、涉及的大类、操作记录的存取。都在业务库。
 *
 * <p>变更单的状态只通过 {@link #update} 改：库里还是读到的那个状态和版本号才改。
 * “同一家企业的同一个大类同时只有一张没有办完的变更单”由大类表上的唯一键保证（{@link #insertCategories} 会抛
 * DuplicateKeyException），变更单办完时用 {@link #closeCategories} 放开。
 */
public final class JdbcScopeChangeStore {

    /** 正式的表名。字段 change、category、record 只在集成测试里换成 it_scp_ 开头的临时表。 */
    public static final String DEFAULT_CHANGE = "scope_change";
    public static final String DEFAULT_CATEGORY = "scope_change_category";
    public static final String DEFAULT_RECORD = "scope_change_record";

    /** 一次按标识取最多多少张，调用方要多取就分批。 */
    public static final int MAX_IDS = 200;

    static final String COLUMNS = "change_id, change_no, buyer_id, buyer_name, enterprise_id, enterprise_name, "
            + "qualification_id, change_type, origin, status, status_version, reason, effective_date, "
            + "impact_available, application_id, application_no, submitted_by, submitted_by_name, submitted_at, "
            + "reviewer_id, reviewer_name, reviewed_at, review_note, executed_at";

    static final String CATEGORY_COLUMNS = "change_id, category_code, enterprise_id, steel, product_ids, "
            + "pool_enterprises, export_files, scheduled_tasks, query_plans";

    static final String RECORD_COLUMNS = "record_id, change_id, change_no, buyer_name, enterprise_id, "
            + "enterprise_name, action, to_status, actor, operator_id, operator_name, note, created_at";

    static final RowMapper<ScopeChange> MAPPER = (rs, rowNum) -> new ScopeChange(rs.getLong("change_id"),
            rs.getString("change_no"), rs.getLong("buyer_id"), rs.getString("buyer_name"),
            rs.getLong("enterprise_id"), rs.getString("enterprise_name"), rs.getLong("qualification_id"),
            ScopeChangeType.valueOf(rs.getString("change_type")), ScopeChangeOrigin.valueOf(rs.getString("origin")),
            ScopeChangeStatus.valueOf(rs.getString("status")), rs.getLong("status_version"), rs.getString("reason"),
            rs.getObject("effective_date", LocalDate.class), rs.getInt("impact_available") == 1,
            rs.getObject("application_id", Long.class), rs.getString("application_no"), rs.getLong("submitted_by"),
            rs.getString("submitted_by_name"), rs.getObject("submitted_at", LocalDateTime.class),
            rs.getObject("reviewer_id", Long.class), rs.getString("reviewer_name"),
            rs.getObject("reviewed_at", LocalDateTime.class), rs.getString("review_note"),
            rs.getObject("executed_at", LocalDateTime.class));

    static final RowMapper<ScopeChangeCategory> CATEGORY_MAPPER = (rs, rowNum) -> new ScopeChangeCategory(
            rs.getLong("change_id"), rs.getString("category_code"), rs.getLong("enterprise_id"),
            rs.getInt("steel") == 1, ids(rs.getString("product_ids")),
            new ScopeImpact(rs.getObject("pool_enterprises", Integer.class),
                    rs.getObject("export_files", Integer.class), rs.getObject("scheduled_tasks", Integer.class),
                    rs.getObject("query_plans", Integer.class)));

    static final RowMapper<ScopeChangeRecord> RECORD_MAPPER = (rs, rowNum) -> new ScopeChangeRecord(
            rs.getLong("record_id"), rs.getLong("change_id"), rs.getString("change_no"), rs.getString("buyer_name"),
            rs.getLong("enterprise_id"), rs.getString("enterprise_name"),
            ScopeChangeAction.valueOf(rs.getString("action")), ScopeChangeStatus.valueOf(rs.getString("to_status")),
            ScopeChangeActor.valueOf(rs.getString("actor")), rs.getObject("operator_id", Long.class),
            rs.getString("operator_name"), rs.getString("note"), rs.getObject("created_at", LocalDateTime.class));

    private final JdbcTemplate jdbc;
    private final String change;
    private final String category;
    private final String record;

    public JdbcScopeChangeStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, ScopeTables.DEFAULT);
    }

    public JdbcScopeChangeStore(JdbcTemplate bizJdbcTemplate, ScopeTables tables) {
        this.jdbc = bizJdbcTemplate;
        this.change = tables.change();
        this.category = tables.category();
        this.record = tables.record();
    }

    public Optional<ScopeChange> find(long changeId) {
        return jdbc.query(findSql(), MAPPER, changeId).stream().findFirst();
    }

    /** 这些变更单（一次最多 {@link #MAX_IDS} 张），按变更单标识从大到小。 */
    public List<ScopeChange> findAll(Collection<Long> changeIds) {
        if (changeIds.isEmpty()) {
            return List.of();
        }
        requireWithinLimit(changeIds.size());
        return jdbc.query(findAllSql(changeIds.size()), MAPPER, changeIds.toArray());
    }

    /** 一份“资格变更”的申请对应的变更单。 */
    public Optional<ScopeChange> findByApplication(long applicationId) {
        return jdbc.query(findByApplicationSql(), MAPPER, applicationId).stream().findFirst();
    }

    public void insert(ScopeChange row, LocalDateTime now) {
        jdbc.update("INSERT INTO " + change + " (" + COLUMNS + ", created_at, updated_at) VALUES "
                + "(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                row.changeId(), row.changeNo(), row.buyerId(), row.buyerName(), row.enterpriseId(),
                row.enterpriseName(), row.qualificationId(), row.type().name(), row.origin().name(),
                row.status().name(), row.statusVersion(), row.reason(), row.effectiveDate(),
                row.impactAvailable() ? 1 : 0, row.applicationId(), row.applicationNo(), row.submittedBy(),
                row.submittedByName(), row.submittedAt(), row.reviewerId(), row.reviewerName(), row.reviewedAt(),
                row.reviewNote(), row.executedAt(), now, now);
    }

    /**
     * 把变更单改成 next 的样子：库里还是 expected 那个状态和版本号才改，版本号加 1。能改的只有状态、生效日、复核的结论、
     * 执行的时间；next 里的版本号不用，以库里的加 1 为准。
     *
     * @return 改到了没有
     */
    public boolean update(ScopeChange expected, ScopeChange next, LocalDateTime now) {
        return jdbc.update("UPDATE " + change + " SET status = ?, status_version = status_version + 1, "
                + "effective_date = ?, reviewer_id = ?, reviewer_name = ?, reviewed_at = ?, review_note = ?, "
                + "executed_at = ?, updated_at = ? WHERE change_id = ? AND status = ? AND status_version = ?",
                next.status().name(), next.effectiveDate(), next.reviewerId(), next.reviewerName(),
                next.reviewedAt(), next.reviewNote(), next.executedAt(), now, expected.changeId(),
                expected.status().name(), expected.statusVersion()) == 1;
    }

    /**
     * 写变更单涉及的大类，同时占住“这家企业的这个大类有一张没有办完的变更单”。
     *
     * @throws org.springframework.dao.DuplicateKeyException 其中有大类已经被另一张没有办完的变更单占着
     */
    public void insertCategories(List<ScopeChangeCategory> rows, LocalDateTime now) {
        for (ScopeChangeCategory row : rows) {
            jdbc.update("INSERT INTO " + category + " (" + CATEGORY_COLUMNS + ", open_enterprise_id, created_at, "
                    + "updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    row.changeId(), row.categoryCode(), row.enterpriseId(), row.steel() ? 1 : 0,
                    ids(row.productIds()), row.impact().poolEnterprises(), row.impact().exportFiles(),
                    row.impact().scheduledTasks(), row.impact().queryPlans(), row.enterpriseId(), now, now);
        }
    }

    /** 资格审核通过时把一个大类的自产品名改成核实的。 */
    public void verifyCategory(long changeId, String categoryCode, List<Long> productIds, LocalDateTime now) {
        jdbc.update("UPDATE " + category + " SET product_ids = ?, updated_at = ? WHERE change_id = ? "
                + "AND category_code = ?", ids(productIds), now, changeId, categoryCode);
    }

    /** 资格审核的结论是不登记的大类：从变更单里拿掉（申报过什么在资格申请里留着）。只在业务后台发生。 */
    public void dropCategory(long changeId, String categoryCode) {
        jdbc.update("DELETE FROM " + category + " WHERE change_id = ? AND category_code = ?", changeId,
                categoryCode);
    }

    /** 变更单办完了（已执行、已驳回、已撤回）：放开它占着的大类。 */
    public void closeCategories(long changeId, LocalDateTime now) {
        jdbc.update("UPDATE " + category + " SET open_enterprise_id = NULL, updated_at = ? WHERE change_id = ? "
                + "AND open_enterprise_id IS NOT NULL", now, changeId);
    }

    public List<ScopeChangeCategory> categoriesOf(long changeId) {
        return jdbc.query(categoriesOfSql(1), CATEGORY_MAPPER, changeId);
    }

    /** 这些变更单涉及的大类（一次最多 {@link #MAX_IDS} 张），按变更单标识归好。 */
    public Map<Long, List<ScopeChangeCategory>> categoriesOf(Collection<Long> changeIds) {
        Map<Long, List<ScopeChangeCategory>> found = new LinkedHashMap<>();
        if (changeIds.isEmpty()) {
            return found;
        }
        requireWithinLimit(changeIds.size());
        for (ScopeChangeCategory row : jdbc.query(categoriesOfSql(changeIds.size()), CATEGORY_MAPPER,
                changeIds.toArray())) {
            found.computeIfAbsent(row.changeId(), id -> new ArrayList<>()).add(row);
        }
        return found;
    }

    /** 这些企业（一次最多 {@link #MAX_IDS} 家）现在被没有办完的变更单占着的大类。 */
    public List<OpenCategory> openCategories(Collection<Long> enterpriseIds) {
        if (enterpriseIds.isEmpty()) {
            return List.of();
        }
        requireWithinLimit(enterpriseIds.size());
        return jdbc.query(openCategoriesSql(enterpriseIds.size()),
                (rs, rowNum) -> new OpenCategory(rs.getLong("open_enterprise_id"), rs.getString("category_code"),
                        rs.getLong("change_id")),
                enterpriseIds.toArray());
    }

    /**
     * 变更单的一页，按变更单标识从大到小。
     *
     * @param beforeId 取比它小的；第一页传 Long.MAX_VALUE
     */
    public List<ScopeChange> page(Filter filter, long beforeId, int limit) {
        List<Object> args = new ArrayList<>();
        String sql = pageSql(filter, args);
        args.add(beforeId);
        args.add(limit);
        return jdbc.query(sql, MAPPER, args.toArray());
    }

    /** 一家企业的变更单，新的在前，最多 limit 张。 */
    public List<ScopeChange> listOfEnterprise(long enterpriseId, int limit) {
        return jdbc.query(listOfEnterpriseSql(), MAPPER, enterpriseId, limit);
    }

    /** 待生效、生效日不晚于 day 的变更单，生效日早的在前，最多 limit 张。 */
    public List<ScopeChange> findDue(LocalDate day, int limit) {
        return jdbc.query(dueSql(), MAPPER, ScopeChangeStatus.PENDING_EFFECTIVE.name(), day, limit);
    }

    /** 生效日不早于 since 的已执行的变更单，生效日早的在前，最多 limit 张。 */
    public List<ScopeChange> executedSince(LocalDate since, int limit) {
        return jdbc.query(executedSinceSql(), MAPPER, ScopeChangeStatus.EXECUTED.name(), since, limit);
    }

    /** 还没有办完的变更单各状态有多少张。 */
    public Map<ScopeChangeStatus, Long> countOpen() {
        Map<ScopeChangeStatus, Long> counts = new LinkedHashMap<>();
        jdbc.query(countOpenSql(), rs -> {
            counts.put(ScopeChangeStatus.valueOf(rs.getString("status")), rs.getLong("cnt"));
        });
        return counts;
    }

    public void insertRecord(ScopeChangeRecord row) {
        jdbc.update("INSERT INTO " + record + " (" + RECORD_COLUMNS + ") VALUES "
                + "(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                row.recordId(), row.changeId(), row.changeNo(), row.buyerName(), row.enterpriseId(),
                row.enterpriseName(), row.action().name(), row.toStatus().name(), row.actor().name(),
                row.operatorId(), row.operatorName(), row.note(), row.createdAt());
    }

    /** 一张变更单的操作记录，新的在前，最多 limit 条。 */
    public List<ScopeChangeRecord> recordsOf(long changeId, int limit) {
        return jdbc.query(recordsOfSql(), RECORD_MAPPER, changeId, limit);
    }

    /** 全部操作记录，按记录标识从大到小，最多 limit 条。第一批 beforeId 传 Long.MAX_VALUE。 */
    public List<ScopeChangeRecord> pageRecords(long beforeId, int limit) {
        return jdbc.query(recordsPageSql(), RECORD_MAPPER, beforeId, limit);
    }

    String findSql() {
        return "SELECT " + COLUMNS + " FROM " + change + " WHERE change_id = ?";
    }

    String findAllSql(int count) {
        return "SELECT " + COLUMNS + " FROM " + change + " WHERE change_id IN (" + marks(count)
                + ") ORDER BY change_id DESC";
    }

    String findByApplicationSql() {
        return "SELECT " + COLUMNS + " FROM " + change + " WHERE application_id = ?";
    }

    String categoriesOfSql(int count) {
        return "SELECT " + CATEGORY_COLUMNS + " FROM " + category + " WHERE change_id IN (" + marks(count)
                + ") ORDER BY change_id, category_code";
    }

    /** 指定走唯一键：表小的时候优化器按代价算宁可扫全表。 */
    String openCategoriesSql(int count) {
        return "SELECT /*+ USE_INDEX(" + category + ", uk_scc_open) */ open_enterprise_id, category_code, change_id "
                + "FROM " + category + " WHERE open_enterprise_id IN (" + marks(count) + ")";
    }

    /**
     * 给了状态走（状态，变更单标识）索引，索引的顺序就是要的顺序；没给走主键，写上大于 0 是因为只有“小于”一个条件、
     * 给的又是最大值时，优化器把它当成全表扫描。类型和名称是在读到的行上再筛的。
     */
    String pageSql(Filter filter, List<Object> args) {
        StringBuilder sql = new StringBuilder("SELECT ");
        if (filter.status() != null) {
            sql.append("/*+ USE_INDEX(").append(change).append(", idx_sc_status_id) */ ");
        }
        sql.append(COLUMNS).append(" FROM ").append(change).append(" WHERE ");
        if (filter.status() != null) {
            sql.append("status = ? AND ");
            args.add(filter.status().name());
        } else {
            sql.append("change_id > 0 AND ");
        }
        if (filter.type() != null) {
            sql.append("change_type = ? AND ");
            args.add(filter.type().name());
        }
        if (filter.keyword() != null) {
            sql.append("(buyer_name LIKE ? ESCAPE '\\\\' OR enterprise_name LIKE ? ESCAPE '\\\\') AND ");
            String like = "%" + filter.keyword().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
            args.add(like);
            args.add(like);
        }
        return sql.append("change_id < ? ORDER BY change_id DESC LIMIT ?").toString();
    }

    String listOfEnterpriseSql() {
        return "SELECT /*+ USE_INDEX(" + change + ", idx_sc_enterprise) */ " + COLUMNS + " FROM " + change
                + " WHERE enterprise_id = ? ORDER BY change_id DESC LIMIT ?";
    }

    String dueSql() {
        return "SELECT " + effectiveIndexHint() + COLUMNS + " FROM " + change
                + " WHERE status = ? AND effective_date <= ? ORDER BY effective_date, change_id LIMIT ?";
    }

    String executedSinceSql() {
        return "SELECT " + effectiveIndexHint() + COLUMNS + " FROM " + change
                + " WHERE status = ? AND effective_date >= ? ORDER BY effective_date, change_id LIMIT ?";
    }

    String countOpenSql() {
        return "SELECT /*+ USE_INDEX(" + change + ", idx_sc_status_id) */ status, COUNT(*) AS cnt FROM " + change
                + " WHERE status IN ('PENDING_QUALIFICATION', 'PENDING_REVIEW', 'PENDING_EFFECTIVE') GROUP BY status";
    }

    String recordsOfSql() {
        return "SELECT /*+ USE_INDEX(" + record + ", idx_scr_change) */ " + RECORD_COLUMNS + " FROM " + record
                + " WHERE change_id = ? ORDER BY record_id DESC LIMIT ?";
    }

    String recordsPageSql() {
        return "SELECT " + RECORD_COLUMNS + " FROM " + record + " WHERE record_id > 0 AND record_id < ?"
                + " ORDER BY record_id DESC LIMIT ?";
    }

    /** 指定走（状态，生效日，变更单标识）索引：表小的时候优化器按代价算宁可扫全表。 */
    private String effectiveIndexHint() {
        return "/*+ USE_INDEX(" + change + ", idx_sc_status_effective) */ ";
    }

    private static void requireWithinLimit(int count) {
        if (count > MAX_IDS) {
            throw new IllegalArgumentException("一次最多取 " + MAX_IDS + " 个");
        }
    }

    static String marks(int count) {
        return String.join(", ", java.util.Collections.nCopies(count, "?"));
    }

    static String ids(Collection<Long> ids) {
        return ids == null ? "" : ids.stream().map(String::valueOf).collect(Collectors.joining(","));
    }

    static List<Long> ids(String joined) {
        if (joined == null || joined.isEmpty()) {
            return List.of();
        }
        return Arrays.stream(joined.split(",")).map(Long::valueOf).toList();
    }

    /**
     * 列表的筛选条件，哪一项不限就传 null。
     *
     * @param keyword 购买主体或企业名称里含这几个字
     */
    public record Filter(ScopeChangeType type, ScopeChangeStatus status, String keyword) {

        public static final Filter NONE = new Filter(null, null, null);
    }

    /** 一家企业的一个大类现在被哪张没有办完的变更单占着。 */
    public record OpenCategory(long enterpriseId, String categoryCode, long changeId) {
    }
}
