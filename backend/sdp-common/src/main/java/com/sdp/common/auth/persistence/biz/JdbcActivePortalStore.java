package com.sdp.common.auth.persistence.biz;

import com.sdp.common.auth.ActivePortalStore;
import com.sdp.common.context.PortalSide;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 把“现在在哪一端”存在业务库的 identity_active_portal 表里，一个账号一行，按主键读写。
 *
 * <p>三个有页面接口的应用都读这张表；只有业务后台（切换身份的接口在那里）写，上游、下游两个应用的数据库账号只有读的权限。
 */
public final class JdbcActivePortalStore implements ActivePortalStore {

    public static final String DEFAULT_TABLE = "identity_active_portal";

    private final JdbcTemplate jdbcTemplate;
    private final String selectSql;
    private final String upsertSql;

    public JdbcActivePortalStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, DEFAULT_TABLE);
    }

    /** 表名可以换，只是为了测试时用临时表，不动正式的表。 */
    JdbcActivePortalStore(JdbcTemplate bizJdbcTemplate, String table) {
        if (!table.matches("[a-z][a-z0-9_]*")) {
            throw new IllegalArgumentException("表名不合法");
        }
        this.jdbcTemplate = bizJdbcTemplate;
        this.selectSql = "SELECT side FROM " + table + " WHERE enterprise_id = ? AND user_id = ?";
        this.upsertSql = "INSERT INTO " + table + " (enterprise_id, user_id, side, updated_at) "
                + "VALUES (?, ?, ?, NOW(3)) ON DUPLICATE KEY UPDATE side = VALUES(side), updated_at = NOW(3)";
    }

    @Override
    public Optional<PortalSide> find(long enterpriseId, long userId) {
        List<String> sides = jdbcTemplate.queryForList(selectSql, String.class, enterpriseId, userId);
        if (sides.isEmpty()) {
            return Optional.empty();
        }
        try {
            return Optional.of(PortalSide.valueOf(sides.get(0)));
        } catch (IllegalArgumentException e) {
            // 表里出现不认识的值时当作没有记录，由调用方落到默认的一端，不因此放宽
            return Optional.empty();
        }
    }

    @Override
    public void save(long enterpriseId, long userId, PortalSide side) {
        if (side == PortalSide.PLATFORM) {
            throw new IllegalArgumentException("只有同时有上游和下游身份的企业账号才需要记当前所在的端");
        }
        jdbcTemplate.update(upsertSql, enterpriseId, userId, side.name());
    }

    /** 查询用的语句，给执行计划的自检用。 */
    String selectSql() {
        return selectSql;
    }
}
