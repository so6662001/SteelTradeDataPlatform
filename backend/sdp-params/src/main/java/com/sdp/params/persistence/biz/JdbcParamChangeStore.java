package com.sdp.params.persistence.biz;

import com.sdp.common.paging.KeysetCursor;
import com.sdp.common.paging.KeysetPage;
import com.sdp.common.params.event.ParamNotice;
import com.sdp.common.paging.KeysetSpec;
import com.sdp.common.params.ChangeDirection;
import com.sdp.params.Actor;
import com.sdp.params.EffectiveMode;
import com.sdp.params.ParamChange;
import com.sdp.params.ParamChangeStatus;
import com.sdp.params.ParamChangeStore;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 变更单存在业务库的 param_change 表里。
 *
 * <p>改状态的语句都带着原状态的条件，谁先改到算谁的；“提交人不能复核自己提交的变更”也写在复核、驳回两条语句的条件里
 * （submitter_id &lt;&gt; ?），服务层的判断被绕过也改不动。
 * 在途的变更在 in_flight_key 上有值（变更类型:对象键），这一列有唯一索引，所以同一个对象同时只能有一条在途的变更；
 * 离开在途状态时把它清成 NULL。
 *
 * <p>“两项一起改”的变更单是两行（pair_id 相同），各占各的在途键：提交是一条语句写两行，复核、驳回、撤回、撤销
 * 是一条语句按 pair_id 改两行，所以两行要么一起动、要么都不动。
 */
public final class JdbcParamChangeStore implements ParamChangeStore {

    public static final String DEFAULT_TABLE = "param_change";

    private static final String COLUMNS = "change_id, change_no, param_type, object_key, object_name, before_value, "
            + "after_value, before_label, after_label, direction, reason, effective_mode, effective_at, "
            + "announce_days, review_required, status, version_no, submitter_id, submitter_account, submitter_name, "
            + "submitted_at, reviewer_id, reviewer_account, reviewer_name, reviewed_at, review_comment, "
            + "withdrawn_by_id, withdrawn_by_account, withdrawn_by_name, withdrawn_at, withdraw_reason, "
            + "activated_at, superseded_at, superseded_by, pair_id";

    private static final Object[] NOTICE_KINDS = Arrays.stream(ParamNotice.Kind.values()).map(Enum::name).toArray();
    private static final KeysetSpec NEWEST_FIRST = KeysetSpec.descending("change_id");
    private static final RowMapper<ParamChange> MAPPER = JdbcParamChangeStore::map;

    private final JdbcTemplate jdbcTemplate;
    private final String table;
    private final String insertSql;
    private final String findSql;
    private final String findInFlightSql;
    private final String findInFlightOfTypeSql;
    private final String countByNoSql;
    private final String approveSql;
    private final String rejectSql;
    private final String withdrawSql;
    private final String cancelSql;
    private final String activateSql;
    private final String supersedeSql;
    private final String findDueSql;
    private final String versionsSql;
    private final String findNoticePendingSql;
    private final String noticePendingSql;
    private final String clearNoticeSql;
    private final String insertPairSql;
    private final String findPairSql;
    private final String approvePairSql;
    private final String rejectPairSql;
    private final String withdrawPairSql;
    private final String cancelPairSql;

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
        this.insertSql = "INSERT INTO " + table + " (change_id, change_no, param_type, object_key, object_name, "
                + "before_value, after_value, before_label, after_label, direction, reason, effective_mode, "
                + "effective_at, announce_days, review_required, status, in_flight_key, submitter_id, "
                + "submitter_account, submitter_name, submitted_at, created_at, updated_at, notice_pending) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        this.findSql = "SELECT " + COLUMNS + " FROM " + table + " WHERE change_id = ?";
        this.findInFlightSql = "SELECT " + COLUMNS + " FROM " + table + " WHERE in_flight_key = ?";
        this.findInFlightOfTypeSql = "SELECT " + COLUMNS + " FROM " + table
                + " WHERE in_flight_key >= ? AND in_flight_key < ? ORDER BY in_flight_key LIMIT 1000";
        this.countByNoSql = "SELECT COUNT(*) FROM " + table + " WHERE change_no >= ? AND change_no < ?";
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
        this.cancelSql = "UPDATE " + table + " SET status = 'WITHDRAWN', in_flight_key = NULL, "
                + "notice_pending = NULL, withdrawn_by_id = ?, withdrawn_by_account = ?, withdrawn_by_name = ?, withdrawn_at = ?, "
                + "withdraw_reason = ?, updated_at = ? WHERE change_id = ? AND status = 'PENDING_EFFECTIVE'";
        this.activateSql = "UPDATE " + table + " SET status = 'EFFECTIVE', in_flight_key = NULL, activated_at = ?, "
                + "version_no = ?, updated_at = ? "
                + "WHERE change_id = ? AND status = 'PENDING_EFFECTIVE' AND effective_at <= ?";
        this.supersedeSql = "UPDATE " + table + " SET status = 'SUPERSEDED', superseded_at = ?, superseded_by = ?, "
                + "updated_at = ? WHERE param_type = ? AND object_key = ? AND status = 'EFFECTIVE' AND change_id <> ?";
        this.findDueSql = "SELECT " + COLUMNS + " FROM " + table
                + " WHERE status = 'PENDING_EFFECTIVE' AND effective_at <= ? ORDER BY effective_at, change_id LIMIT ?";
        // 带标记的就那么几行。条件写成“等于某一种通知”而不是“不为空”：前者在（标记，标识）的索引上是几段很短的范围，
        // 后者优化器可能把整个索引（绝大多数是 NULL）扫一遍
        this.findNoticePendingSql = "SELECT " + COLUMNS + ", notice_pending FROM " + table
                + " WHERE notice_pending IN (" + "?, ".repeat(NOTICE_KINDS.length - 1) + "?) "
                + "ORDER BY notice_pending, change_id LIMIT ?";
        this.noticePendingSql = "SELECT notice_pending FROM " + table + " WHERE change_id = ?";
        this.clearNoticeSql = "UPDATE " + table + " SET notice_pending = NULL, updated_at = ? "
                + "WHERE change_id = ? AND notice_pending = ?";
        this.versionsSql = "SELECT " + COLUMNS + " FROM " + table
                + " WHERE param_type = ? AND object_key = ? AND status IN ('EFFECTIVE', 'SUPERSEDED') "
                + "ORDER BY change_id DESC LIMIT 500";

