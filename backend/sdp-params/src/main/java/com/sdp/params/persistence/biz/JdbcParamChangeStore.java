package com.sdp.params.persistence.biz;

import com.sdp.common.paging.KeysetCursor;
import com.sdp.common.paging.KeysetPage;
import com.sdp.common.params.event.ParamNotice;
import com.sdp.common.paging.KeysetSpec;
import com.sdp.common.params.ChangeDirection;
import com.sdp.params.Actor;
import com.sdp.params.EffectiveMode;
import com.sdp.params.ParamCancelRequest;
import com.sdp.params.ParamCancelStatus;
import com.sdp.params.ParamChange;
import com.sdp.params.ParamChangeStatus;
import com.sdp.params.ParamChangeStore;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 变更单存在业务库的 param_change 表里。
 *
 * <p>改状态的语句都带着原状态的条件，谁先改到算谁的；“提交人不能复核自己提交的变更”写在复核、驳回两条语句的条件里
 * （submitter_id &lt;&gt; ?），“申请撤销的人不能复核自己的撤销申请”写在复核撤销、驳回撤销两条语句的条件里
 * （cancel_applicant_id &lt;&gt; ?），服务层的判断被绕过也改不动。
 * 在途的变更在 in_flight_key 上有值（变更类型:对象键），这一列有唯一索引，所以同一个对象同时只能有一条在途的变更；
 * 离开在途状态时把它清成 NULL。撤销待复核仍是在途，在途键不动。
 *
 * <p>“一起改”的变更单是两行或三行（pair_id 相同），各占各的在途键：提交是一条语句写几行，复核、驳回、撤回、
 * 申请撤销、复核撤销、驳回撤销是一条语句按 pair_id 改几行，所以几行要么一起动、要么都不动。
 * 几行的申请编号是同一个：change_no_holder 只有主的一行（和单项变更）是 1，随行的各行是 NULL，
 * 唯一索引建在（申请编号，change_no_holder）上，不管 NULL，所以一个编号只被一张变更单占着。
 *
 * <p>语句里用到同一行别的列的值的赋值（公告作废的标记看 announce_started_at，撤回人取申请撤销的人）都写在最前面，
 * 而且被引用的列在同一条语句里不改：不管数据库按改之前还是改之后的值算，结果都一样。
 */
public final class JdbcParamChangeStore implements ParamChangeStore {

    public static final String DEFAULT_TABLE = "param_change";

    private static final String COLUMNS = "change_id, change_no, param_type, object_key, object_name, before_value, "
            + "after_value, before_label, after_label, direction, reason, effective_mode, effective_at, "
            + "announce_days, review_required, status, version_no, submitter_id, submitter_account, submitter_name, "
            + "submitted_at, reviewer_id, reviewer_account, reviewer_name, reviewed_at, review_comment, "
            + "withdrawn_by_id, withdrawn_by_account, withdrawn_by_name, withdrawn_at, withdraw_reason, "
            + "activated_at, superseded_at, superseded_by, pair_id, announce_off_reason, announce_at, "
            + "announce_started_at, announced_at, cancel_status, cancel_applicant_id, cancel_applicant_account, "
            + "cancel_applicant_name, cancel_applied_at, cancel_reason, cancel_reviewer_id, cancel_reviewer_account, "
            + "cancel_reviewer_name, cancel_reviewed_at, cancel_review_comment, impact";

    private static final String INSERT_COLUMNS = "change_id, change_no, change_no_holder, param_type, object_key, "
            + "object_name, before_value, after_value, before_label, after_label, direction, reason, effective_mode, "
            + "effective_at, announce_days, announce_off_reason, announce_at, review_required, status, in_flight_key, "
            + "submitter_id, submitter_account, submitter_name, submitted_at, created_at, updated_at, notice_pending, "
            + "pair_id, impact";
    private static final String INSERT_ROW = "(" + "?, ".repeat(28) + "?)";

