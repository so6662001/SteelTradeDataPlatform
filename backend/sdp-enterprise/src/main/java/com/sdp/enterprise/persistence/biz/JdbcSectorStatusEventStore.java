package com.sdp.enterprise.persistence.biz;

import com.sdp.enterprise.status.SectorStatus;
import com.sdp.enterprise.status.SectorStatusChangedEvent;
import com.sdp.enterprise.status.SectorStatusEventStore;
import com.sdp.enterprise.status.SectorTransition;
import com.sdp.enterprise.status.StatusActorType;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 状态变更事件的发件箱，在业务库的 enterprise_status_event 表里。
 *
 * <p>占用用的是数据库的时钟：几个实例的机器时间不一样时，不会有人提前把别人正在发的事件抢走。
 */
public final class JdbcSectorStatusEventStore implements SectorStatusEventStore {

    public static final String DEFAULT_EVENT = "enterprise_status_event";

    static final String COLUMNS = "enterprise_id, status_version, event_id, transition, from_status, to_status, "
            + "actor_type, paused_by, cooling_off_ends_at, occurred_at";

    static final RowMapper<SectorStatusChangedEvent> MAPPER = (rs, rowNum) -> new SectorStatusChangedEvent(
            rs.getLong("event_id"), rs.getLong("enterprise_id"),
            SectorTransition.valueOf(rs.getString("transition")),
            rs.getString("from_status") == null ? null : SectorStatus.valueOf(rs.getString("from_status")),
            SectorStatus.valueOf(rs.getString("to_status")), rs.getLong("status_version"),
            rs.getObject("occurred_at", LocalDateTime.class), StatusActorType.valueOf(rs.getString("actor_type")),
            rs.getString("paused_by") == null ? null : StatusActorType.valueOf(rs.getString("paused_by")),
            rs.getObject("cooling_off_ends_at", LocalDateTime.class));

    private final JdbcTemplate jdbc;
    private final String event;

    public JdbcSectorStatusEventStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, EnterpriseTables.DEFAULT);
    }

    public JdbcSectorStatusEventStore(JdbcTemplate bizJdbcTemplate, EnterpriseTables tables) {
        this.jdbc = bizJdbcTemplate;
        this.event = tables.event();
    }

    @Override
    public void append(SectorStatusChangedEvent e, Long actorUserId, String reason) {
        jdbc.update("INSERT INTO " + event + " (" + COLUMNS + ", actor_user_id, reason, dispatch_state, "
                + "dispatch_attempts) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, 0)",
                e.enterpriseId(), e.statusVersion(), e.eventId(), e.transition().name(), name(e.fromStatus()),
                e.toStatus().name(), e.actorType().name(), name(e.pausedBy()), e.coolingOffEndsAt(),
                e.occurredAt(), actorUserId, reason);
    }

    @Override
    public List<SectorStatusChangedEvent> pendingOf(long enterpriseId, int limit) {
        return jdbc.query(pendingOfSql(), MAPPER, enterpriseId, limit);
    }

    @Override
    public List<Long> enterprisesWithPending(long afterEnterpriseId, int limit) {
        return jdbc.queryForList(enterprisesWithPendingSql(), Long.class, afterEnterpriseId, limit);
    }

    @Override
    public boolean claim(long enterpriseId, long statusVersion, Duration hold) {
        return jdbc.update("UPDATE " + event + " SET dispatch_attempts = dispatch_attempts + 1, "
                + "claimed_until = DATE_ADD(NOW(3), INTERVAL ? MICROSECOND) "
                + "WHERE enterprise_id = ? AND status_version = ? AND dispatch_state = 0 "
                + "AND (claimed_until IS NULL OR claimed_until <= NOW(3))",
                hold.toMillis() * 1000, enterpriseId, statusVersion) == 1;
    }

    @Override
    public void markDispatched(long enterpriseId, long statusVersion) {
        jdbc.update("UPDATE " + event + " SET dispatch_state = 1, dispatched_at = NOW(3), claimed_until = NULL "
                + "WHERE enterprise_id = ? AND status_version = ? AND dispatch_state = 0", enterpriseId,
                statusVersion);
    }

    @Override
    public void release(long enterpriseId, long statusVersion) {
        jdbc.update("UPDATE " + event + " SET claimed_until = NULL "
                + "WHERE enterprise_id = ? AND status_version = ? AND dispatch_state = 0", enterpriseId,
                statusVersion);
    }

    /** 一家企业的状态变更历史，按版本号从小到大，最多 limit 条。 */
    public List<SectorStatusChangedEvent> historyOf(long enterpriseId, int limit) {
        return jdbc.query(historyOfSql(), MAPPER, enterpriseId, limit);
    }

    /** 查询用的语句，给执行计划的自检用。 */
    String pendingOfSql() {
        return "SELECT " + COLUMNS + " FROM " + event + " WHERE dispatch_state = 0 AND enterprise_id = ? "
                + "ORDER BY enterprise_id, status_version LIMIT ?";
    }

    String enterprisesWithPendingSql() {
        return "SELECT DISTINCT enterprise_id FROM " + event + " WHERE dispatch_state = 0 AND enterprise_id > ? "
                + "ORDER BY enterprise_id LIMIT ?";
    }

    String historyOfSql() {
        return "SELECT " + COLUMNS + " FROM " + event + " WHERE enterprise_id = ? ORDER BY status_version LIMIT ?";
    }

    private static String name(Enum<?> value) {
        return value == null ? null : value.name();
    }
}
