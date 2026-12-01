package com.sdp.access.rule.persistence.biz;

import com.sdp.access.rule.UploadRuleConditions;
import com.sdp.access.rule.UploadRuleDataType;
import com.sdp.access.rule.UploadRuleStatus;
import com.sdp.access.rule.UploadRuleVersion;
import com.sdp.common.paging.KeysetSpec;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 上传条件规则版本表 upload_rule_version 的存取。
 *
 * <p>改状态都是带条件的更新（比着原来的状态，保存还比着内容指纹和试算指纹，取消和到期生效还比着生效时间），
 * 两个操作同时来只有一个成功。草稿、待生效的行 open_marker 是 1，和企业、数据类型一起唯一：
 * 同一种数据类型插入第二个没定下来的版本会抛 DuplicateKeyException；版本号和企业、数据类型一起也唯一。
 * 企业标识由调用方从登录态或者已经验过签的应用上取，不从请求里取。
 */
public final class JdbcUploadRuleStore {

    public static final String DEFAULT_TABLE = "upload_rule_version";

    /** 版本历史翻页的顺序：版本号大的（新的）在前。 */
    public static final KeysetSpec ORDER = KeysetSpec.descending("version_no");

    private static final String COLUMNS = "version_id, enterprise_id, data_type, version_no, status, conditions, "
            + "content_digest, trial_digest, trialed_at, rollback_of_version_no, change_summary, change_note, "
            + "effective_at, edited_by, edited_by_name, edited_by_role, edited_at, activated_at, retired_at, "
            + "created_at, updated_at";

    private static final RowMapper<UploadRuleVersion> MAPPER = (rs, rowNum) -> new UploadRuleVersion(
            rs.getLong("version_id"), rs.getLong("enterprise_id"),
            UploadRuleDataType.valueOf(rs.getString("data_type")), rs.getObject("version_no", Integer.class),
            UploadRuleStatus.valueOf(rs.getString("status")), UploadRuleConditions.fromJson(rs.getString("conditions")),
            rs.getString("content_digest"), rs.getString("trial_digest"),
            rs.getObject("trialed_at", LocalDateTime.class), rs.getObject("rollback_of_version_no", Integer.class),
            rs.getString("change_summary"), rs.getString("change_note"),
            rs.getObject("effective_at", LocalDateTime.class), rs.getLong("edited_by"),
            rs.getString("edited_by_name"), rs.getString("edited_by_role"),
            rs.getObject("edited_at", LocalDateTime.class), rs.getObject("activated_at", LocalDateTime.class),
            rs.getObject("retired_at", LocalDateTime.class), rs.getObject("created_at", LocalDateTime.class),
            rs.getObject("updated_at", LocalDateTime.class));

    private final JdbcTemplate jdbcTemplate;
    private final String insertDraftSql;
    private final String findSql;
    private final String findOwnSql;
    private final String openSql;
    private final String effectiveAtSql;
    private final String nextAfterSql;
    private final String maxVersionNoSql;
    private final String replaceDraftSql;
    private final String markTrialedSql;
    private final String saveSql;
    private final String retireActiveSql;
    private final String cancelSql;
    private final String activateSql;
    private final String dueSql;
    private final String pageSql;
    private final String pageAfterSql;

