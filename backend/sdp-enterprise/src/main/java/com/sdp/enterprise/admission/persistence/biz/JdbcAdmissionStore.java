package com.sdp.enterprise.admission.persistence.biz;

import com.sdp.enterprise.EnterpriseSource;
import com.sdp.enterprise.admission.AdmissionApplication;
import com.sdp.enterprise.admission.AdmissionConclusion;
import com.sdp.enterprise.admission.AdmissionStatus;
import com.sdp.enterprise.admission.BusinessForm;
import com.sdp.enterprise.admission.DeclaredCategory;
import com.sdp.enterprise.admission.SupplementItem;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 下游准入申请和它申报的经营大类的读写。
 *
 * <p>单份申请都是按主键或企业标识的唯一键点查、点写；列表两种取法各走一个索引的范围扫描（键集分页，不用 OFFSET）：
 * 按状态取走 idx_da_status_submitted，不分状态取走主键。
 */
public final class JdbcAdmissionStore {

    public static final String DEFAULT_ADMISSION = "downstream_admission";
    public static final String DEFAULT_CATEGORY = "downstream_admission_category";

    /** 一次按申请取经营大类最多取多少份，调用方要多取就分批。 */
    public static final int MAX_IDS = 200;

    static final String COLUMNS = "application_id, enterprise_id, enterprise_name, status, status_version, "
            + "business_form, non_steel_only, region_code, steel_scale_tier, non_steel_scale_tier, source, "
            + "certified_at_submit, submit_seq, submitted_by, submitted_by_name, first_submitted_at, submitted_at, "
            + "conclusion, supplement_items, review_note, reviewed_by, reviewed_at, scope_noticed_at";

    static final RowMapper<AdmissionApplication> MAPPER = (rs, rowNum) -> new AdmissionApplication(
            rs.getLong("application_id"), rs.getLong("enterprise_id"), rs.getString("enterprise_name"),
            AdmissionStatus.valueOf(rs.getString("status")), rs.getLong("status_version"),
            BusinessForm.valueOf(rs.getString("business_form")), rs.getInt("non_steel_only") == 1,
            rs.getString("region_code"), rs.getString("steel_scale_tier"), rs.getString("non_steel_scale_tier"),
            EnterpriseSource.valueOf(rs.getString("source")), rs.getInt("certified_at_submit") == 1,
            rs.getInt("submit_seq"), rs.getLong("submitted_by"), rs.getString("submitted_by_name"),
            rs.getObject("first_submitted_at", LocalDateTime.class),
            rs.getObject("submitted_at", LocalDateTime.class),
            rs.getString("conclusion") == null ? null : AdmissionConclusion.valueOf(rs.getString("conclusion")),
            supplementItems(rs.getString("supplement_items")), rs.getString("review_note"),
            rs.getObject("reviewed_by", Long.class), rs.getObject("reviewed_at", LocalDateTime.class),
            rs.getObject("scope_noticed_at", LocalDateTime.class));

    private final JdbcTemplate jdbc;
    private final String admission;
    private final String category;

