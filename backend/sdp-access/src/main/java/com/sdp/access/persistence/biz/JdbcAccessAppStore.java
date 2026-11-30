package com.sdp.access.persistence.biz;

import com.sdp.access.AccessApp;
import com.sdp.access.AccessAppStatus;
import com.sdp.access.AccessDisabledBy;
import com.sdp.access.AccessEnv;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 接入应用表 access_app 的存取。
 *
 * <p>改状态、改白名单都是带条件的更新（状态和版本号都得是读到的那个），两个人同时改只有一个成功，
 * 每改一次版本号加 1。企业标识由调用方从登录态里取，不从请求里取。
 */
public final class JdbcAccessAppStore {

    public static final String DEFAULT_APP = "access_app";

    private static final String COLUMNS = "app_id, enterprise_id, env, app_key, app_name, source_system, "
            + "source_system_name, status, ip_whitelist_enabled, ip_whitelist, rotation_ends_at, disabled_by, "
            + "app_version, created_at, updated_at";

    private static final RowMapper<AccessApp> MAPPER = (rs, rowNum) -> {
        String whitelist = rs.getString("ip_whitelist");
        String disabledBy = rs.getString("disabled_by");
        return new AccessApp(rs.getLong("app_id"), rs.getLong("enterprise_id"), AccessEnv.valueOf(rs.getString("env")),
                rs.getString("app_key"), rs.getString("app_name"), rs.getString("source_system"),
                rs.getString("source_system_name"), AccessAppStatus.valueOf(rs.getString("status")),
                rs.getInt("ip_whitelist_enabled") == 1,
                whitelist == null || whitelist.isEmpty() ? List.of() : Arrays.asList(whitelist.split(",")),
                rs.getObject("rotation_ends_at", LocalDateTime.class),
                disabledBy == null ? null : AccessDisabledBy.valueOf(disabledBy), rs.getLong("app_version"),
                rs.getObject("created_at", LocalDateTime.class), rs.getObject("updated_at", LocalDateTime.class));
    };

    private final JdbcTemplate jdbcTemplate;
    private final String insertSql;
    private final String findSql;
    private final String findOwnSql;
    private final String findByAppKeySql;
    private final String versionSql;
    private final String listSql;
    private final String listAllSql;
    private final String changeStatusSql;
    private final String updateWhitelistSql;
    private final String dueRotationsSql;

    public JdbcAccessAppStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, AccessTables.DEFAULT);
    }

    public JdbcAccessAppStore(JdbcTemplate bizJdbcTemplate, AccessTables tables) {
        this.jdbcTemplate = bizJdbcTemplate;
        String app = tables.app();
        this.insertSql = "INSERT INTO " + app + " (" + COLUMNS + ", created_by) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        this.findSql = "SELECT " + COLUMNS + " FROM " + app + " WHERE app_id = ?";
        this.findOwnSql = "SELECT " + COLUMNS + " FROM " + app + " WHERE app_id = ? AND enterprise_id = ?";
        this.findByAppKeySql = "SELECT " + COLUMNS + " FROM " + app + " WHERE app_key = ?";
        this.versionSql = "SELECT app_version FROM " + app + " WHERE app_key = ?";
        this.listSql = "SELECT " + COLUMNS + " FROM " + app
                + " WHERE enterprise_id = ? AND env = ? ORDER BY source_system";
        this.listAllSql = "SELECT " + COLUMNS + " FROM " + app
                + " WHERE enterprise_id = ? ORDER BY env, source_system";
        this.changeStatusSql = "UPDATE " + app + " SET status = ?, rotation_ends_at = ?, disabled_by = ?, "
                + "app_version = app_version + 1, updated_at = ? WHERE app_id = ? AND status = ? AND app_version = ?";
        this.updateWhitelistSql = "UPDATE " + app + " SET ip_whitelist_enabled = ?, ip_whitelist = ?, "
                + "app_version = app_version + 1, updated_at = ? WHERE app_id = ? AND app_version = ?";
        this.dueRotationsSql = "SELECT " + COLUMNS + " FROM " + app
                + " WHERE status = 'ROTATING' AND rotation_ends_at <= ? ORDER BY rotation_ends_at LIMIT ?";
    }

    /** 插入一个应用。应用标识或者“企业、环境、来源系统”重复时抛 DuplicateKeyException。 */
    public void insert(AccessApp app, long createdBy) {
        jdbcTemplate.update(insertSql, app.appId(), app.enterpriseId(), app.env().name(), app.appKey(), app.name(),
                app.sourceSystem(), app.sourceSystemName(), app.status().name(), app.whitelistEnabled() ? 1 : 0,
                String.join(",", app.whitelist()), app.rotationEndsAt(),
                app.disabledBy() == null ? null : app.disabledBy().name(), app.version(), app.createdAt(),
                app.updatedAt(), createdBy);
    }

    /** 按内部标识找，不看是哪家企业的。只给平台运营和系统任务用。 */
    public Optional<AccessApp> find(long appId) {
        return jdbcTemplate.query(findSql, MAPPER, appId).stream().findFirst();
    }

    /** 找这家企业自己的应用；别家的应用找不到。 */
    public Optional<AccessApp> findOwn(long enterpriseId, long appId) {
        return jdbcTemplate.query(findOwnSql, MAPPER, appId, enterpriseId).stream().findFirst();
    }

    /** 按应用标识找。给网关验签用。 */
    public Optional<AccessApp> findByAppKey(String appKey) {
        return jdbcTemplate.query(findByAppKeySql, MAPPER, appKey).stream().findFirst();
    }

    /** 应用现在的版本号；没有这个应用为空。给网关判断缓存要不要重读。 */
    public Optional<Long> versionOf(String appKey) {
        return jdbcTemplate.queryForList(versionSql, Long.class, appKey).stream().findFirst();
    }

    /** 一家企业在一个环境里的应用，按来源系统编码排。 */
    public List<AccessApp> list(long enterpriseId, AccessEnv env) {
        return jdbcTemplate.query(listSql, MAPPER, enterpriseId, env.name());
    }

    /** 一家企业两个环境里的全部应用。 */
    public List<AccessApp> listAll(long enterpriseId) {
        return jdbcTemplate.query(listAllSql, MAPPER, enterpriseId);
    }

    /**
     * 改状态。只有库里的状态和版本号还是读到的那个才改。
     *
     * @return 改了没有
     */
    public boolean changeStatus(AccessApp current, AccessAppStatus to, LocalDateTime rotationEndsAt,
            AccessDisabledBy disabledBy, LocalDateTime now) {
        return jdbcTemplate.update(changeStatusSql, to.name(), rotationEndsAt,
                disabledBy == null ? null : disabledBy.name(), now, current.appId(), current.status().name(),
                current.version()) == 1;
    }

    /**
     * 改 IP 白名单。只有库里的版本号还是读到的那个才改。
     *
     * @return 改了没有
     */
    public boolean updateWhitelist(AccessApp current, boolean enabled, List<String> entries, LocalDateTime now) {
        return jdbcTemplate.update(updateWhitelistSql, enabled ? 1 : 0, String.join(",", entries), now,
                current.appId(), current.version()) == 1;
    }

    /** 并行期已经到了、还停在轮换中的应用，先到期的在前。 */
    public List<AccessApp> dueRotations(LocalDateTime now, int limit) {
        return jdbcTemplate.query(dueRotationsSql, MAPPER, now, limit);
    }

    /** 给执行计划的自检用。 */
    String findByAppKeySql() {
        return findByAppKeySql;
    }

    String listSql() {
        return listSql;
    }

    String dueRotationsSql() {
        return dueRotationsSql;
    }
}
