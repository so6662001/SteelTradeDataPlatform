package com.sdp.access.setting.persistence.biz;

import com.sdp.access.AccessEnv;
import com.sdp.access.setting.UploadGrain;
import com.sdp.access.setting.UploadGrainSwitch;
import com.sdp.access.setting.UploadGrainSwitchStatus;
import com.sdp.common.paging.KeysetSpec;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;

/**
 * 上传粒度切换表 upload_grain_switch 的存取。
 *
 * <p>改状态都是带条件的更新：撤销只改得动“还是待生效、而且生效业务日期在今天之后”的，标成已生效只改得动
 * “还是待生效、而且生效业务日期已经到了”的，两个操作同时来只有一个成功。待生效的行 pending_marker 是 1，
 * 和企业、环境、来源系统一起唯一：同一个来源系统插入第二条待生效的会抛 DuplicateKeyException。
 * 企业标识由调用方从登录态或者已经验过签的应用上取，不从请求里取。
 */
public final class JdbcUploadGrainSwitchStore {

    public static final String DEFAULT_TABLE = "upload_grain_switch";

    /** 切换记录翻页的顺序：新提交的在前（标识是雪花，后提交的大）。 */
    public static final KeysetSpec ORDER = KeysetSpec.descending("switch_id");

    private static final String COLUMNS = "switch_id, enterprise_id, env, source_system, from_grain, to_grain, "
            + "effective_date, status, submitted_by, submitted_by_name, submitted_at, cancelled_by, "
            + "cancelled_by_name, cancelled_at, activated_at, updated_at";

    private static final RowMapper<UploadGrainSwitch> MAPPER = (rs, rowNum) -> new UploadGrainSwitch(
            rs.getLong("switch_id"), rs.getLong("enterprise_id"), AccessEnv.valueOf(rs.getString("env")),
            rs.getString("source_system"), UploadGrain.valueOf(rs.getString("from_grain")),
            UploadGrain.valueOf(rs.getString("to_grain")), rs.getObject("effective_date", LocalDate.class),
            UploadGrainSwitchStatus.valueOf(rs.getString("status")), rs.getLong("submitted_by"),
            rs.getString("submitted_by_name"), rs.getObject("submitted_at", LocalDateTime.class),
            rs.getObject("cancelled_by", Long.class), rs.getString("cancelled_by_name"),
            rs.getObject("cancelled_at", LocalDateTime.class), rs.getObject("activated_at", LocalDateTime.class),
            rs.getObject("updated_at", LocalDateTime.class));

    private final JdbcTemplate jdbcTemplate;
    private final String insertSql;
    private final String findSql;
    private final String findOwnSql;
    private final String liveOfSourceSql;
    private final String liveOfEnvSql;
    private final String countSubmittedSql;
    private final String countSubmittedBySourceSql;
    private final String cancelSql;
    private final String activateSql;
    private final String dueSql;
    private final String pageSql;
    private final String pageAfterSql;
    private final String pageOfSourceSql;
    private final String pageOfSourceAfterSql;

    public JdbcUploadGrainSwitchStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, DEFAULT_TABLE);
    }

    /**
     * @param table 表名。正式运行是 {@link #DEFAULT_TABLE}；能换只是为了集成测试用临时表（it_ups_ 开头）
     */
    public JdbcUploadGrainSwitchStore(JdbcTemplate bizJdbcTemplate, String table) {
        if (table == null || !table.matches("[a-z][a-z0-9_]*")) {
            throw new IllegalArgumentException("表名不合法");
        }
        this.jdbcTemplate = bizJdbcTemplate;
        this.insertSql = "INSERT INTO " + table + " (" + COLUMNS + ", pending_marker) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        this.findSql = "SELECT " + COLUMNS + " FROM " + table + " WHERE switch_id = ?";
        this.findOwnSql = "SELECT " + COLUMNS + " FROM " + table + " WHERE switch_id = ? AND enterprise_id = ?";
        // 一家企业的行在表里占得多的时候优化器按代价算宁可扫全表；指明用“企业、环境、来源系统”开头的索引
        String bySource = "/*+ USE_INDEX(" + table + ", uk_upload_grain_switch_pending) */ ";
        this.liveOfSourceSql = "SELECT " + bySource + COLUMNS + " FROM " + table
                + " WHERE enterprise_id = ? AND env = ? AND source_system = ? AND status <> 'CANCELLED'"
                + " ORDER BY effective_date, switch_id";
        this.liveOfEnvSql = "SELECT " + bySource + COLUMNS + " FROM " + table
                + " WHERE enterprise_id = ? AND env = ? AND status <> 'CANCELLED'"
                + " ORDER BY source_system, effective_date, switch_id";
        this.countSubmittedSql = "SELECT " + bySource + "COUNT(switch_id) FROM " + table
                + " WHERE enterprise_id = ? AND env = ? AND source_system = ? AND submitted_at >= ? AND submitted_at < ?";
        this.countSubmittedBySourceSql = "SELECT " + bySource + "source_system, COUNT(switch_id) AS submitted FROM "
                + table
                + " WHERE enterprise_id = ? AND env = ? AND submitted_at >= ? AND submitted_at < ?"
                + " GROUP BY source_system";
        this.cancelSql = "UPDATE " + table + " SET status = 'CANCELLED', pending_marker = NULL, cancelled_by = ?, "
                + "cancelled_by_name = ?, cancelled_at = ?, updated_at = ? "
                + "WHERE switch_id = ? AND enterprise_id = ? AND status = 'PENDING' AND effective_date > ?";
        this.activateSql = "UPDATE " + table + " SET status = 'ACTIVE', pending_marker = NULL, activated_at = ?, "
                + "updated_at = ? WHERE switch_id = ? AND status = 'PENDING' AND effective_date <= ?";
        this.dueSql = "SELECT " + COLUMNS + " FROM " + table
                + " WHERE status = 'PENDING' AND effective_date <= ? ORDER BY effective_date, switch_id LIMIT ?";
        String pageHead = "SELECT " + COLUMNS + " FROM " + table + " WHERE enterprise_id = ? AND env = ?";
        String pageTail = " ORDER BY " + ORDER.orderBy() + " LIMIT ?";
        this.pageSql = pageHead + pageTail;
        this.pageAfterSql = pageHead + " AND " + ORDER.predicate() + pageTail;
        this.pageOfSourceSql = pageHead + " AND source_system = ?" + pageTail;
        this.pageOfSourceAfterSql = pageHead + " AND source_system = ? AND " + ORDER.predicate() + pageTail;
    }

    /**
     * 插入一条待生效的切换。这个来源系统已经有一条待生效的，抛 DuplicateKeyException。
     */
    public void insertPending(UploadGrainSwitch pending) {
        if (pending.status() != UploadGrainSwitchStatus.PENDING) {
            throw new IllegalArgumentException("新提交的切换只能是待生效");
        }
        jdbcTemplate.update(insertSql, pending.switchId(), pending.enterpriseId(), pending.env().name(),
                pending.sourceSystem(), pending.fromGrain().name(), pending.toGrain().name(),
                pending.effectiveDate(), pending.status().name(), pending.submittedBy(), pending.submittedByName(),
                pending.submittedAt(), null, null, null, null, pending.updatedAt(), 1);
    }

    /** 按内部标识找，不看是哪家企业的。只给系统任务用。 */
    public Optional<UploadGrainSwitch> find(long switchId) {
        return jdbcTemplate.query(findSql, MAPPER, switchId).stream().findFirst();
    }

    /** 找这家企业自己的切换；别家的找不到。 */
    public Optional<UploadGrainSwitch> findOwn(long enterpriseId, long switchId) {
        return jdbcTemplate.query(findOwnSql, MAPPER, switchId, enterpriseId).stream().findFirst();
    }

    /** 一个来源系统没有取消的切换，生效业务日期早的在前。 */
    public List<UploadGrainSwitch> liveOfSource(long enterpriseId, AccessEnv env, String sourceSystem) {
        return jdbcTemplate.query(liveOfSourceSql, MAPPER, enterpriseId, env.name(), sourceSystem);
    }

    /** 一家企业在一个环境里全部来源系统没有取消的切换。 */
    public List<UploadGrainSwitch> liveOfEnv(long enterpriseId, AccessEnv env) {
        return jdbcTemplate.query(liveOfEnvSql, MAPPER, enterpriseId, env.name());
    }

    /** 一个来源系统在这段时间里（含起、不含止）提交过几次切换，取消了的也算。 */
    public int countSubmitted(long enterpriseId, AccessEnv env, String sourceSystem, LocalDateTime from,
            LocalDateTime to) {
        Integer count = jdbcTemplate.queryForObject(countSubmittedSql, Integer.class, enterpriseId, env.name(),
                sourceSystem, from, to);
        return count == null ? 0 : count;
    }

    /** 同上，一次把一个环境里各来源系统的次数都取出来；没有提交过的来源系统不在结果里。 */
    public Map<String, Integer> countSubmittedBySource(long enterpriseId, AccessEnv env, LocalDateTime from,
            LocalDateTime to) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        RowCallbackHandler collect = rs -> counts.put(rs.getString("source_system"), rs.getInt("submitted"));
        jdbcTemplate.query(countSubmittedBySourceSql, collect, enterpriseId, env.name(), from, to);
        return counts;
    }

    /**
     * 撤销（待生效 → 已取消）。只有库里还是待生效、生效业务日期在今天之后才改。
     *
     * @return 改了没有
     */
    public boolean cancel(long enterpriseId, long switchId, LocalDate today, long cancelledBy, String cancelledByName,
            LocalDateTime now) {
        return jdbcTemplate.update(cancelSql, cancelledBy, cancelledByName, now, now, switchId, enterpriseId,
                today) == 1;
    }

    /**
     * 标成已生效（待生效 → 已生效）。只有库里还是待生效、生效业务日期已经到了才改。
     *
     * @return 改了没有
     */
    public boolean activate(long switchId, LocalDate today, LocalDateTime now) {
        return jdbcTemplate.update(activateSql, now, now, switchId, today) == 1;
    }

    /** 生效业务日期已经到了、还标着待生效的切换，先到期的在前。 */
    public List<UploadGrainSwitch> due(LocalDate today, int limit) {
        return jdbcTemplate.query(dueSql, MAPPER, today, limit);
    }

    /**
     * 一家企业在一个环境里的切换记录，新提交的在前。
     *
     * @param sourceSystem 只看这个来源系统的；不限为 null
     * @param afterSwitchId 上一页最后一条的标识；第一页为 null
     * @param fetchSize    取多少行（一页的大小加 1）
     */
    public List<UploadGrainSwitch> page(long enterpriseId, AccessEnv env, String sourceSystem, Long afterSwitchId,
            int fetchSize) {
        List<Object> args = new ArrayList<>(List.of(enterpriseId, env.name()));
        if (sourceSystem != null) {
            args.add(sourceSystem);
        }
        if (afterSwitchId != null) {
            args.add(afterSwitchId);
        }
        args.add(fetchSize);
        String sql;
        if (sourceSystem == null) {
            sql = afterSwitchId == null ? pageSql : pageAfterSql;
        } else {
            sql = afterSwitchId == null ? pageOfSourceSql : pageOfSourceAfterSql;
        }
        return jdbcTemplate.query(sql, MAPPER, args.toArray());
    }

    /** 给执行计划的自检用：这个类用到的全部语句，按名字。 */
    Map<String, String> statements() {
        Map<String, String> all = new LinkedHashMap<>();
        all.put("insert", insertSql);
        all.put("find", findSql);
        all.put("findOwn", findOwnSql);
        all.put("liveOfSource", liveOfSourceSql);
        all.put("liveOfEnv", liveOfEnvSql);
        all.put("countSubmitted", countSubmittedSql);
        all.put("countSubmittedBySource", countSubmittedBySourceSql);
        all.put("cancel", cancelSql);
        all.put("activate", activateSql);
        all.put("due", dueSql);
        all.put("page", pageSql);
        all.put("pageAfter", pageAfterSql);
        all.put("pageOfSource", pageOfSourceSql);
        all.put("pageOfSourceAfter", pageOfSourceAfterSql);
        return all;
    }
}
