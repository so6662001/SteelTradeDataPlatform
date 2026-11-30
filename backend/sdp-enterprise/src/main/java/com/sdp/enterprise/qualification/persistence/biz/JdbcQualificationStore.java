package com.sdp.enterprise.qualification.persistence.biz;

import com.sdp.enterprise.qualification.MillQualification;
import com.sdp.enterprise.qualification.MillQualification.RevokeProposal;
import com.sdp.enterprise.qualification.QualificationActor;
import com.sdp.enterprise.qualification.QualificationStatus;
import com.sdp.enterprise.qualification.RecordStep;
import com.sdp.enterprise.qualification.RegisteredCategory;
import com.sdp.enterprise.qualification.ReviewRecord;
import com.sdp.enterprise.qualification.ReviewResult;
import com.sdp.enterprise.qualification.SuspendReason;
import java.time.LocalDate;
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
 * 厂家资格、登记的资格大类、审核与变更记录的读写。
 *
 * <p>单份资格按主键或企业标识的唯一键点查、点写；列表都走索引的范围扫描，键集分页，不用 OFFSET。
 * 状态只通过 {@link #update} 带条件地改：库里还是读到时的状态和版本号才改得动。
 */
public final class JdbcQualificationStore {

    public static final String DEFAULT_QUALIFICATION = "mill_qualification";
    public static final String DEFAULT_CATEGORY = "qualification_category";
    public static final String DEFAULT_REVIEW = "qualification_review";

    /** 一次按企业或按资格取最多多少份，调用方要多取就分批。 */
    public static final int MAX_IDS = 200;

    static final String COLUMNS = "qualification_id, enterprise_id, enterprise_name, status, status_version, "
            + "has_steel, has_non_steel, valid_from, valid_to, reason_code, status_note, affiliates, "
            + "current_application_id, reminded_days, revoke_proposed_by, revoke_proposed_name, "
            + "revoke_proposed_at, revoke_reason_code, revoke_basis, status_changed_at, created_at";

    static final String CATEGORY_COLUMNS = "qualification_id, enterprise_id, category_code, steel, product_ids, "
            + "status, valid_from, valid_to, source_application_id";

    static final String REVIEW_COLUMNS = "record_id, qualification_id, application_id, enterprise_id, "
            + "enterprise_name, step, renewal, result, from_status, to_status, actor, operator_id, operator_name, "
            + "reason_code, basis, created_at";

    private static final String CATEGORY_ACTIVE = "ACTIVE";
    private static final String CATEGORY_REMOVED = "REMOVED";

    static final RowMapper<MillQualification> MAPPER = (rs, rowNum) -> new MillQualification(
            rs.getLong("qualification_id"), rs.getLong("enterprise_id"), rs.getString("enterprise_name"),
            QualificationStatus.valueOf(rs.getString("status")), rs.getLong("status_version"),
            rs.getInt("has_steel") == 1, rs.getInt("has_non_steel") == 1,
            rs.getObject("valid_from", LocalDate.class), rs.getObject("valid_to", LocalDate.class),
            rs.getString("reason_code") == null ? null : SuspendReason.valueOf(rs.getString("reason_code")),
            rs.getString("status_note"), QualificationColumns.lines(rs.getString("affiliates")),
            rs.getLong("current_application_id"), rs.getObject("reminded_days", Integer.class),
            rs.getObject("revoke_proposed_by") == null ? null
                    : new RevokeProposal(rs.getLong("revoke_proposed_by"), rs.getString("revoke_proposed_name"),
                            rs.getObject("revoke_proposed_at", LocalDateTime.class),
                            SuspendReason.valueOf(rs.getString("revoke_reason_code")), rs.getString("revoke_basis")),
            rs.getObject("status_changed_at", LocalDateTime.class), rs.getObject("created_at", LocalDateTime.class));

    static final RowMapper<RegisteredCategory> CATEGORY_MAPPER = (rs, rowNum) -> new RegisteredCategory(
            rs.getLong("qualification_id"), rs.getLong("enterprise_id"), rs.getString("category_code"),
            rs.getInt("steel") == 1, QualificationColumns.ids(rs.getString("product_ids")),
            CATEGORY_ACTIVE.equals(rs.getString("status")), rs.getObject("valid_from", LocalDate.class),
            rs.getObject("valid_to", LocalDate.class), rs.getLong("source_application_id"));

    static final RowMapper<ReviewRecord> REVIEW_MAPPER = (rs, rowNum) -> new ReviewRecord(rs.getLong("record_id"),
            rs.getLong("qualification_id"), rs.getObject("application_id", Long.class), rs.getLong("enterprise_id"),
            rs.getString("enterprise_name"), RecordStep.valueOf(rs.getString("step")), rs.getInt("renewal") == 1,
            rs.getString("result") == null ? null : ReviewResult.valueOf(rs.getString("result")),
            rs.getString("from_status") == null ? null : QualificationStatus.valueOf(rs.getString("from_status")),
            QualificationStatus.valueOf(rs.getString("to_status")), QualificationActor.valueOf(rs.getString("actor")),
            rs.getObject("operator_id", Long.class), rs.getString("operator_name"),
            rs.getString("reason_code") == null ? null : SuspendReason.valueOf(rs.getString("reason_code")),
            rs.getString("basis"), rs.getObject("created_at", LocalDateTime.class));

    private final JdbcTemplate jdbc;
    private final String qualification;
    private final String category;
    private final String review;

    public JdbcQualificationStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, QualificationTables.DEFAULT);
    }

    public JdbcQualificationStore(JdbcTemplate bizJdbcTemplate, QualificationTables tables) {
        this.jdbc = bizJdbcTemplate;
        this.qualification = tables.qualification();
        this.category = tables.category();
        this.review = tables.review();
    }

    public Optional<MillQualification> find(long qualificationId) {
        return jdbc.query(findSql(), MAPPER, qualificationId).stream().findFirst();
    }

    /** 一家企业的资格；一家企业最多一份。 */
    public Optional<MillQualification> findByEnterprise(long enterpriseId) {
        return jdbc.query(findByEnterpriseSql(), MAPPER, enterpriseId).stream().findFirst();
    }

    /** 这些企业的资格（一次最多 {@link #MAX_IDS} 家）。没有申请过的企业不在结果里。 */
    public List<MillQualification> findByEnterprises(Collection<Long> enterpriseIds) {
        if (enterpriseIds.isEmpty()) {
            return List.of();
        }
        requireWithinLimit(enterpriseIds.size());
        return jdbc.query(findByEnterprisesSql(enterpriseIds.size()), MAPPER, enterpriseIds.toArray());
    }

    /** 新建资格。这家企业已经有了，抛 DuplicateKeyException。 */
    public void insert(MillQualification row, LocalDateTime now) {
        RevokeProposal proposal = row.revokeProposal();
        jdbc.update("INSERT INTO " + qualification + " (" + COLUMNS + ", updated_at) VALUES "
                + "(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                row.qualificationId(), row.enterpriseId(), row.enterpriseName(), row.status().name(),
                row.statusVersion(), row.hasSteel() ? 1 : 0, row.hasNonSteel() ? 1 : 0, row.validFrom(),
                row.validTo(), row.reasonCode() == null ? null : row.reasonCode().name(), row.statusNote(),
                QualificationColumns.lines(row.affiliates()), row.currentApplicationId(), row.remindedDays(),
                proposal == null ? null : proposal.proposedBy(), proposal == null ? null : proposal.proposedByName(),
                proposal == null ? null : proposal.proposedAt(),
                proposal == null ? null : proposal.reason().name(), proposal == null ? null : proposal.basis(),
                row.statusChangedAt(), now, now);
    }

    /**
     * 把资格改成 next 的样子：库里还是 expected 那个状态和版本号才改，版本号加 1。
     * 状态变更、延续有效期、换成新的申请都走这里；next 里的版本号不用，以库里的加 1 为准。
     *
     * @return 改到了没有
     */
    public boolean update(MillQualification expected, MillQualification next, LocalDateTime now) {
        RevokeProposal proposal = next.revokeProposal();
        return jdbc.update("UPDATE " + qualification + " SET enterprise_name = ?, status = ?, "
                + "status_version = status_version + 1, has_steel = ?, has_non_steel = ?, valid_from = ?, "
                + "valid_to = ?, reason_code = ?, status_note = ?, affiliates = ?, current_application_id = ?, "
                + "reminded_days = ?, revoke_proposed_by = ?, revoke_proposed_name = ?, revoke_proposed_at = ?, "
                + "revoke_reason_code = ?, revoke_basis = ?, status_changed_at = ?, updated_at = ? "
                + "WHERE qualification_id = ? AND status = ? AND status_version = ?",
                next.enterpriseName(), next.status().name(), next.hasSteel() ? 1 : 0, next.hasNonSteel() ? 1 : 0,
                next.validFrom(), next.validTo(), next.reasonCode() == null ? null : next.reasonCode().name(),
                next.statusNote(), QualificationColumns.lines(next.affiliates()), next.currentApplicationId(),
                next.remindedDays(), proposal == null ? null : proposal.proposedBy(),
                proposal == null ? null : proposal.proposedByName(), proposal == null ? null : proposal.proposedAt(),
                proposal == null ? null : proposal.reason().name(), proposal == null ? null : proposal.basis(),
                next.statusChangedAt(), now, expected.qualificationId(),
                expected.status().name(), expected.statusVersion()) == 1;
    }

    /**
     * 记下“这一档的即将到期提醒发过了”。只在资格还是已通过、有效期没有变、这一档还没有记过时才记，版本号不动。
     *
     * @return 记上了没有（没记上说明别的实例已经发过，或者资格刚变了）
     */
    public boolean markReminded(MillQualification expected, int days, LocalDateTime now) {
        return jdbc.update("UPDATE " + qualification + " SET reminded_days = ?, updated_at = ? "
                + "WHERE qualification_id = ? AND status = ? AND valid_to = ? "
                + "AND (reminded_days IS NULL OR reminded_days > ?)",
                days, now, expected.qualificationId(), QualificationStatus.APPROVED.name(), expected.validTo(),
                days) == 1;
    }

    /** 某个状态的资格，按资格标识从大到小，最多 limit 份。第一批 beforeId 传 Long.MAX_VALUE。 */
    public List<MillQualification> pageByStatus(QualificationStatus status, long beforeId, int limit) {
        return jdbc.query(statusPageSql(), MAPPER, status.name(), beforeId, limit);
    }

    /** 取得过资格的（有效期起不为空），不分状态，按资格标识从大到小，最多 limit 份。 */
    public List<MillQualification> pageGranted(long beforeId, int limit) {
        return jdbc.query(grantedPageSql(), MAPPER, beforeId, limit);
    }

    /**
     * 已通过、有效期至不晚于 until 的资格，按（有效期至，资格标识）从早到晚，最多 limit 份。
     *
     * @param afterValidTo 从哪里接着取（上一批最后一份的有效期至）；第一批传 null
     * @param afterId      上一批最后一份的资格标识；第一批不用
     */
    public List<MillQualification> pageExpiring(LocalDate until, LocalDate afterValidTo, long afterId, int limit) {
        if (afterValidTo == null) {
            return jdbc.query(expiringFirstPageSql(), MAPPER, QualificationStatus.APPROVED.name(), until, limit);
        }
        return jdbc.query(expiringNextPageSql(), MAPPER, QualificationStatus.APPROVED.name(), until, afterValidTo,
                afterId, limit);
    }

    /** 已通过、有效期至早于 day（已经过了有效期）的资格，最早到期的在前，最多 limit 份。到期任务用。 */
    public List<MillQualification> findOverdue(LocalDate day, int limit) {
        return jdbc.query(overdueSql(), MAPPER, QualificationStatus.APPROVED.name(), day, limit);
    }

    /**
     * 已通过、有效期至在 [from, until] 里、还没有发过 days 这一档（或更近的一档）提醒的资格，最多 limit 份。到期任务用。
     */
    public List<MillQualification> findToRemind(LocalDate from, LocalDate until, int days, int limit) {
        return jdbc.query(toRemindSql(), MAPPER, QualificationStatus.APPROVED.name(), from, until, days, limit);
    }

    /** 各状态各有多少份资格，再按“有没有钢材、有没有非钢材”分开。 */
    public List<StatusCount> countByStatus() {
        return jdbc.query(countByStatusSql(), (rs, rowNum) -> new StatusCount(
                QualificationStatus.valueOf(rs.getString("status")), rs.getInt("has_steel") == 1,
                rs.getInt("has_non_steel") == 1, rs.getLong("cnt")));
    }

    /** 已通过、有效期至不晚于 until 的资格有多少份。 */
    public long countExpiring(LocalDate until) {
        Long count = jdbc.queryForObject(countExpiringSql(), Long.class, QualificationStatus.APPROVED.name(), until);
        return count == null ? 0 : count;
    }

    /** 一份资格登记的资格大类（移除了的也在），按编码。 */
    public List<RegisteredCategory> categoriesOf(long qualificationId) {
        return jdbc.query(categoriesOfSql(), CATEGORY_MAPPER, qualificationId);
    }

    /** 这些资格登记的资格大类（一次最多 {@link #MAX_IDS} 份），按资格标识归好。 */
    public Map<Long, List<RegisteredCategory>> categoriesOf(Collection<Long> qualificationIds) {
        Map<Long, List<RegisteredCategory>> found = new LinkedHashMap<>();
        if (qualificationIds.isEmpty()) {
            return found;
        }
        requireWithinLimit(qualificationIds.size());
        for (RegisteredCategory row : jdbc.query(categoriesOfManySql(qualificationIds.size()), CATEGORY_MAPPER,
                qualificationIds.toArray())) {
            found.computeIfAbsent(row.qualificationId(), id -> new ArrayList<>()).add(row);
        }
        return found;
    }

    /** 登记一个资格大类；已经有这一行就改成新的内容（重新登记、延续有效期）。 */
    public void registerCategory(RegisteredCategory row, LocalDateTime now) {
        jdbc.update("INSERT INTO " + category + " (" + CATEGORY_COLUMNS + ", created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE steel = VALUES(steel), "
                + "product_ids = VALUES(product_ids), status = VALUES(status), valid_from = VALUES(valid_from), "
                + "valid_to = VALUES(valid_to), "
                + "source_application_id = VALUES(source_application_id), updated_at = VALUES(updated_at)",
                row.qualificationId(), row.enterpriseId(), row.categoryCode(), row.steel() ? 1 : 0,
                QualificationColumns.ids(row.productIds()), CATEGORY_ACTIVE, row.validFrom(), row.validTo(),
                row.sourceApplicationId(), now, now);
    }

    /** 把一份资格下某个还登记着的大类标成“已移除”。 */
    public void removeCategory(long qualificationId, String categoryCode, long sourceApplicationId,
            LocalDateTime now) {
        jdbc.update("UPDATE " + category + " SET status = ?, source_application_id = ?, updated_at = ? "
                + "WHERE qualification_id = ? AND category_code = ? AND status = ?",
                CATEGORY_REMOVED, sourceApplicationId, now, qualificationId, categoryCode, CATEGORY_ACTIVE);
    }

    public void insertRecord(ReviewRecord record) {
        jdbc.update("INSERT INTO " + review + " (" + REVIEW_COLUMNS + ") VALUES "
                + "(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                record.recordId(), record.qualificationId(), record.applicationId(), record.enterpriseId(),
                record.enterpriseName(), record.step().name(), record.renewal() ? 1 : 0,
                record.result() == null ? null : record.result().name(),
                record.fromStatus() == null ? null : record.fromStatus().name(), record.toStatus().name(),
                record.actor().name(), record.operatorId(), record.operatorName(),
                record.reasonCode() == null ? null : record.reasonCode().name(), record.basis(), record.createdAt());
    }

    /** 一份资格的审核与变更记录，新的在前，最多 limit 条。 */
    public List<ReviewRecord> recordsOf(long qualificationId, int limit) {
        return jdbc.query(recordsOfSql(), REVIEW_MAPPER, qualificationId, limit);
    }

    /** 全部资格的审核与变更记录，按记录标识从大到小，最多 limit 条。第一批 beforeId 传 Long.MAX_VALUE。 */
    public List<ReviewRecord> pageRecords(long beforeId, int limit) {
        return jdbc.query(recordsPageSql(), REVIEW_MAPPER, beforeId, limit);
    }

    String findSql() {
        return "SELECT " + COLUMNS + " FROM " + qualification + " WHERE qualification_id = ?";
    }

    String findByEnterpriseSql() {
        return "SELECT " + COLUMNS + " FROM " + qualification + " WHERE enterprise_id = ?";
    }

    String findByEnterprisesSql(int count) {
        return "SELECT " + COLUMNS + " FROM " + qualification + " WHERE enterprise_id IN ("
                + QualificationColumns.marks(count) + ")";
    }

    /** 指定走（状态，资格标识）索引：索引的顺序就是要的顺序，读到 limit 行就停。 */
    String statusPageSql() {
        return "SELECT /*+ USE_INDEX(" + qualification + ", idx_mq_status_id) */ " + COLUMNS + " FROM "
                + qualification + " WHERE status = ? AND qualification_id < ?"
                + " ORDER BY qualification_id DESC LIMIT ?";
    }

    /** 写上大于 0：只有“小于”一个条件、给的又是最大值时，优化器把它当成全表扫描。 */
    String grantedPageSql() {
        return "SELECT " + COLUMNS + " FROM " + qualification + " WHERE qualification_id > 0 AND qualification_id < ?"
                + " AND valid_from IS NOT NULL ORDER BY qualification_id DESC LIMIT ?";
    }

    String expiringFirstPageSql() {
        return "SELECT " + validIndexHint() + COLUMNS + " FROM " + qualification
                + " WHERE status = ? AND valid_to <= ? ORDER BY valid_to, qualification_id LIMIT ?";
    }

    String expiringNextPageSql() {
        return "SELECT " + validIndexHint() + COLUMNS + " FROM " + qualification
                + " WHERE status = ? AND valid_to <= ? AND (valid_to, qualification_id) > (?, ?)"
                + " ORDER BY valid_to, qualification_id LIMIT ?";
    }

    String overdueSql() {
        return "SELECT " + validIndexHint() + COLUMNS + " FROM " + qualification
                + " WHERE status = ? AND valid_to < ? ORDER BY valid_to, qualification_id LIMIT ?";
    }

    String toRemindSql() {
        return "SELECT " + validIndexHint() + COLUMNS + " FROM " + qualification
                + " WHERE status = ? AND valid_to >= ? AND valid_to <= ?"
                + " AND (reminded_days IS NULL OR reminded_days > ?) ORDER BY valid_to, qualification_id LIMIT ?";
    }

    String countByStatusSql() {
        return "SELECT /*+ USE_INDEX(" + qualification + ", idx_mq_status_id) */ status, has_steel, has_non_steel, "
                + "COUNT(*) AS cnt FROM " + qualification + " WHERE status IN ('PENDING_FIRST', 'SUPPLEMENT', "
                + "'PENDING_SECOND', 'REJECTED', 'APPROVED', 'SUSPENDED', 'EXPIRED', 'REVOKED') "
                + "GROUP BY status, has_steel, has_non_steel";
    }

    String countExpiringSql() {
        return "SELECT " + validIndexHint() + "COUNT(*) FROM " + qualification
                + " WHERE status = ? AND valid_to <= ?";
    }

    /** 指定走（状态，有效期至，资格标识）索引：表小的时候优化器按代价算宁可扫全表。 */
    private String validIndexHint() {
        return "/*+ USE_INDEX(" + qualification + ", idx_mq_status_valid) */ ";
    }

    String categoriesOfSql() {
        return "SELECT " + CATEGORY_COLUMNS + " FROM " + category
                + " WHERE qualification_id = ? ORDER BY category_code";
    }

    String categoriesOfManySql(int count) {
        return "SELECT " + CATEGORY_COLUMNS + " FROM " + category + " WHERE qualification_id IN ("
                + QualificationColumns.marks(count) + ") ORDER BY qualification_id, category_code";
    }

    String recordsOfSql() {
        return "SELECT /*+ USE_INDEX(" + review + ", idx_qr_qualification) */ " + REVIEW_COLUMNS + " FROM " + review
                + " WHERE qualification_id = ? ORDER BY record_id DESC LIMIT ?";
    }

    String recordsPageSql() {
        return "SELECT " + REVIEW_COLUMNS + " FROM " + review + " WHERE record_id > 0 AND record_id < ?"
                + " ORDER BY record_id DESC LIMIT ?";
    }

    private static void requireWithinLimit(int count) {
        if (count > MAX_IDS) {
            throw new IllegalArgumentException("一次最多取 " + MAX_IDS + " 份");
        }
    }

    /** 某个状态下、某种“有没有钢材、有没有非钢材”的资格有多少份。 */
    public record StatusCount(QualificationStatus status, boolean hasSteel, boolean hasNonSteel, long count) {
    }
}
