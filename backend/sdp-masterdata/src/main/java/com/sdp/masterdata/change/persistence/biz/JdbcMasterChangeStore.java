package com.sdp.masterdata.change.persistence.biz;

import com.sdp.common.paging.KeysetCursor;
import com.sdp.common.paging.KeysetPage;
import com.sdp.common.paging.KeysetSpec;
import com.sdp.masterdata.change.MasterChange;
import com.sdp.masterdata.change.MasterChangeObject;
import com.sdp.masterdata.change.MasterChangeStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 主数据变更单（业务库的 master_change）。状态只用带条件的更新来改：条件里写着原状态，改不到行就是别人先动过了。
 */
public final class JdbcMasterChangeStore {

    public static final String DEFAULT_TABLE = "master_change";

    private static final String LIST_COLUMNS = "change_id, change_no, object_type, category_code, target, content, "
            + "op_count, permission_change, status, revision, assessed_at, reason, effective_date, "
            + "recalc_requested, impact_acked, notice_days, submitter_id, submitter_name, submitted_at, reviewer_id, "
            + "reviewer_name, reviewed_at, review_comment, withdrawn_at, activated_at, notice_pending, "
            + "apply_attempts, apply_error, next_attempt_at, created_at, updated_at";
    private static final String COLUMNS = LIST_COLUMNS + ", ops, impact";
    private static final KeysetSpec ORDER = KeysetSpec.descending("change_id");

    private static final RowMapper<MasterChange> FULL = (rs, rowNum) -> map(rs, true);
    private static final RowMapper<MasterChange> LIST = (rs, rowNum) -> map(rs, false);

    private final JdbcTemplate jdbc;
    private final String table;