    /** 记在 notice_pending 上的那几种通知。 */
    private static final Object[] MARKER_KINDS = Arrays.stream(ParamNotice.Kind.values())
            .filter(ParamNotice.Kind::marker).map(Enum::name).toArray();
    /**
     * 离开在途、变更不生效了（生效前撤销成了）时怎么处置公告：已经开始发了的记上“公告作废”的通知，并把公告记成发过；
     * 还没开始发的标记清空，排着的公告不再发，也不通知下游。
     */
    private static final String VOID_ANNOUNCEMENT = "notice_pending = CASE WHEN announce_started_at IS NOT NULL "
            + "THEN 'ANNOUNCE_VOID' ELSE NULL END, announced_at = COALESCE(announced_at, announce_started_at), ";
    private static final String REQUEST_CANCEL_SET = "status = 'CANCEL_REVIEW', cancel_status = 'APPLIED', "
            + "cancel_applicant_id = ?, cancel_applicant_account = ?, cancel_applicant_name = ?, "
            + "cancel_applied_at = ?, cancel_reason = ?, cancel_reviewer_id = NULL, cancel_reviewer_account = NULL, "
            + "cancel_reviewer_name = NULL, cancel_reviewed_at = NULL, cancel_review_comment = NULL, "
            + "cancel_notified_at = NULL, updated_at = ? ";
    private static final String APPROVE_CANCEL_SET = VOID_ANNOUNCEMENT
            + "withdrawn_by_id = cancel_applicant_id, withdrawn_by_account = cancel_applicant_account, "
            + "withdrawn_by_name = cancel_applicant_name, withdraw_reason = cancel_reason, withdrawn_at = ?, "
            + "status = 'WITHDRAWN', in_flight_key = NULL, cancel_status = 'APPROVED', cancel_reviewer_id = ?, "
            + "cancel_reviewer_account = ?, cancel_reviewer_name = ?, cancel_reviewed_at = ?, "
            + "cancel_review_comment = ?, updated_at = ? ";
    private static final String REJECT_CANCEL_SET = "status = 'PENDING_EFFECTIVE', cancel_status = 'REJECTED', "
            + "cancel_reviewer_id = ?, cancel_reviewer_account = ?, cancel_reviewer_name = ?, "
            + "cancel_reviewed_at = ?, cancel_review_comment = ?, updated_at = ? ";

    private static final KeysetSpec NEWEST_FIRST = KeysetSpec.descending("change_id");
    private static final RowMapper<ParamChange> MAPPER = JdbcParamChangeStore::map;

    private final JdbcTemplate jdbcTemplate;
    private final String table;
    private final String insertHead;
    private final String findSql;
    private final String findInFlightSql;
    private final String findInFlightOfTypeSql;
    private final String countByNoSql;
    private final String approveSql;
    private final String rejectSql;
    private final String withdrawSql;
    private final String cancelSql;
    private final String requestCancelSql;
    private final String approveCancelSql;
    private final String rejectCancelSql;
    private final String activateSql;
    private final String activateInCancelReviewSql;
    private final String supersedeSql;
    private final String findDueSql;
    private final String versionsSql;
    private final String findNoticePendingSql;
    private final String findCancelNoticePendingSql;
    private final String noticePendingSql;
    private final String cancelNoticePendingSql;
    private final String startAnnouncementSql;
    private final String clearNoticeSql;
    private final String clearAnnouncementSql;
    private final String markCancelNotifiedSql;
    private final String findPairSql;
    private final String approvePairSql;
    private final String rejectPairSql;
    private final String withdrawPairSql;
    private final String requestCancelPairSql;
    private final String approveCancelPairSql;
    private final String rejectCancelPairSql;