        String pairRow = "(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        this.insertPairSql = "INSERT INTO " + table + " (change_id, change_no, param_type, object_key, object_name, "
                + "before_value, after_value, before_label, after_label, direction, reason, effective_mode, "
                + "effective_at, announce_days, review_required, status, in_flight_key, submitter_id, "
                + "submitter_account, submitter_name, submitted_at, created_at, updated_at, notice_pending, pair_id) "
                + "VALUES " + pairRow + ", " + pairRow;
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
        this.cancelPairSql = "UPDATE " + table + " SET status = 'WITHDRAWN', in_flight_key = NULL, "
                + "notice_pending = NULL, withdrawn_by_id = ?, withdrawn_by_account = ?, withdrawn_by_name = ?, "
                + "withdrawn_at = ?, withdraw_reason = ?, updated_at = ? "
                + "WHERE pair_id = ? AND status = 'PENDING_EFFECTIVE'";
    }

    @Override
    public void insert(ParamChange change, ParamNotice.Kind notice) {
        LocalDateTime now = change.submittedAt();
        try {
            jdbcTemplate.update(insertSql, change.changeId(), change.changeNo(), change.paramType(),
                    change.objectKey(), change.objectName(), change.beforeValue(), change.afterValue(),
                    change.beforeLabel(), change.afterLabel(), change.direction().name(), change.reason(),
                    change.effectiveMode().name(), change.effectiveAt(), change.announceDays(),
                    change.reviewRequired() ? 1 : 0, change.status().name(),
                    ParamChange.inFlightKey(change.paramType(), change.objectKey()), change.submitter().id(),
                    change.submitter().account(), change.submitter().name(), change.submittedAt(), now, now,
                    notice == null ? null : notice.name());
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
    public boolean activate(long changeId, LocalDateTime now, int versionNo) {
        return jdbcTemplate.update(activateSql, now, versionNo, now, changeId, now) == 1;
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
    public List<PendingNotice> findNoticePending(int limit) {
        return jdbcTemplate.query(findNoticePendingSql,
                (rs, rowNum) -> new PendingNotice(map(rs, rowNum),
                        ParamNotice.Kind.valueOf(rs.getString("notice_pending"))),
                findNoticePendingArgs(limit));
    }

    @Override
    public Optional<ParamNotice.Kind> noticePending(long changeId) {
        return jdbcTemplate.query(noticePendingSql, (rs, rowNum) -> Optional.ofNullable(rs.getString(1)), changeId)
                .stream().flatMap(Optional::stream).map(ParamNotice.Kind::valueOf).findFirst();
    }

    @Override
    public boolean clearNotice(long changeId, ParamNotice.Kind kind, LocalDateTime at) {
        return jdbcTemplate.update(clearNoticeSql, at, changeId, kind.name()) == 1;
    }

    @Override
    public KeysetPage<ParamChange> list(Filter filter, String cursor, int pageSize) {
        if (filter.paramTypes().isEmpty()) {
            return new KeysetPage<>(List.of(), null);
        }
        List<Object> args = new ArrayList<>();
        String sql = listSql(filter, args);
        // 没有游标就是从最新的一条开始：上界取最大值，语句和有游标时是同一条
        args.add(cursor == null ? Long.MAX_VALUE : KeysetCursor.decode(cursor, Long.class).get(0));
        args.add(NEWEST_FIRST.fetchSize(pageSize));
        List<ParamChange> rows = jdbcTemplate.query(sql, MAPPER, args.toArray());
        return NEWEST_FIRST.page(rows, pageSize, row -> List.of(row.changeId()));
    }

    @Override
    public List<ParamChange> versions(String paramType, String objectKey) {
        return jdbcTemplate.query(versionsSql, MAPPER, paramType, objectKey);
    }

    @Override
    public void insertPair(ParamChange lead, ParamChange companion, ParamNotice.Kind notice) {
        if (!lead.pairLead() || companion.pairId() == null || companion.pairId() != lead.changeId()
                || companion.changeId() == lead.changeId()) {
            throw new IllegalArgumentException("两条变更的 pairId 都要是主的一条的变更标识");
        }
        List<Object> args = new ArrayList<>();
        addPairRow(args, lead, notice);
        addPairRow(args, companion, null);
        try {
            jdbcTemplate.update(insertPairSql, args.toArray());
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

    private static void addPairRow(List<Object> args, ParamChange change, ParamNotice.Kind notice) {
        LocalDateTime now = change.submittedAt();
        args.addAll(Arrays.asList(change.changeId(), change.changeNo(), change.paramType(), change.objectKey(),
                change.objectName(), change.beforeValue(), change.afterValue(), change.beforeLabel(),
                change.afterLabel(), change.direction().name(), change.reason(), change.effectiveMode().name(),
                change.effectiveAt(), change.announceDays(), change.reviewRequired() ? 1 : 0,
                change.status().name(), ParamChange.inFlightKey(change.paramType(), change.objectKey()),
                change.submitter().id(), change.submitter().account(), change.submitter().name(),
                change.submittedAt(), now, now, notice == null ? null : notice.name(), change.pairId()));
    }

    @Override
    public List<ParamChange> findPair(long pairId) {
        List<ParamChange> members = new ArrayList<>(jdbcTemplate.query(findPairSql, MAPPER, pairId));
        // 主的一条在前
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
    public int cancelPair(long pairId, Actor by, LocalDateTime at, String reason) {
        return jdbcTemplate.update(cancelPairSql, by.id(), by.account(), by.name(), at, reason, at, pairId);
    }

    /**
     * 列表的语句。条件按筛选项拼，值都走参数；args 里放进筛选条件的值，后面还要接游标和行数两个参数。
     * 带对象的走（变更类型，对象键，标识）的索引，带状态的走（状态，标识，变更类型）的索引，
     * 带提交人的走（提交人，标识，变更类型）的索引：后两个索引把变更类型带在末尾，类型的条件在索引上就能判，
     * 行数限制才推得下去。都不带的顺着主键从新到旧扫到够一页为止。
     */
    String listSql(Filter filter, List<Object> args) {
        StringBuilder where = new StringBuilder("param_type IN (");
        where.append("?, ".repeat(filter.paramTypes().size() - 1)).append("?)");
        args.addAll(filter.paramTypes().stream().sorted().toList());
        if (filter.objectKey() != null) {
            where.append(" AND object_key = ?");
            args.add(filter.objectKey());
        }
        if (filter.status() != null) {
            where.append(" AND status = ?");
            args.add(filter.status().name());
        }
        if (filter.submitterId() != null) {
            where.append(" AND submitter_id = ?");
            args.add(filter.submitterId());
        }
        if (filter.notSubmitterId() != null) {
            where.append(" AND submitter_id <> ?");
            args.add(filter.notSubmitterId());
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

    /** 上面那条语句的参数：每一种通知的名字，最后是行数。 */
    Object[] findNoticePendingArgs(int limit) {
        Object[] args = Arrays.copyOf(NOTICE_KINDS, NOTICE_KINDS.length + 1);
        args[NOTICE_KINDS.length] = limit;
        return args;
    }

    String findDueSql() {
        return findDueSql;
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

    /** 按变更单改两行的四条语句：复核通过、驳回、撤回、撤销。 */
    List<String> pairUpdateSqls() {
        return List.of(approvePairSql, rejectPairSql, withdrawPairSql, cancelPairSql);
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
                .build();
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