    public JdbcAdmissionStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, AdmissionTables.DEFAULT);
    }

    public JdbcAdmissionStore(JdbcTemplate bizJdbcTemplate, AdmissionTables tables) {
        this.jdbc = bizJdbcTemplate;
        this.admission = tables.admission();
        this.category = tables.category();
    }

    public Optional<AdmissionApplication> find(long applicationId) {
        return jdbc.query(findSql(), MAPPER, applicationId).stream().findFirst();
    }

    /** 一家企业的申请；一家企业最多一份。 */
    public Optional<AdmissionApplication> findByEnterprise(long enterpriseId) {
        return jdbc.query(findByEnterpriseSql(), MAPPER, enterpriseId).stream().findFirst();
    }

    /** 新建申请。这家企业已经有申请了，抛 DuplicateKeyException。 */
    public void insert(AdmissionApplication application, LocalDateTime now) {
        jdbc.update("INSERT INTO " + admission + " (" + COLUMNS + ", created_at, updated_at) VALUES "
                + "(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                application.applicationId(), application.enterpriseId(), application.enterpriseName(),
                application.status().name(), application.statusVersion(), application.businessForm().name(),
                application.nonSteelOnly() ? 1 : 0, application.regionCode(), application.steelScaleTier(),
                application.nonSteelScaleTier(), application.source().name(),
                application.certifiedAtSubmit() ? 1 : 0, application.submitSeq(), application.submittedBy(),
                application.submittedByName(), application.firstSubmittedAt(), application.submittedAt(),
                application.conclusion() == null ? null : application.conclusion().name(),
                joined(application.supplementItems()), application.reviewNote(), application.reviewedBy(),
                application.reviewedAt(), application.scopeNoticedAt(), now, now);
    }

    /**
     * 企业重新提交：库里还是 expected 那个状态和版本才更新。申请改成 resubmitted 的内容（状态、提交序号、申报内容、
     * 提交人和时间），上一次审核的结论留着不动，版本号加 1。
     *
     * @return 更新到了没有
     */
    public boolean resubmit(AdmissionApplication expected, AdmissionApplication resubmitted, LocalDateTime now) {
        return jdbc.update("UPDATE " + admission + " SET status = ?, status_version = status_version + 1, "
                + "enterprise_name = ?, business_form = ?, non_steel_only = ?, region_code = ?, steel_scale_tier = ?, "
                + "non_steel_scale_tier = ?, certified_at_submit = ?, submit_seq = ?, submitted_by = ?, "
                + "submitted_by_name = ?, submitted_at = ?, updated_at = ? "
                + "WHERE application_id = ? AND status = ? AND status_version = ?",
                resubmitted.status().name(), resubmitted.enterpriseName(), resubmitted.businessForm().name(),
                resubmitted.nonSteelOnly() ? 1 : 0, resubmitted.regionCode(), resubmitted.steelScaleTier(),
                resubmitted.nonSteelScaleTier(), resubmitted.certifiedAtSubmit() ? 1 : 0, resubmitted.submitSeq(),
                resubmitted.submittedBy(), resubmitted.submittedByName(), resubmitted.submittedAt(), now,
                expected.applicationId(), expected.status().name(), expected.statusVersion()) == 1;
    }

    /**
     * 运营下结论：库里还是 expected 那个状态和版本才更新，版本号加 1。
     *
     * @return 更新到了没有
     */
    public boolean review(AdmissionApplication expected, AdmissionStatus target, AdmissionConclusion conclusion,
            Collection<SupplementItem> supplementItems, String note, long reviewedBy, LocalDateTime now) {
        return jdbc.update("UPDATE " + admission + " SET status = ?, status_version = status_version + 1, "
                + "conclusion = ?, supplement_items = ?, review_note = ?, reviewed_by = ?, reviewed_at = ?, "
                + "updated_at = ? WHERE application_id = ? AND status = ? AND status_version = ?",
                target.name(), conclusion.name(), joined(supplementItems), note, reviewedBy, now, now,
                expected.applicationId(), expected.status().name(), expected.statusVersion()) == 1;
    }

    /**
     * 只换状态（暂缓的放回待审核）：库里还是 expected 那个状态和版本才更新，版本号加 1。上一次的结论留着。
     *
     * @return 更新到了没有
     */
    public boolean changeStatus(AdmissionApplication expected, AdmissionStatus target, LocalDateTime now) {
        return jdbc.update("UPDATE " + admission + " SET status = ?, status_version = status_version + 1, "
                + "updated_at = ? WHERE application_id = ? AND status = ? AND status_version = ?",
                target.name(), now, expected.applicationId(), expected.status().name(),
                expected.statusVersion()) == 1;
    }

    /**
     * 记下“已经通知这家企业可以接入”的时间。状态和版本号不动；申请已经不在 expected 的状态和版本了就不记。
     *
     * @return 记上了没有
     */
    public boolean markScopeNoticed(AdmissionApplication expected, LocalDateTime now) {
        return jdbc.update("UPDATE " + admission + " SET scope_noticed_at = ?, updated_at = ? "
                + "WHERE application_id = ? AND status = ? AND status_version = ?",
                now, now, expected.applicationId(), expected.status().name(), expected.statusVersion()) == 1;
    }

    /** 记企业的来源（邀请流程在企业提交申请以后才确认带动关系时用）。只在申请还没有通过时改。 */
    public boolean updateSource(long enterpriseId, EnterpriseSource source, LocalDateTime now) {
        return jdbc.update("UPDATE " + admission + " SET source = ?, updated_at = ? "
                + "WHERE enterprise_id = ? AND status <> ?",
                source.name(), now, enterpriseId, AdmissionStatus.APPROVED.name()) == 1;
    }

    /** 写入一次提交申报的经营大类。只增不改：每次提交一组新的行。 */
    public void insertCategories(long applicationId, int submitSeq, List<DeclaredCategory> categories,
            LocalDateTime now) {
        List<Object[]> rows = new ArrayList<>();
        for (DeclaredCategory declared : categories) {
            rows.add(new Object[] {applicationId, submitSeq, declared.categoryCode(), declared.main() ? 1 : 0, now});
        }
        jdbc.batchUpdate("INSERT INTO " + category + " (application_id, submit_seq, category_code, is_main, "
                + "created_at) VALUES (?, ?, ?, ?, ?)", rows);
    }

    /** 一份申请某一次提交申报的经营大类，主营的在最前，其余按编码。 */
    public List<DeclaredCategory> categories(long applicationId, int submitSeq) {
        return jdbc.query(categoriesSql(), (rs, rowNum) -> new DeclaredCategory(rs.getString("category_code"),
                rs.getInt("is_main") == 1), applicationId, submitSeq);
    }

    /**
     * 这些申请各自最近一次提交申报的经营大类（主营的在最前，其余按编码），按申请标识归好。
     * 一次最多 {@link #MAX_IDS} 份。
     */
    public Map<Long, List<DeclaredCategory>> latestCategories(Collection<AdmissionApplication> applications) {
        if (applications.isEmpty()) {
            return Map.of();
        }
        if (applications.size() > MAX_IDS) {
            throw new IllegalArgumentException("一次最多取 " + MAX_IDS + " 份申请的经营大类");
        }
        List<Object> args = new ArrayList<>();
        for (AdmissionApplication application : applications) {
            args.add(application.applicationId());
            args.add(application.submitSeq());
        }
        Map<Long, List<DeclaredCategory>> found = new HashMap<>();
        jdbc.query(latestCategoriesSql(applications.size()), rs -> {
            found.computeIfAbsent(rs.getLong("application_id"), id -> new ArrayList<>())
                    .add(new DeclaredCategory(rs.getString("category_code"), rs.getInt("is_main") == 1));
        }, args.toArray());
        return found;
    }

    /**
     * 某个状态的申请，按（最近提交时间，申请标识）从新到旧，最多 limit 份。
     *
     * @param beforeSubmittedAt 从哪里接着取（上一批最后一份的提交时间）；第一批传 null
     * @param beforeId          上一批最后一份的申请标识；第一批不用
     */
    public List<AdmissionApplication> pageByStatus(AdmissionStatus status, LocalDateTime beforeSubmittedAt,
            long beforeId, int limit) {
        if (beforeSubmittedAt == null) {
            return jdbc.query(statusFirstPageSql(), MAPPER, status.name(), limit);
        }
        return jdbc.query(statusNextPageSql(), MAPPER, status.name(), beforeSubmittedAt, beforeId, limit);
    }

    /** 不分状态的申请，按申请标识从大到小，最多 limit 份。第一批 beforeId 传 Long.MAX_VALUE。 */
    public List<AdmissionApplication> pageAll(long beforeId, int limit) {
        return jdbc.query(allPageSql(), MAPPER, beforeId, limit);
    }

    String findSql() {
        return "SELECT " + COLUMNS + " FROM " + admission + " WHERE application_id = ?";
    }

    String findByEnterpriseSql() {
        return "SELECT " + COLUMNS + " FROM " + admission + " WHERE enterprise_id = ?";
    }

    String categoriesSql() {
        return "SELECT category_code, is_main FROM " + category
                + " WHERE application_id = ? AND submit_seq = ? ORDER BY is_main DESC, category_code";
    }

    String latestCategoriesSql(int count) {
        return "SELECT application_id, category_code, is_main FROM " + category
                + " WHERE (application_id, submit_seq) IN (" + "(?, ?), ".repeat(count - 1) + "(?, ?))"
                + " ORDER BY application_id, is_main DESC, category_code";
    }

    String statusFirstPageSql() {
        return "SELECT " + statusIndexHint() + COLUMNS + " FROM " + admission + " WHERE status = ?"
                + " ORDER BY submitted_at DESC, application_id DESC LIMIT ?";
    }

    String statusNextPageSql() {
        return "SELECT " + statusIndexHint() + COLUMNS + " FROM " + admission + " WHERE status = ?"
                + " AND (submitted_at, application_id) < (?, ?)"
                + " ORDER BY submitted_at DESC, application_id DESC LIMIT ?";
    }

    /**
     * 指定走（状态，提交时间，申请标识）索引：索引的顺序就是要的顺序，读到 limit 行就停。
     * 不指定时，某个状态的申请占的比例一高，优化器会改成扫全表再排序。
     */
    private String statusIndexHint() {
        return "/*+ USE_INDEX(" + admission + ", idx_da_status_submitted) */ ";
    }

    /** 写上大于 0：只有“小于”一个条件、给的又是最大值时，优化器把它当成全表扫描。 */
    String allPageSql() {
        return "SELECT " + COLUMNS + " FROM " + admission + " WHERE application_id > 0 AND application_id < ?"
                + " ORDER BY application_id DESC LIMIT ?";
    }

    private static String joined(Collection<SupplementItem> items) {
        if (items == null || items.isEmpty()) {
            return null;
        }
        return items.stream().distinct().sorted().map(SupplementItem::name).collect(Collectors.joining(","));
    }

    private static List<SupplementItem> supplementItems(String joined) {
        if (joined == null || joined.isEmpty()) {
            return List.of();
        }
        return Arrays.stream(joined.split(",")).map(SupplementItem::valueOf).toList();
    }
}