    public JdbcParamChangeStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, DEFAULT_TABLE);
    }

    /** 表名可以换，只是为了测试时用临时表，不动正式的表。 */
    JdbcParamChangeStore(JdbcTemplate bizJdbcTemplate, String table) {
        if (!table.matches("[a-z][a-z0-9_]*")) {
            throw new IllegalArgumentException("表名不合法");
        }
        this.jdbcTemplate = bizJdbcTemplate;
        this.table = table;
        this.insertHead = "INSERT INTO " + table + " (" + INSERT_COLUMNS + ") VALUES ";
        this.findSql = "SELECT " + COLUMNS + " FROM " + table + " WHERE change_id = ?";
        this.findInFlightSql = "SELECT " + COLUMNS + " FROM " + table + " WHERE in_flight_key = ?";
        this.findInFlightOfTypeSql = "SELECT " + COLUMNS + " FROM " + table
                + " WHERE in_flight_key >= ? AND in_flight_key < ? ORDER BY in_flight_key LIMIT 1000";
        // 只数占着编号的行：一起改的变更单随行的各行和主的一行同一个编号，不重复数
        this.countByNoSql = "SELECT COUNT(*) FROM " + table
                + " WHERE change_no >= ? AND change_no < ? AND change_no_holder = 1";
        this.approveSql = "UPDATE " + table + " SET status = 'PENDING_EFFECTIVE', reviewer_id = ?, "
                + "reviewer_account = ?, reviewer_name = ?, reviewed_at = ?, review_comment = ?, effective_at = ?, "
                + "notice_pending = ?, updated_at = ? "
                + "WHERE change_id = ? AND status = 'IN_REVIEW' AND submitter_id <> ?";
        this.rejectSql = "UPDATE " + table + " SET status = 'REJECTED', in_flight_key = NULL, notice_pending = NULL, "
                + "reviewer_id = ?, "
                + "reviewer_account = ?, reviewer_name = ?, reviewed_at = ?, review_comment = ?, updated_at = ? "
                + "WHERE change_id = ? AND status = 'IN_REVIEW' AND submitter_id <> ?";
        this.withdrawSql = "UPDATE " + table + " SET status = 'WITHDRAWN', in_flight_key = NULL, "
                + "notice_pending = NULL, withdrawn_by_id = ?, withdrawn_by_account = ?, withdrawn_by_name = ?, withdrawn_at = ?, "
                + "updated_at = ? WHERE change_id = ? AND status = 'IN_REVIEW' AND submitter_id = ?";
        this.cancelSql = "UPDATE " + table + " SET " + VOID_ANNOUNCEMENT + "status = 'WITHDRAWN', "
                + "in_flight_key = NULL, withdrawn_by_id = ?, withdrawn_by_account = ?, withdrawn_by_name = ?, "
                + "withdrawn_at = ?, withdraw_reason = ?, updated_at = ? "
                + "WHERE change_id = ? AND status = 'PENDING_EFFECTIVE'";
        this.requestCancelSql = "UPDATE " + table + " SET " + REQUEST_CANCEL_SET
                + "WHERE change_id = ? AND status = 'PENDING_EFFECTIVE'";
        this.approveCancelSql = "UPDATE " + table + " SET " + APPROVE_CANCEL_SET
                + "WHERE change_id = ? AND status = 'CANCEL_REVIEW' AND cancel_applicant_id <> ?";
        this.rejectCancelSql = "UPDATE " + table + " SET " + REJECT_CANCEL_SET
                + "WHERE change_id = ? AND status = 'CANCEL_REVIEW' AND cancel_applicant_id <> ?";
        // 生效以后要发的通知有就写上，没有就不动原来的标记（到了发出日还没发完的公告照旧补发）
        this.activateSql = "UPDATE " + table + " SET status = 'EFFECTIVE', in_flight_key = NULL, activated_at = ?, "
                + "version_no = ?, notice_pending = COALESCE(?, notice_pending), updated_at = ? "
                + "WHERE change_id = ? AND status = 'PENDING_EFFECTIVE' AND effective_at <= ?";
        this.activateInCancelReviewSql = "UPDATE " + table + " SET status = 'EFFECTIVE', in_flight_key = NULL, "
                + "activated_at = ?, version_no = ?, notice_pending = COALESCE(?, notice_pending), "
                + "cancel_status = 'CLOSED', cancel_reviewed_at = ?, cancel_review_comment = ?, updated_at = ? "
                + "WHERE change_id = ? AND status = 'CANCEL_REVIEW' AND effective_at <= ?";
        // 指明走（变更类型，对象键，标识）的索引：只碰这个对象自己的行。不指明的话，这张表经过 V270 至 V272
        // （加列、换申请编号的唯一索引）以后，在性能自检的数据上优化器改走（状态，标识，类型）的索引，
        // 把全部“已生效”的行（每个对象一行）读一遍再筛，对象越多读得越多
        this.supersedeSql = "UPDATE /*+ USE_INDEX(" + table + ", idx_param_change_object) */ " + table
                + " SET status = 'SUPERSEDED', superseded_at = ?, superseded_by = ?, "
                + "updated_at = ? WHERE param_type = ? AND object_key = ? AND status = 'EFFECTIVE' AND change_id <> ?";
        this.findDueSql = "SELECT " + COLUMNS + " FROM " + table
                + " WHERE status IN ('PENDING_EFFECTIVE', 'CANCEL_REVIEW') AND effective_at <= ? "
                + "ORDER BY effective_at, change_id LIMIT ?";
        // 带标记的就那么几行。条件写成“等于某一种通知”而不是“不为空”：前者在（标记，标识）的索引上是几段很短的范围，
        // 后者优化器可能把整个索引（绝大多数是 NULL）扫一遍。生效前公告要到了发出日才算该发
        this.findNoticePendingSql = "SELECT " + COLUMNS + ", notice_pending FROM " + table
                + " WHERE notice_pending IN (" + "?, ".repeat(MARKER_KINDS.length - 1) + "?) "
                + "AND (notice_pending <> 'ANNOUNCEMENT' OR announce_at IS NULL OR announce_at <= ?) "
                + "ORDER BY notice_pending, change_id LIMIT ?";
        // 撤销待复核的同一时间就那么几行，走状态的索引。一起改的变更单只通知一次，看主的一行
        this.findCancelNoticePendingSql = "SELECT " + COLUMNS + " FROM " + table
                + " WHERE status = 'CANCEL_REVIEW' AND cancel_notified_at IS NULL "
                + "AND (pair_id IS NULL OR pair_id = change_id) ORDER BY change_id LIMIT ?";
        this.noticePendingSql = "SELECT notice_pending FROM " + table + " WHERE change_id = ?";
        this.cancelNoticePendingSql = "SELECT COUNT(*) FROM " + table
                + " WHERE change_id = ? AND status = 'CANCEL_REVIEW' AND cancel_notified_at IS NULL";
        this.startAnnouncementSql = "UPDATE " + table + " SET announce_started_at = ?, updated_at = ? "
                + "WHERE change_id = ? AND notice_pending = 'ANNOUNCEMENT' AND announce_started_at IS NULL";
        this.clearNoticeSql = "UPDATE " + table + " SET notice_pending = NULL, updated_at = ? "
                + "WHERE change_id = ? AND notice_pending = ?";
        this.clearAnnouncementSql = "UPDATE " + table + " SET notice_pending = NULL, announced_at = ?, "
                + "updated_at = ? WHERE change_id = ? AND notice_pending = 'ANNOUNCEMENT'";
        this.markCancelNotifiedSql = "UPDATE " + table + " SET cancel_notified_at = ?, updated_at = ? "
                + "WHERE change_id = ? AND status = 'CANCEL_REVIEW' AND cancel_notified_at IS NULL "
                + "AND cancel_applied_at = ?";
        this.versionsSql = "SELECT " + COLUMNS + " FROM " + table
                + " WHERE param_type = ? AND object_key = ? AND status IN ('EFFECTIVE', 'SUPERSEDED') "
                + "ORDER BY change_id DESC LIMIT 500";

        this.findPairSql = "SELECT " + COLUMNS + " FROM " + table + " WHERE pair_id = ? ORDER BY change_id LIMIT 10";
        // 待发的通知只记在主的一条上（change_id 等于 pair_id 的那一行）
        this.approvePairSql = "UPDATE " + table + " SET status = 'PENDING_EFFECTIVE', reviewer_id = ?, "
                + "reviewer_account = ?, reviewer_name = ?, reviewed_at = ?, review_comment = ?, effective_at = ?, "
                + "notice_pending = CASE WHEN change_id = pair_id THEN ? ELSE NULL END, updated_at = ? "
                + "WHERE pair_id = ? AND status = 'IN_REVIEW' AND submitter_id <> ?";
        this.rejectPairSql = "UPDATE " + table + " SET status = 'REJECTED', in_flight_key = NULL, "
                + "notice_pending = NULL, reviewer_id = ?, reviewer_account = ?, reviewer_name = ?, reviewed_at = ?, "
                + "review_comment = ?, updated_at = ? "
                + "WHERE pair_id = ? AND status = 'IN_REVIEW' AND submitter_id <> ?";
        this.withdrawPairSql = "UPDATE " + table + " SET status = 'WITHDRAWN', in_flight_key = NULL, "
                + "notice_pending = NULL, withdrawn_by_id = ?, withdrawn_by_account = ?, withdrawn_by_name = ?, "
                + "withdrawn_at = ?, updated_at = ? WHERE pair_id = ? AND status = 'IN_REVIEW' AND submitter_id = ?";
        this.requestCancelPairSql = "UPDATE " + table + " SET " + REQUEST_CANCEL_SET
                + "WHERE pair_id = ? AND status = 'PENDING_EFFECTIVE'";
        // 公告开没开始发只记在主的一行上，所以“公告作废”的通知也只落在主的一行
        this.approveCancelPairSql = "UPDATE " + table + " SET " + APPROVE_CANCEL_SET
                + "WHERE pair_id = ? AND status = 'CANCEL_REVIEW' AND cancel_applicant_id <> ?";
        this.rejectCancelPairSql = "UPDATE " + table + " SET " + REJECT_CANCEL_SET
                + "WHERE pair_id = ? AND status = 'CANCEL_REVIEW' AND cancel_applicant_id <> ?";
    }

    @Override
    public void insert(ParamChange change, ParamNotice.Kind notice) {
        List<Object> args = new ArrayList<>();
        addRow(args, change, true, notice);
        insertRows(1, args);
    }

    private void insertRows(int rows, List<Object> args) {
        try {
            jdbcTemplate.update(insertHead + INSERT_ROW + (", " + INSERT_ROW).repeat(rows - 1), args.toArray());
        } catch (DuplicateKeyException e) {
            String message = String.valueOf(e.getMostSpecificCause().getMessage());
            if (message.contains("uk_param_change_no")) {
                throw new ChangeNoConflictException(e);
            }
            if (message.contains("uk_param_change_in_flight")) {
                throw new InFlightConflictException(e);
            }
            throw e;
        }
    }

    private static void addRow(List<Object> args, ParamChange change, boolean holdsNumber, ParamNotice.Kind notice) {
        LocalDateTime now = change.submittedAt();
        args.addAll(Arrays.asList(change.changeId(), change.changeNo(), holdsNumber ? 1 : null, change.paramType(),
                change.objectKey(), change.objectName(), change.beforeValue(), change.afterValue(),
                change.beforeLabel(), change.afterLabel(), change.direction().name(), change.reason(),
                change.effectiveMode().name(), change.effectiveAt(), change.announceDays(),
                change.announceOffReason(), change.announceAt(), change.reviewRequired() ? 1 : 0,
                change.status().name(), ParamChange.inFlightKey(change.paramType(), change.objectKey()),
                change.submitter().id(), change.submitter().account(), change.submitter().name(),
                change.submittedAt(), now, now, notice == null ? null : notice.name(), change.pairId(),
                change.impact()));
    }

    @Override
    public Optional<ParamChange> find(long changeId) {
        return jdbcTemplate.query(findSql, MAPPER, changeId).stream().findFirst();
    }

    @Override
    public Optional<ParamChange> findInFlight(String paramType, String objectKey) {
        return jdbcTemplate.query(findInFlightSql, MAPPER, ParamChange.inFlightKey(paramType, objectKey)).stream()
                .findFirst();
    }

    @Override
    public List<ParamChange> findInFlightOfType(String paramType) {
        // 在途键是“变更类型:对象键”，按前缀取就是一段范围；';' 是紧挨在 ':' 后面的字符
        return jdbcTemplate.query(findInFlightOfTypeSql, MAPPER, paramType + ":", paramType + ";");
    }

    @Override
    public int countByNoPrefix(String prefix) {
        // 前缀匹配写成范围，走申请编号上的唯一索引；'~' 排在编号里会出现的字符（数字、字母、横线）后面
        Integer count = jdbcTemplate.queryForObject(countByNoSql, Integer.class, prefix, prefix + "~");
        return count == null ? 0 : count;
    }

    @Override
    public boolean approve(long changeId, Actor reviewer, LocalDateTime at, String comment,
            LocalDateTime effectiveAt, ParamNotice.Kind notice) {
        return jdbcTemplate.update(approveSql, reviewer.id(), reviewer.account(), reviewer.name(), at, comment,
                effectiveAt, notice == null ? null : notice.name(), at, changeId, reviewer.id()) == 1;
    }

    @Override
    public boolean reject(long changeId, Actor reviewer, LocalDateTime at, String comment) {
        return jdbcTemplate.update(rejectSql, reviewer.id(), reviewer.account(), reviewer.name(), at, comment, at,
                changeId, reviewer.id()) == 1;
    }

    @Override
    public boolean withdraw(long changeId, Actor submitter, LocalDateTime at) {
        return jdbcTemplate.update(withdrawSql, submitter.id(), submitter.account(), submitter.name(), at, at,
                changeId, submitter.id()) == 1;
    }

    @Override
    public boolean cancel(long changeId, Actor by, LocalDateTime at, String reason) {
        return jdbcTemplate.update(cancelSql, by.id(), by.account(), by.name(), at, reason, at, changeId) == 1;
    }

    @Override
    public boolean requestCancel(long changeId, Actor applicant, LocalDateTime at, String reason) {
        return jdbcTemplate.update(requestCancelSql, applicant.id(), applicant.account(), applicant.name(), at,
                reason, at, changeId) == 1;
    }

    @Override
    public boolean approveCancel(long changeId, Actor reviewer, LocalDateTime at, String comment) {
        return jdbcTemplate.update(approveCancelSql, at, reviewer.id(), reviewer.account(), reviewer.name(), at,
                comment, at, changeId, reviewer.id()) == 1;
    }

    @Override
    public boolean rejectCancel(long changeId, Actor reviewer, LocalDateTime at, String comment) {
        return jdbcTemplate.update(rejectCancelSql, reviewer.id(), reviewer.account(), reviewer.name(), at,
                comment, at, changeId, reviewer.id()) == 1;
    }

    @Override
    public boolean activate(long changeId, ParamChangeStatus from, LocalDateTime now, int versionNo,
            ParamNotice.Kind notice) {
        String marker = notice == null ? null : notice.name();
        if (from == ParamChangeStatus.PENDING_EFFECTIVE) {
            return jdbcTemplate.update(activateSql, now, versionNo, marker, now, changeId, now) == 1;
        }
        if (from == ParamChangeStatus.CANCEL_REVIEW) {
            return jdbcTemplate.update(activateInCancelReviewSql, now, versionNo, marker, now,
                    ParamCancelStatus.CLOSED_NOTE, now, changeId, now) == 1;
        }
        throw new IllegalArgumentException("只有待生效、撤销待复核的变更能生效");
    }

    @Override
    public int supersede(String paramType, String objectKey, long byChangeId, LocalDateTime at) {
        return jdbcTemplate.update(supersedeSql, at, byChangeId, at, paramType, objectKey, byChangeId);
    }

    @Override
    public List<ParamChange> findDue(LocalDateTime now, int limit) {
        return jdbcTemplate.query(findDueSql, MAPPER, now, limit);
    }

    @Override
    public List<PendingNotice> findNoticePending(LocalDateTime now, int limit) {
        List<PendingNotice> pending = new ArrayList<>(jdbcTemplate.query(findNoticePendingSql,
                (rs, rowNum) -> new PendingNotice(map(rs, rowNum),
                        ParamNotice.Kind.valueOf(rs.getString("notice_pending"))),
                findNoticePendingArgs(now, limit)));
        for (ParamChange change : jdbcTemplate.query(findCancelNoticePendingSql, MAPPER, limit)) {
            pending.add(new PendingNotice(change, ParamNotice.Kind.CANCEL_REVIEW_PENDING));
        }
        return pending;
    }

    @Override
    public Optional<ParamNotice.Kind> noticePending(long changeId) {
        return jdbcTemplate.query(noticePendingSql, (rs, rowNum) -> Optional.ofNullable(rs.getString(1)), changeId)
                .stream().flatMap(Optional::stream).map(ParamNotice.Kind::valueOf).findFirst();
    }

    @Override
    public boolean cancelNoticePending(long changeId) {
        Integer count = jdbcTemplate.queryForObject(cancelNoticePendingSql, Integer.class, changeId);
        return count != null && count > 0;
    }

    @Override
    public boolean startAnnouncement(long changeId, LocalDateTime at) {
        return jdbcTemplate.update(startAnnouncementSql, at, at, changeId) == 1;
    }

    @Override
    public boolean clearNotice(long changeId, ParamNotice.Kind kind, LocalDateTime at) {
        if (!kind.marker()) {
            throw new IllegalArgumentException(kind + " 不记在标记上");
        }
        if (kind == ParamNotice.Kind.ANNOUNCEMENT) {
            return jdbcTemplate.update(clearAnnouncementSql, at, at, changeId) == 1;
        }
        return jdbcTemplate.update(clearNoticeSql, at, changeId, kind.name()) == 1;
    }

    @Override
    public boolean markCancelNotified(long changeId, LocalDateTime appliedAt, LocalDateTime at) {
        return jdbcTemplate.update(markCancelNotifiedSql, at, at, changeId, appliedAt) == 1;
    }

    @Override
    public KeysetPage<ParamChange> list(Filter filter, String cursor, int pageSize) {
        if (filter.paramTypes().isEmpty()) {
            return new KeysetPage<>(List.of(), null);
        }
        // 没有游标就是从最新的一条开始：上界取最大值，语句和有游标时是同一条
        Object before = cursor == null ? Long.MAX_VALUE : KeysetCursor.decode(cursor, Long.class).get(0);
        int fetch = NEWEST_FIRST.fetchSize(pageSize);
        List<StatusCase> cases = filter.statusCases();
        List<ParamChange> rows = new ArrayList<>();
        // 一种情形一条语句，各取够一页，合起来按标识从新到旧再截一页：每条语句还是原来那种走一个索引、取到够数就停的样子
        for (StatusCase statusCase : cases) {
            List<Object> args = new ArrayList<>();
            String sql = listSql(filter, statusCase, args);
            args.add(before);
            args.add(fetch);
            rows.addAll(jdbcTemplate.query(sql, MAPPER, args.toArray()));
        }
        if (cases.size() > 1) {
            rows.sort(Comparator.comparing(ParamChange::changeId).reversed());
            if (rows.size() > fetch) {
                rows = new ArrayList<>(rows.subList(0, fetch));
            }
        }
        return NEWEST_FIRST.page(rows, pageSize, row -> List.of(row.changeId()));
    }

    @Override
    public List<ParamChange> versions(String paramType, String objectKey) {
        return jdbcTemplate.query(versionsSql, MAPPER, paramType, objectKey);
    }

    @Override
    public void insertPair(ParamChange lead, List<ParamChange> companions, ParamNotice.Kind notice) {
        ParamChangeStore.requirePair(lead, companions);
        List<Object> args = new ArrayList<>();
        addRow(args, lead, true, notice);
        for (ParamChange companion : companions) {
            addRow(args, companion, false, null);
        }
        insertRows(1 + companions.size(), args);
    }

    @Override
    public List<ParamChange> findPair(long pairId) {
        List<ParamChange> members = new ArrayList<>(jdbcTemplate.query(findPairSql, MAPPER, pairId));
        // 主的一条在前，其余按变更标识（排序是稳定的）
        members.sort((a, b) -> Boolean.compare(b.pairLead(), a.pairLead()));
        return members;
    }

    @Override
    public int approvePair(long pairId, Actor reviewer, LocalDateTime at, String comment,
            LocalDateTime effectiveAt, ParamNotice.Kind notice) {
        return jdbcTemplate.update(approvePairSql, reviewer.id(), reviewer.account(), reviewer.name(), at, comment,
                effectiveAt, notice == null ? null : notice.name(), at, pairId, reviewer.id());
    }

    @Override
    public int rejectPair(long pairId, Actor reviewer, LocalDateTime at, String comment) {
        return jdbcTemplate.update(rejectPairSql, reviewer.id(), reviewer.account(), reviewer.name(), at, comment,
                at, pairId, reviewer.id());
    }

    @Override
    public int withdrawPair(long pairId, Actor submitter, LocalDateTime at) {
        return jdbcTemplate.update(withdrawPairSql, submitter.id(), submitter.account(), submitter.name(), at, at,
                pairId, submitter.id());
    }

    @Override
    public int requestCancelPair(long pairId, Actor applicant, LocalDateTime at, String reason) {
        return jdbcTemplate.update(requestCancelPairSql, applicant.id(), applicant.account(), applicant.name(), at,
                reason, at, pairId);
    }

    @Override
    public int approveCancelPair(long pairId, Actor reviewer, LocalDateTime at, String comment) {
        return jdbcTemplate.update(approveCancelPairSql, at, reviewer.id(), reviewer.account(), reviewer.name(), at,
                comment, at, pairId, reviewer.id());
    }

    @Override
    public int rejectCancelPair(long pairId, Actor reviewer, LocalDateTime at, String comment) {
        return jdbcTemplate.update(rejectCancelPairSql, reviewer.id(), reviewer.account(), reviewer.name(), at,
                comment, at, pairId, reviewer.id());
    }

    /**
     * 列表里一种情形的语句。条件按筛选项拼，值都走参数；args 里放进筛选条件的值，后面还要接游标和行数两个参数。
     * 带对象的走（变更类型，对象键，标识）的索引，带状态的走（状态，标识，变更类型）的索引，
     * 带提交人的走（提交人，标识，变更类型）的索引：后两个索引把变更类型带在末尾，类型的条件在索引上就能判，
     * 行数限制才推得下去。都不带的顺着主键从新到旧扫到够一页为止。
     */
    String listSql(Filter filter, StatusCase statusCase, List<Object> args) {
        StringBuilder where = new StringBuilder("param_type IN (");
        where.append("?, ".repeat(filter.paramTypes().size() - 1)).append("?)");
        args.addAll(filter.paramTypes().stream().sorted().toList());
        if (filter.objectKey() != null) {
            where.append(" AND object_key = ?");
            args.add(filter.objectKey());
        }
        if (statusCase.status() != null) {
            where.append(" AND status = ?");
            args.add(statusCase.status().name());
        }
        if (filter.submitterId() != null) {
            where.append(" AND submitter_id = ?");
            args.add(filter.submitterId());
        }
        if (statusCase.notSubmitterId() != null) {
            where.append(" AND submitter_id <> ?");
            args.add(statusCase.notSubmitterId());
        }
        if (statusCase.notCancelApplicantId() != null) {
            where.append(" AND cancel_applicant_id <> ?");
            args.add(statusCase.notCancelApplicantId());
        }
        where.append(" AND ").append(NEWEST_FIRST.predicate());
        return "SELECT " + COLUMNS + " FROM " + table + " WHERE " + where + " ORDER BY " + NEWEST_FIRST.orderBy()
                + " LIMIT ?";
    }

    /** 给执行计划的自检用。 */
    String findInFlightSql() {
        return findInFlightSql;
    }

    String findInFlightOfTypeSql() {
        return findInFlightOfTypeSql;
    }

    String findNoticePendingSql() {
        return findNoticePendingSql;
    }

    /** 上面那条语句的参数：记在标记上的每一种通知的名字，然后是现在的时刻、行数。 */
    Object[] findNoticePendingArgs(LocalDateTime now, int limit) {
        Object[] args = Arrays.copyOf(MARKER_KINDS, MARKER_KINDS.length + 2);
        args[MARKER_KINDS.length] = now;
        args[MARKER_KINDS.length + 1] = limit;
        return args;
    }

    String findCancelNoticePendingSql() {
        return findCancelNoticePendingSql;
    }

    String findDueSql() {
        return findDueSql;
    }

    String supersedeSql() {
        return supersedeSql;
    }

    String versionsSql() {
        return versionsSql;
    }

    String countByNoSql() {
        return countByNoSql;
    }

    String findSql() {
        return findSql;
    }

    String findPairSql() {
        return findPairSql;
    }

    /** 按变更单改几行的六条语句：复核通过、驳回、撤回、申请撤销、复核通过撤销、驳回撤销。 */
    List<String> pairUpdateSqls() {
        return List.of(approvePairSql, rejectPairSql, withdrawPairSql, requestCancelPairSql, approveCancelPairSql,
                rejectCancelPairSql);
    }

    private static ParamChange map(ResultSet rs, int rowNum) throws SQLException {
        return ParamChange.builder()
                .changeId(rs.getLong("change_id"))
                .changeNo(rs.getString("change_no"))
                .paramType(rs.getString("param_type"))
                .objectKey(rs.getString("object_key"))
                .objectName(rs.getString("object_name"))
                .beforeValue(rs.getString("before_value"))
                .afterValue(rs.getString("after_value"))
                .beforeLabel(rs.getString("before_label"))
                .afterLabel(rs.getString("after_label"))
                .direction(ChangeDirection.valueOf(rs.getString("direction")))
                .reason(rs.getString("reason"))
                .effectiveMode(EffectiveMode.valueOf(rs.getString("effective_mode")))
                .effectiveAt(rs.getObject("effective_at", LocalDateTime.class))
                .announceDays(rs.getInt("announce_days"))
                .reviewRequired(rs.getInt("review_required") == 1)
                .status(ParamChangeStatus.valueOf(rs.getString("status")))
                .versionNo(integer(rs, "version_no"))
                .submitter(new Actor(rs.getLong("submitter_id"), rs.getString("submitter_account"),
                        rs.getString("submitter_name")))
                .submittedAt(rs.getObject("submitted_at", LocalDateTime.class))
                .reviewer(actor(rs, "reviewer_id", "reviewer_account", "reviewer_name"))
                .reviewedAt(rs.getObject("reviewed_at", LocalDateTime.class))
                .reviewComment(rs.getString("review_comment"))
                .withdrawnBy(actor(rs, "withdrawn_by_id", "withdrawn_by_account", "withdrawn_by_name"))
                .withdrawnAt(rs.getObject("withdrawn_at", LocalDateTime.class))
                .withdrawReason(rs.getString("withdraw_reason"))
                .activatedAt(rs.getObject("activated_at", LocalDateTime.class))
                .supersededAt(rs.getObject("superseded_at", LocalDateTime.class))
                .supersededBy(longOrNull(rs, "superseded_by"))
                .pairId(longOrNull(rs, "pair_id"))
                .announceOffReason(rs.getString("announce_off_reason"))
                .announceAt(rs.getObject("announce_at", LocalDateTime.class))
                .announceStartedAt(rs.getObject("announce_started_at", LocalDateTime.class))
                .announcedAt(rs.getObject("announced_at", LocalDateTime.class))
                .impact(rs.getString("impact"))
                .cancelRequest(cancelRequest(rs))
                .build();
    }

    private static ParamCancelRequest cancelRequest(ResultSet rs) throws SQLException {
        String status = rs.getString("cancel_status");
        if (status == null) {
            return null;
        }
        return new ParamCancelRequest(ParamCancelStatus.valueOf(status),
                actor(rs, "cancel_applicant_id", "cancel_applicant_account", "cancel_applicant_name"),
                rs.getObject("cancel_applied_at", LocalDateTime.class), rs.getString("cancel_reason"),
                actor(rs, "cancel_reviewer_id", "cancel_reviewer_account", "cancel_reviewer_name"),
                rs.getObject("cancel_reviewed_at", LocalDateTime.class), rs.getString("cancel_review_comment"));
    }

    private static Actor actor(ResultSet rs, String id, String account, String name) throws SQLException {
        long value = rs.getLong(id);
        return rs.wasNull() ? null : new Actor(value, rs.getString(account), rs.getString(name));
    }

    private static Integer integer(ResultSet rs, String column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }

    private static Long longOrNull(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }
}