    public JdbcMasterChangeStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, DEFAULT_TABLE);
    }

    /** 表名可以换，只是为了测试时用临时表，不动正式的表。 */
    public JdbcMasterChangeStore(JdbcTemplate bizJdbcTemplate, String table) {
        this.jdbc = bizJdbcTemplate;
        this.table = ChangeTables.checked(table);
    }

    private static MasterChange map(ResultSet rs, boolean full) throws SQLException {
        return new MasterChange(rs.getLong("change_id"), rs.getString("change_no"),
                MasterChangeObject.valueOf(rs.getString("object_type")), rs.getString("category_code"),
                rs.getString("target"), rs.getString("content"), full ? rs.getString("ops") : null,
                rs.getInt("op_count"), rs.getBoolean("permission_change"),
                MasterChangeStatus.valueOf(rs.getString("status")), rs.getInt("revision"),
                full ? rs.getString("impact") : null, rs.getObject("assessed_at", LocalDateTime.class),
                rs.getString("reason"), rs.getObject("effective_date", LocalDate.class),
                rs.getBoolean("recalc_requested"), rs.getBoolean("impact_acked"),
                rs.getObject("notice_days", Integer.class), rs.getLong("submitter_id"),
                rs.getString("submitter_name"), rs.getObject("submitted_at", LocalDateTime.class),
                rs.getObject("reviewer_id", Long.class), rs.getString("reviewer_name"),
                rs.getObject("reviewed_at", LocalDateTime.class), rs.getString("review_comment"),
                rs.getObject("withdrawn_at", LocalDateTime.class), rs.getObject("activated_at", LocalDateTime.class),
                rs.getInt("notice_pending"), rs.getInt("apply_attempts"), rs.getString("apply_error"),
                rs.getObject("next_attempt_at", LocalDateTime.class), rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("updated_at", LocalDateTime.class));
    }

    /** 以这个前缀（MDC-日期-）开头的单号里最大的一个；这一天还没有单时为空。下一个序号在它后面接着数。 */
    public Optional<String> lastNoWithPrefix(String noPrefix) {
        return Optional.ofNullable(jdbc.queryForObject(lastNoSql(), String.class, noPrefix, noPrefix + "\uffff"));
    }

    /** 建一张草稿。单号撞了唯一键抛 DuplicateKeyException，调用方换一个序号再来。 */
    public void insertDraft(MasterChange draft) {
        jdbc.update("INSERT INTO " + table + " (change_id, change_no, object_type, category_code, target, content, "
                + "ops, op_count, permission_change, status, revision, recalc_requested, impact_acked, submitter_id, "
                + "submitter_name, notice_pending, apply_attempts, created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, 0, ?, ?, 0, 0, ?, ?)", draft.changeId(),
                draft.changeNo(), draft.objectType().name(), draft.categoryCode(), draft.target(), draft.content(),
                draft.ops(), draft.opCount(), draft.permissionChange(), MasterChangeStatus.DRAFT.name(),
                draft.revision(), draft.submitterId(), draft.submitterName(), draft.createdAt(), draft.createdAt());
    }

    public Optional<MasterChange> find(long changeId) {
        return jdbc.query(findSql(), FULL, changeId).stream().findFirst();
    }

    /** 草稿改内容。修订号对不上、不是草稿、不是起草人都改不到。 */
    public boolean updateDraft(MasterChange draft, int expectedRevision, LocalDateTime now) {
        return jdbc.update("UPDATE " + table + " SET object_type = ?, category_code = ?, target = ?, content = ?, "
                + "ops = ?, op_count = ?, permission_change = ?, revision = revision + 1, updated_at = ? "
                + "WHERE change_id = ? AND status = ? AND revision = ? AND submitter_id = ?",
                draft.objectType().name(), draft.categoryCode(), draft.target(), draft.content(), draft.ops(),
                draft.opCount(), draft.permissionChange(), now, draft.changeId(), MasterChangeStatus.DRAFT.name(),
                expectedRevision, draft.submitterId()) == 1;
    }

    /** 放弃草稿：删掉这一行。 */
    public boolean deleteDraft(long changeId, long submitterId) {
        return jdbc.update("DELETE FROM " + table + " WHERE change_id = ? AND status = ? AND submitter_id = ?",
                changeId, MasterChangeStatus.DRAFT.name(), submitterId) == 1;
    }

    /** 草稿 → 影响评估：把评估结果存上。 */
    public boolean assess(long changeId, int expectedRevision, long submitterId, String impact, LocalDateTime now) {
        return jdbc.update("UPDATE " + table + " SET status = ?, impact = ?, assessed_at = ?, updated_at = ? "
                + "WHERE change_id = ? AND status = ? AND revision = ? AND submitter_id = ?",
                MasterChangeStatus.ASSESSING.name(), impact, now, now, changeId, MasterChangeStatus.DRAFT.name(),
                expectedRevision, submitterId) == 1;
    }

    /** 影响评估、已驳回、已撤回 → 草稿。修订号加一：之前的评估不再算数。 */
    public boolean backToDraft(long changeId, MasterChangeStatus from, long submitterId, LocalDateTime now) {
        return jdbc.update("UPDATE " + table + " SET status = ?, revision = revision + 1, updated_at = ? "
                + "WHERE change_id = ? AND status = ? AND submitter_id = ?", MasterChangeStatus.DRAFT.name(), now,
                changeId, from.name(), submitterId) == 1;
    }

    /** 影响评估 → 待复核。 */
    public boolean submit(long changeId, int expectedRevision, long submitterId, String impact, String reason,
            LocalDate effectiveDate, boolean recalcRequested, boolean impactAcked, Integer noticeDays,
            LocalDateTime now) {
        return jdbc.update("UPDATE " + table + " SET status = ?, impact = ?, assessed_at = ?, reason = ?, "
                + "effective_date = ?, recalc_requested = ?, impact_acked = ?, notice_days = ?, submitted_at = ?, "
                + "reviewer_id = NULL, reviewer_name = NULL, reviewed_at = NULL, review_comment = NULL, "
                + "updated_at = ? WHERE change_id = ? AND status = ? AND revision = ? AND submitter_id = ?",
                MasterChangeStatus.IN_REVIEW.name(), impact, now, ChangeTables.limit(reason, 512), effectiveDate,
                recalcRequested, impactAcked, noticeDays, now, now, changeId, MasterChangeStatus.ASSESSING.name(),
                expectedRevision, submitterId) == 1;
    }

    /**
     * 待复核 → 待生效或已驳回。条件里带着“复核人不是提交人”：服务里判过一次，这里再挡一次。
     *
     * @param noticePending 复核通过后要发的通知（0 或 {@link MasterChange#NOTICE_REVIEWED}）；和状态同一条语句写
     */
    public boolean review(long changeId, MasterChangeStatus to, long reviewerId, String reviewerName,
            String comment, int noticePending, LocalDateTime now) {
        return jdbc.update("UPDATE " + table + " SET status = ?, reviewer_id = ?, reviewer_name = ?, "
                + "reviewed_at = ?, review_comment = ?, notice_pending = ?, updated_at = ? "
                + "WHERE change_id = ? AND status = ? AND submitter_id <> ?", to.name(), reviewerId,
                ChangeTables.limit(reviewerName, 64), now, ChangeTables.limit(comment, 512), noticePending, now,
                changeId, MasterChangeStatus.IN_REVIEW.name(), reviewerId) == 1;
    }

    /** 待复核 → 已撤回。只有提交人。 */
    public boolean withdraw(long changeId, long submitterId, LocalDateTime now) {
        return jdbc.update("UPDATE " + table + " SET status = ?, withdrawn_at = ?, updated_at = ? "
                + "WHERE change_id = ? AND status = ? AND submitter_id = ?", MasterChangeStatus.WITHDRAWN.name(), now,
                now, changeId, MasterChangeStatus.IN_REVIEW.name(), submitterId) == 1;
    }

    /**
     * 待生效 → 已生效。要在让主数据生效的那个事务里。
     *
     * @param noticeEffective 生效后有没有要发的通知；有就在待发的通知里加上这一项
     */
    public boolean activate(long changeId, boolean noticeEffective, LocalDateTime now) {
        return jdbc.update("UPDATE " + table + " SET status = ?, activated_at = ?, apply_error = NULL, "
                + "next_attempt_at = NULL, notice_pending = notice_pending + ?, updated_at = ? "
                + "WHERE change_id = ? AND status = ?", MasterChangeStatus.EFFECTIVE.name(), now,
                noticeEffective ? MasterChange.NOTICE_EFFECTIVE : 0, now, changeId,
                MasterChangeStatus.PENDING_EFFECTIVE.name()) == 1;
    }

    /** 到期生效没成：记下原因和下次什么时候再试。状态不变。 */
    public void recordApplyFailure(long changeId, String error, LocalDateTime nextAttemptAt, LocalDateTime now) {
        jdbc.update("UPDATE " + table + " SET apply_attempts = apply_attempts + 1, apply_error = ?, "
                + "next_attempt_at = ?, updated_at = ? WHERE change_id = ? AND status = ?",
                ChangeTables.limit(error, 512), nextAttemptAt, now, changeId,
                MasterChangeStatus.PENDING_EFFECTIVE.name());
    }

    /** 一项通知发完了：从待发的通知里去掉它。别的实例已经去掉了就改不到。 */
    public boolean clearNotice(long changeId, int notice, LocalDateTime now) {
        return jdbc.update("UPDATE " + table + " SET notice_pending = notice_pending - ?, updated_at = ? "
                + "WHERE change_id = ? AND notice_pending IN (?, ?)", notice, now, changeId, notice,
                MasterChange.NOTICE_REVIEWED + MasterChange.NOTICE_EFFECTIVE) == 1;
    }

    /** 到了生效日期、可以试着生效的待生效变更的标识，先提交的在前。 */
    public List<Long> due(LocalDate today, LocalDateTime now, int limit) {
        return jdbc.queryForList(dueSql(limit), Long.class, MasterChangeStatus.PENDING_EFFECTIVE.name(), today, now);
    }

    /** 还有通知没发出去的变更的标识。 */
    public List<Long> withPendingNotice(int limit) {
        return jdbc.queryForList(pendingNoticeSql(limit), Long.class);
    }

    /** 列表，从新到旧；不带操作清单和影响评估。status 为 null 是全部。 */
    public KeysetPage<MasterChange> page(MasterChangeStatus status, String cursor, int pageSize) {
        long before = cursor == null ? Long.MAX_VALUE : (Long) KeysetCursor.decode(cursor, Long.class).get(0);
        int limit = ORDER.fetchSize(pageSize);
        List<MasterChange> rows = status == null ? jdbc.query(pageSql(limit), LIST, before)
                : jdbc.query(pageByStatusSql(limit), LIST, status.name(), before);
        return ORDER.page(rows, pageSize, row -> List.of(row.changeId()));
    }

    String lastNoSql() {
        return "SELECT /*+ USE_INDEX(" + table + ", uk_master_change_no) */ MAX(change_no) FROM " + table
                + " WHERE change_no >= ? AND change_no < ?";
    }

    String findSql() {
        return "SELECT " + COLUMNS + " FROM " + table + " WHERE change_id = ?";
    }

    String dueSql(int limit) {
        return "SELECT /*+ USE_INDEX(" + table + ", idx_master_change_status) */ change_id FROM " + table
                + " WHERE status = ? AND change_id > 0 AND effective_date <= ? "
                + "AND (next_attempt_at IS NULL OR next_attempt_at <= ?) ORDER BY status, change_id LIMIT " + limit;
    }

    String pendingNoticeSql(int limit) {
        return "SELECT /*+ USE_INDEX(" + table + ", idx_master_change_notice) */ change_id FROM " + table
                + " WHERE notice_pending IN (1, 2, 3) AND change_id > 0 ORDER BY notice_pending, change_id LIMIT "
                + limit;
    }

    String pageSql(int limit) {
        // 标识都是正数；带上下界，第一页也是主键上的一段范围
        return "SELECT " + LIST_COLUMNS + " FROM " + table + " WHERE change_id > 0 AND " + ORDER.predicate()
                + " ORDER BY " + ORDER.orderBy() + " LIMIT " + limit;
    }

    String pageByStatusSql(int limit) {
        return "SELECT /*+ USE_INDEX(" + table + ", idx_master_change_status) */ " + LIST_COLUMNS + " FROM " + table
                + " WHERE status = ? AND change_id > 0 AND " + ORDER.predicate() + " ORDER BY status DESC, "
                + ORDER.orderBy() + " LIMIT " + limit;
    }
}
