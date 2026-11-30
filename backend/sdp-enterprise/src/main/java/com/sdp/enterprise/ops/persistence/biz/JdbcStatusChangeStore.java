package com.sdp.enterprise.ops.persistence.biz;

import com.sdp.common.paging.KeysetCursor;
import com.sdp.common.paging.KeysetPage;
import com.sdp.common.paging.KeysetSpec;
import com.sdp.enterprise.ops.StatusChange;
import com.sdp.enterprise.status.SectorStatus;
import com.sdp.enterprise.status.SectorTransition;
import com.sdp.enterprise.status.StatusActorType;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 一家企业的板块状态变更记录，读的是状态变更事件表（enterprise_status_event，T-M1-07 建的）。只读。
 *
 * <p>单独写在这里，是因为 T-M1-07 的事件存取对象读出来的是要发给订阅方的事件，不带操作人和依据（那两样不随事件发出去）；
 * 运营后台要看的正是这两样。
 */
public final class JdbcStatusChangeStore {

    /** 正式的表名。SQL 守卫按这个常量认下面语句里的表（字段 event）。 */
    public static final String DEFAULT_EVENT = "enterprise_status_event";

    static final String COLUMNS = "enterprise_id, status_version, transition, from_status, to_status, actor_type, "
            + "actor_user_id, reason, occurred_at";

    static final RowMapper<StatusChange> MAPPER = (rs, rowNum) -> new StatusChange(rs.getLong("enterprise_id"),
            rs.getLong("status_version"), SectorTransition.valueOf(rs.getString("transition")),
            rs.getString("from_status") == null ? null : SectorStatus.valueOf(rs.getString("from_status")),
            SectorStatus.valueOf(rs.getString("to_status")), StatusActorType.valueOf(rs.getString("actor_type")),
            rs.getObject("actor_user_id", Long.class), rs.getString("reason"),
            rs.getObject("occurred_at", LocalDateTime.class));

    /** 版本号从大到小：新的在前。接在企业标识后面正好是主键，每一页是一次主键范围扫描。 */
    private static final KeysetSpec NEWEST_FIRST = KeysetSpec.descending("status_version");

    private final JdbcTemplate jdbc;
    private final String event;

    public JdbcStatusChangeStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, EnterpriseOpsTables.DEFAULT);
    }

    public JdbcStatusChangeStore(JdbcTemplate bizJdbcTemplate, EnterpriseOpsTables tables) {
        this.jdbc = bizJdbcTemplate;
        this.event = tables.event();
    }

    /** 一家企业的状态变更记录，新的在前，键集翻页。游标不合法报 2003。 */
    public KeysetPage<StatusChange> page(long enterpriseId, String cursor, int pageSize) {
        List<Object> args = new ArrayList<>();
        args.add(enterpriseId);
        if (cursor != null) {
            args.addAll(KeysetCursor.decode(cursor, Long.class));
        }
        List<StatusChange> rows = jdbc.query(pageSql(cursor != null, pageSize), MAPPER, args.toArray());
        return NEWEST_FIRST.page(rows, pageSize, row -> List.of(row.statusVersion()));
    }

    /** 查询用的语句，给执行计划的自检用。 */
    String pageSql(boolean afterCursor, int pageSize) {
        return "SELECT " + COLUMNS + " FROM " + event + " WHERE enterprise_id = ?"
                + (afterCursor ? " AND " + NEWEST_FIRST.predicate() : "")
                + " ORDER BY " + NEWEST_FIRST.orderBy() + " LIMIT " + NEWEST_FIRST.fetchSize(pageSize);
    }
}
