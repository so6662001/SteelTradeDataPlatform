package com.sdp.enterprise.persistence.biz;

import com.sdp.enterprise.status.DownstreamStatus;
import com.sdp.enterprise.status.SectorStatus;
import com.sdp.enterprise.status.SectorStatusReader;
import com.sdp.enterprise.status.StatusActorType;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 下游企业板块状态的读写。读是按主键的点查；状态只通过带条件的更新改变。
 */
public final class JdbcSectorStatusStore implements SectorStatusReader {

    public static final String DEFAULT_STATUS = "enterprise_downstream_status";

    static final String COLUMNS = "enterprise_id, status, status_version, status_changed_at, paused_by, "
            + "exit_requested_at, cooling_off_ends_at";

    static final RowMapper<DownstreamStatus> MAPPER = (rs, rowNum) -> new DownstreamStatus(
            rs.getLong("enterprise_id"), SectorStatus.valueOf(rs.getString("status")),
            rs.getLong("status_version"), rs.getObject("status_changed_at", LocalDateTime.class),
            rs.getString("paused_by") == null ? null : StatusActorType.valueOf(rs.getString("paused_by")),
            rs.getObject("exit_requested_at", LocalDateTime.class),
            rs.getObject("cooling_off_ends_at", LocalDateTime.class));

    private final JdbcTemplate jdbc;
    private final String status;

    public JdbcSectorStatusStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, EnterpriseTables.DEFAULT);
    }

    public JdbcSectorStatusStore(JdbcTemplate bizJdbcTemplate, EnterpriseTables tables) {
        this.jdbc = bizJdbcTemplate;
        this.status = tables.status();
    }

    @Override
    public Optional<DownstreamStatus> find(long enterpriseId) {
        return jdbc.query(findSql(), MAPPER, enterpriseId).stream().findFirst();
    }

    /** 第一次进入板块。这家企业已经有状态行，抛 DuplicateKeyException。 */
    public void insert(DownstreamStatus first, LocalDateTime now) {
        jdbc.update("INSERT INTO " + status + " (" + COLUMNS + ", created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                first.enterpriseId(), first.status().name(), first.statusVersion(), first.statusChangedAt(),
                name(first.pausedBy()), first.exitRequestedAt(), first.coolingOffEndsAt(), now, now);
    }

    /**
     * 把状态从 current 改成 next：库里的状态和版本号还是 current 的才改。并发时只有一个成功。
     *
     * @return 改成了返回 true；状态或版本号已经变了返回 false
     */
    public boolean transit(DownstreamStatus current, DownstreamStatus next, LocalDateTime now) {
        return jdbc.update("UPDATE " + status + " SET status = ?, status_version = ?, status_changed_at = ?, "
                + "paused_by = ?, exit_requested_at = ?, cooling_off_ends_at = ?, updated_at = ? "
                + "WHERE enterprise_id = ? AND status = ? AND status_version = ?",
                next.status().name(), next.statusVersion(), next.statusChangedAt(), name(next.pausedBy()),
                next.exitRequestedAt(), next.coolingOffEndsAt(), now, current.enterpriseId(),
                current.status().name(), current.statusVersion()) == 1;
    }

    /** 冷静期已经到了、还在退出冷静期里的企业，按企业标识从小到大，最多 limit 家。 */
    public List<Long> findDueExits(LocalDateTime now, int limit) {
        return jdbc.queryForList(dueExitsSql(), Long.class, now, limit);
    }

    /** 查询用的语句，给执行计划的自检用。 */
    String findSql() {
        return "SELECT " + COLUMNS + " FROM " + status + " WHERE enterprise_id = ?";
    }

    String dueExitsSql() {
        return "SELECT enterprise_id FROM " + status + " WHERE status = 'EXITING' AND cooling_off_ends_at <= ? "
                + "ORDER BY enterprise_id LIMIT ?";
    }

    private static String name(Enum<?> value) {
        return value == null ? null : value.name();
    }
}
