package com.sdp.enterprise.persistence.biz;

import com.sdp.enterprise.EnterpriseProfile;
import com.sdp.enterprise.EnterpriseSource;
import com.sdp.enterprise.EnterpriseType;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 企业板块档案的读写。都是按主键或唯一键的点查、点写。
 */
public final class JdbcEnterpriseStore {

    public static final String DEFAULT_ENTERPRISE = "enterprise";

    static final String COLUMNS = "enterprise_id, name, credit_code, upstream_identity, downstream_identity, "
            + "enterprise_type, source, joined_at, certified_at, cert_synced_at, profile_version";

    static final RowMapper<EnterpriseProfile> MAPPER = (rs, rowNum) -> new EnterpriseProfile(
            rs.getLong("enterprise_id"), rs.getString("name"), rs.getString("credit_code"),
            rs.getInt("upstream_identity") == 1, rs.getInt("downstream_identity") == 1,
            EnterpriseType.valueOf(rs.getString("enterprise_type")),
            rs.getString("source") == null ? null : EnterpriseSource.valueOf(rs.getString("source")),
            rs.getObject("joined_at", LocalDateTime.class), rs.getObject("certified_at", LocalDateTime.class),
            rs.getObject("cert_synced_at", LocalDateTime.class), rs.getLong("profile_version"));

    /** 一次按标识取档案最多取多少家，调用方要多取就分批。 */
    public static final int MAX_IDS = 200;

    private final JdbcTemplate jdbc;
    private final String enterprise;

    public JdbcEnterpriseStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, EnterpriseTables.DEFAULT);
    }

    public JdbcEnterpriseStore(JdbcTemplate bizJdbcTemplate, EnterpriseTables tables) {
        this.jdbc = bizJdbcTemplate;
        this.enterprise = tables.enterprise();
    }

    public Optional<EnterpriseProfile> find(long enterpriseId) {
        return jdbc.query(findSql(), MAPPER, enterpriseId).stream().findFirst();
    }

    public Optional<EnterpriseProfile> findByCreditCode(String creditCode) {
        return jdbc.query(findByCreditCodeSql(), MAPPER, creditCode).stream().findFirst();
    }

    /** 按一组企业标识取档案，顺序不保证。 */
    public List<EnterpriseProfile> findByIds(Collection<Long> enterpriseIds) {
        if (enterpriseIds.isEmpty()) {
            return List.of();
        }
        if (enterpriseIds.size() > MAX_IDS) {
            throw new IllegalArgumentException("一次最多取 " + MAX_IDS + " 家企业的档案");
        }
        return jdbc.query(findByIdsSql(enterpriseIds.size()), MAPPER, new ArrayList<>(enterpriseIds).toArray());
    }

    /**
     * 名称以 prefix 开头的企业，按（名称，企业标识）从小到大，最多 limit 家。不分身份，调用方自己筛。
     *
     * @param prefix    名称的开头，不能为空；里面的 % 和 _ 按字面匹配
     * @param afterName 从哪里接着取（上一批最后一家的名称）；第一批传 null
     * @param afterId   上一批最后一家的企业标识；第一批不用
     */
    public List<EnterpriseProfile> pageByNamePrefix(String prefix, String afterName, long afterId, int limit) {
        String pattern = likePrefix(prefix);
        if (afterName == null) {
            return jdbc.query(nameFirstPageSql(), MAPPER, pattern, limit);
        }
        return jdbc.query(nameNextPageSql(), MAPPER, pattern, afterName, afterName, afterName, afterId, limit);
    }

    /** LIKE 的前缀模式：反斜杠、%、_ 前面加反斜杠，后面接 %。 */
    static String likePrefix(String prefix) {
        return prefix.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
    }

    /**
     * 在事务里把这几家企业的档案行锁住（按企业标识从小到大锁，两个事务不会互相等）。
     * 给企业建购买主体、改它的归并关系、改以它为本部的购买主体，都先拿它的这把锁，这些事就排着队来。
     *
     * @return 其中有档案的企业
     */
    public Set<Long> lock(Collection<Long> enterpriseIds) {
        Set<Long> existing = new TreeSet<>();
        for (long enterpriseId : new TreeSet<>(enterpriseIds)) {
            existing.addAll(jdbc.queryForList("SELECT enterprise_id FROM " + enterprise
                    + " WHERE enterprise_id = ? FOR UPDATE", Long.class, enterpriseId));
        }
        return existing;
    }

    /** 加锁读一家企业的档案：看到的是最新的已提交数据，并把这一行锁到事务结束。 */
    public Optional<EnterpriseProfile> findForUpdate(long enterpriseId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM " + enterprise + " WHERE enterprise_id = ? FOR UPDATE", MAPPER,
                enterpriseId).stream().findFirst();
    }

    /** 新建档案。企业标识或统一社会信用代码已经有了，抛 DuplicateKeyException。 */
    public void insert(EnterpriseProfile profile, LocalDateTime now) {
        jdbc.update("INSERT INTO " + enterprise + " (" + COLUMNS + ", created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                profile.enterpriseId(), profile.name(), profile.creditCode(), profile.upstream() ? 1 : 0,
                profile.downstream() ? 1 : 0, profile.enterpriseType().name(),
                profile.source() == null ? null : profile.source().name(), profile.joinedAt(),
                profile.certifiedAt(), profile.certSyncedAt(), profile.profileVersion(), now, now);
    }

    /**
     * 按版本号做条件更新档案：库里的版本号还是 expectedVersion 才更新，并把版本号加 1。
     *
     * @return 更新成了返回 true；版本号已经变了返回 false
     */
    public boolean update(EnterpriseProfile next, long expectedVersion, LocalDateTime now) {
        return jdbc.update("UPDATE " + enterprise + " SET name = ?, credit_code = ?, upstream_identity = ?, "
                + "downstream_identity = ?, enterprise_type = ?, source = ?, certified_at = ?, cert_synced_at = ?, "
                + "profile_version = ?, updated_at = ? WHERE enterprise_id = ? AND profile_version = ?",
                next.name(), next.creditCode(), next.upstream() ? 1 : 0, next.downstream() ? 1 : 0,
                next.enterpriseType().name(), next.source() == null ? null : next.source().name(),
                next.certifiedAt(), next.certSyncedAt(), expectedVersion + 1, now, next.enterpriseId(),
                expectedVersion) == 1;
    }

    /** 查询用的语句，给执行计划的自检用。 */
    String findSql() {
        return "SELECT " + COLUMNS + " FROM " + enterprise + " WHERE enterprise_id = ?";
    }

    String findByCreditCodeSql() {
        return "SELECT " + COLUMNS + " FROM " + enterprise + " WHERE credit_code = ?";
    }

    String findByIdsSql(int count) {
        return "SELECT " + COLUMNS + " FROM " + enterprise + " WHERE enterprise_id IN ("
                + "?, ".repeat(count - 1) + "?)";
    }

    String nameFirstPageSql() {
        return "SELECT " + COLUMNS + " FROM " + enterprise + " WHERE name LIKE ? ORDER BY name, enterprise_id LIMIT ?";
    }

    /**
     * 接着往下取。“名称不小于上一批最后一家的名称”单独写一个条件，名称索引的扫描就从那里开始，
     * 不会从前缀的开头重新扫一遍。
     */
    String nameNextPageSql() {
        return "SELECT " + COLUMNS + " FROM " + enterprise + " WHERE name LIKE ? AND name >= ? "
                + "AND (name > ? OR (name = ? AND enterprise_id > ?)) ORDER BY name, enterprise_id LIMIT ?";
    }
}