    public JdbcUploadRuleStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, DEFAULT_TABLE);
    }

    /**
     * @param table 表名。正式运行是 {@link #DEFAULT_TABLE}；能换只是为了集成测试用临时表（it_rul_ 开头）
     */
    public JdbcUploadRuleStore(JdbcTemplate bizJdbcTemplate, String table) {
        if (table == null || !table.matches("[a-z][a-z0-9_]*")) {
            throw new IllegalArgumentException("表名不合法");
        }
        this.jdbcTemplate = bizJdbcTemplate;
        this.insertDraftSql = "INSERT INTO " + table + " (" + COLUMNS + ", condition_count, open_marker) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        this.findSql = "SELECT " + COLUMNS + " FROM " + table + " WHERE version_id = ?";
        this.findOwnSql = "SELECT " + COLUMNS + " FROM " + table + " WHERE version_id = ? AND enterprise_id = ?";
        this.openSql = "SELECT " + COLUMNS + " FROM " + table
                + " WHERE enterprise_id = ? AND data_type = ? AND open_marker = 1";
        // 一家企业的行在表里占得多的时候优化器按代价算宁可扫全表；指明用“企业、数据类型”开头的索引
        // 草稿的生效时间一定是空的（新建时不给，取消待生效时清掉），所以按生效时间找的两条不用再比状态，
        // 只在索引上读一行
        String byEffective = "/*+ USE_INDEX(" + table + ", idx_upload_rule_version_effective) */ ";
        String byNo = "/*+ USE_INDEX(" + table + ", uk_upload_rule_version_no) */ ";
        this.effectiveAtSql = "SELECT " + byEffective + COLUMNS + " FROM " + table
                + " WHERE enterprise_id = ? AND data_type = ? AND effective_at <= ?"
                + " ORDER BY effective_at DESC LIMIT 1";
        this.nextAfterSql = "SELECT " + byEffective + COLUMNS + " FROM " + table
                + " WHERE enterprise_id = ? AND data_type = ? AND effective_at > ?"
                + " ORDER BY effective_at LIMIT 1";
        this.maxVersionNoSql = "SELECT " + byNo + "MAX(version_no) FROM " + table
                + " WHERE enterprise_id = ? AND data_type = ?";
        this.replaceDraftSql = "UPDATE " + table + " SET conditions = ?, condition_count = ?, content_digest = ?, "
                + "trial_digest = NULL, trialed_at = NULL, rollback_of_version_no = ?, edited_by = ?, "
                + "edited_by_name = ?, edited_by_role = ?, edited_at = ?, updated_at = ? "
                + "WHERE version_id = ? AND enterprise_id = ? AND status = 'DRAFT'";
        this.markTrialedSql = "UPDATE " + table + " SET trial_digest = ?, trialed_at = ?, updated_at = ? "
                + "WHERE version_id = ? AND enterprise_id = ? AND status = 'DRAFT' AND content_digest = ?";
        this.saveSql = "UPDATE " + table + " SET status = ?, open_marker = ?, version_no = ?, effective_at = ?, "
                + "activated_at = ?, change_summary = ?, change_note = ?, edited_by = ?, edited_by_name = ?, "
                + "edited_by_role = ?, edited_at = ?, updated_at = ? "
                + "WHERE version_id = ? AND enterprise_id = ? AND status = 'DRAFT' AND content_digest = ? "
                + "AND trial_digest = content_digest";
        this.retireActiveSql = "UPDATE " + byNo + table + " SET status = 'RETIRED', retired_at = ?, updated_at = ? "
                + "WHERE enterprise_id = ? AND data_type = ? AND status = 'ACTIVE' AND version_id <> ?";
        this.cancelSql = "UPDATE " + table + " SET status = 'DRAFT', effective_at = NULL, updated_at = ? "
                + "WHERE version_id = ? AND enterprise_id = ? AND status = 'PENDING' AND effective_at > ?";
        this.activateSql = "UPDATE " + table + " SET status = 'ACTIVE', open_marker = NULL, activated_at = ?, "
                + "updated_at = ? WHERE version_id = ? AND status = 'PENDING' AND effective_at <= ?";
        this.dueSql = "SELECT " + COLUMNS + " FROM " + table
                + " WHERE status = 'PENDING' AND effective_at <= ? ORDER BY effective_at, version_id LIMIT ?";
        // 不在语句里比状态：那样“只取一页”推不到索引上。草稿最多一行，多取一行，读出来以后再去掉它
        String pageHead = "SELECT " + byNo + COLUMNS + " FROM " + table
                + " WHERE enterprise_id = ? AND data_type = ? AND version_no > 0";
        String pageTail = " ORDER BY " + ORDER.orderBy() + " LIMIT ?";
        this.pageSql = pageHead + pageTail;
        this.pageAfterSql = pageHead + " AND " + ORDER.predicate() + pageTail;
    }

    /** 插入一份草稿。这种数据类型已经有草稿或者待生效的版本，抛 DuplicateKeyException。 */
    public void insertDraft(UploadRuleVersion draft) {
        if (draft.status() != UploadRuleStatus.DRAFT || draft.effectiveAt() != null) {
            throw new IllegalArgumentException("新建的版本只能是草稿，草稿没有生效时间");
        }
        jdbcTemplate.update(insertDraftSql, draft.versionId(), draft.enterpriseId(), draft.dataType().name(),
                draft.versionNo(), draft.status().name(), UploadRuleConditions.toJson(draft.conditions()),
                draft.contentDigest(), draft.trialDigest(), draft.trialedAt(), draft.rollbackOfVersionNo(),
                draft.changeSummary(), draft.changeNote(), draft.effectiveAt(), draft.editedBy(),
                draft.editedByName(), draft.editedByRole(), draft.editedAt(), draft.activatedAt(), draft.retiredAt(),
                draft.createdAt(), draft.updatedAt(), draft.conditions().size(), 1);
    }

    /** 按内部标识找，不看是哪家企业的。只给系统任务用。 */
    public Optional<UploadRuleVersion> find(long versionId) {
        return jdbcTemplate.query(findSql, MAPPER, versionId).stream().findFirst();
    }

    /** 找这家企业自己的版本；别家的找不到。 */
    public Optional<UploadRuleVersion> findOwn(long enterpriseId, long versionId) {
        return jdbcTemplate.query(findOwnSql, MAPPER, versionId, enterpriseId).stream().findFirst();
    }

    /** 这种数据类型没定下来的那个版本（草稿或者待生效）；没有为空。 */
    public Optional<UploadRuleVersion> open(long enterpriseId, UploadRuleDataType dataType) {
        return jdbcTemplate.query(openSql, MAPPER, enterpriseId, dataType.name()).stream().findFirst();
    }

    /** 这一刻执行的版本：已保存、生效时间不晚于这一刻的最后一个。这家企业到这一刻还没有生效过任何版本时为空。 */
    public Optional<UploadRuleVersion> effectiveAt(long enterpriseId, UploadRuleDataType dataType, LocalDateTime at) {
        return jdbcTemplate.query(effectiveAtSql, MAPPER, enterpriseId, dataType.name(), at).stream().findFirst();
    }

    /** 生效时间在这一刻之后最近的那个已保存的版本（就是待生效的那个）；没有为空。 */
    public Optional<UploadRuleVersion> nextAfter(long enterpriseId, UploadRuleDataType dataType, LocalDateTime at) {
        return jdbcTemplate.query(nextAfterSql, MAPPER, enterpriseId, dataType.name(), at).stream().findFirst();
    }

    /** 这种数据类型用过的最大版本号（草稿上留着的旧号也算）；一个都没有是 0。 */
    public int maxVersionNo(long enterpriseId, UploadRuleDataType dataType) {
        Integer max = jdbcTemplate.queryForObject(maxVersionNoSql, Integer.class, enterpriseId, dataType.name());
        return max == null ? 0 : max;
    }

    /**
     * 换掉草稿的内容，试算的记录一并清掉。只有库里还是草稿才改。
     *
     * @return 改了没有
     */
    public boolean replaceDraft(UploadRuleVersion draft) {
        return jdbcTemplate.update(replaceDraftSql, UploadRuleConditions.toJson(draft.conditions()),
                draft.conditions().size(), draft.contentDigest(), draft.rollbackOfVersionNo(), draft.editedBy(),
                draft.editedByName(), draft.editedByRole(), draft.editedAt(), draft.updatedAt(), draft.versionId(),
                draft.enterpriseId()) == 1;
    }

    /**
     * 记下“这份内容试算过”。只有库里还是草稿、内容还是试算的那一份才改。
     *
     * @return 改了没有
     */
    public boolean markTrialed(long enterpriseId, long versionId, String contentDigest, LocalDateTime now) {
        return jdbcTemplate.update(markTrialedSql, contentDigest, now, now, versionId, enterpriseId,
                contentDigest) == 1;
    }

    /**
     * 保存草稿（草稿 → 待生效，或者草稿 → 生效中）。只有库里还是草稿、内容还是这一份、这一份试算过才改。
     *
     * @param saved 保存以后的样子：状态是待生效或生效中，带版本号、生效时间、变更摘要、保存的人和时间
     * @return 改了没有
     */
    public boolean save(UploadRuleVersion saved) {
        boolean active = saved.status() == UploadRuleStatus.ACTIVE;
        if (!active && saved.status() != UploadRuleStatus.PENDING) {
            throw new IllegalArgumentException("保存以后只能是待生效或生效中");
        }
        return jdbcTemplate.update(saveSql, saved.status().name(), active ? null : 1, saved.versionNo(),
                saved.effectiveAt(), saved.activatedAt(), saved.changeSummary(), saved.changeNote(),
                saved.editedBy(), saved.editedByName(), saved.editedByRole(), saved.editedAt(), saved.updatedAt(),
                saved.versionId(), saved.enterpriseId(), saved.contentDigest()) == 1;
    }

    /**
     * 新版本生效时把原来生效中的版本标成已失效（生效中 → 已失效）。
     *
     * @param exceptVersionId 刚生效的那个版本，不动它
     * @return 标了几个（没有生效过版本的企业是 0）
     */
    public int retireActive(long enterpriseId, UploadRuleDataType dataType, long exceptVersionId,
            LocalDateTime now) {
        return jdbcTemplate.update(retireActiveSql, now, now, enterpriseId, dataType.name(), exceptVersionId);
    }

    /**
     * 取消待生效（待生效 → 草稿）。只有库里还是待生效、生效时间在这一刻之后才改。
     *
     * @return 改了没有
     */
    public boolean cancel(long enterpriseId, long versionId, LocalDateTime now) {
        return jdbcTemplate.update(cancelSql, now, versionId, enterpriseId, now) == 1;
    }

    /**
     * 标成生效中（待生效 → 生效中）。只有库里还是待生效、生效时间已经到了才改。
     *
     * @return 改了没有
     */
    public boolean activate(long versionId, LocalDateTime now) {
        return jdbcTemplate.update(activateSql, now, now, versionId, now) == 1;
    }

    /** 生效时间已经到了、还标着待生效的版本，先到期的在前。 */
    public List<UploadRuleVersion> due(LocalDateTime now, int limit) {
        return jdbcTemplate.query(dueSql, MAPPER, now, limit);
    }

    /**
     * 一家企业一种数据类型已保存的版本（不含草稿），版本号大的在前。
     *
     * @param afterVersionNo 上一页最后一条的版本号；第一页为 null
     * @param fetchSize      取多少行（一页的大小加 1）
     */
    public List<UploadRuleVersion> page(long enterpriseId, UploadRuleDataType dataType, Integer afterVersionNo,
            int fetchSize) {
        // 取消待生效退回来的草稿还留着原来的版本号，会混在里面，最多一行
        List<UploadRuleVersion> rows = afterVersionNo == null
                ? jdbcTemplate.query(pageSql, MAPPER, enterpriseId, dataType.name(), fetchSize + 1)
                : jdbcTemplate.query(pageAfterSql, MAPPER, enterpriseId, dataType.name(), afterVersionNo,
                        fetchSize + 1);
        return rows.stream().filter(row -> row.status() != UploadRuleStatus.DRAFT).limit(fetchSize).toList();
    }

    /** 给执行计划的自检用：这个类用到的全部语句，按名字。 */
    Map<String, String> statements() {
        Map<String, String> all = new LinkedHashMap<>();
        all.put("insertDraft", insertDraftSql);
        all.put("find", findSql);
        all.put("findOwn", findOwnSql);
        all.put("open", openSql);
        all.put("effectiveAt", effectiveAtSql);
        all.put("nextAfter", nextAfterSql);
        all.put("maxVersionNo", maxVersionNoSql);
        all.put("replaceDraft", replaceDraftSql);
        all.put("markTrialed", markTrialedSql);
        all.put("save", saveSql);
        all.put("retireActive", retireActiveSql);
        all.put("cancel", cancelSql);
        all.put("activate", activateSql);
        all.put("due", dueSql);
        all.put("page", pageSql);
        all.put("pageAfter", pageAfterSql);
        return all;
    }
}
