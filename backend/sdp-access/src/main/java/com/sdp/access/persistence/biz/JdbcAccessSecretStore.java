package com.sdp.access.persistence.biz;

import com.sdp.access.AccessEnv;
import com.sdp.access.AccessSecret;
import com.sdp.access.AccessSecretStatus;
import com.sdp.access.AccessSecretVault.Sealed;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 密钥表 access_app_secret 的存取。表里没有明文，只有主密钥加密后的密文；失效的密钥连密文也清掉。
 *
 * <p>读密文的只有 {@link #liveSealed}（给验签用），别的查询都不取密文那一列。
 */
public final class JdbcAccessSecretStore {

    public static final String DEFAULT_SECRET = "access_app_secret";

    private static final String META = "secret_id, app_id, secret_seq, status, secret_tail, expires_at, retire_at, "
            + "created_at";

    private static final RowMapper<AccessSecret> MAPPER = (rs, rowNum) -> new AccessSecret(rs.getLong("secret_id"),
            rs.getLong("app_id"), rs.getInt("secret_seq"), AccessSecretStatus.valueOf(rs.getString("status")),
            rs.getString("secret_tail"), rs.getObject("expires_at", LocalDateTime.class),
            rs.getObject("retire_at", LocalDateTime.class), rs.getObject("created_at", LocalDateTime.class));

    private static final RowMapper<SealedSecret> SEALED_MAPPER = (rs, rowNum) -> new SealedSecret(
            MAPPER.mapRow(rs, rowNum), new Sealed(rs.getString("master_key_id"), rs.getBytes("secret_cipher")));

    private final JdbcTemplate jdbcTemplate;
    private final String insertSql;
    private final String listByAppSql;
    private final String activeSql;
    private final String activeAllSql;
    private final String liveSealedSql;
    private final String startRetiringSql;
    private final String retireSql;

    public JdbcAccessSecretStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, AccessTables.DEFAULT);
    }

    public JdbcAccessSecretStore(JdbcTemplate bizJdbcTemplate, AccessTables tables) {
        this.jdbcTemplate = bizJdbcTemplate;
        String secret = tables.secret();
        this.insertSql = "INSERT INTO " + secret + " (secret_id, app_id, enterprise_id, env, secret_seq, status, "
                + "secret_cipher, master_key_id, secret_tail, expires_at, retire_at, retired_at, created_by, "
                + "created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, NULL, ?, ?, ?)";
        this.listByAppSql = "SELECT " + META + " FROM " + secret + " WHERE app_id = ? ORDER BY secret_seq DESC";
        this.activeSql = "SELECT " + META + " FROM " + secret
                + " WHERE enterprise_id = ? AND env = ? AND status = 'ACTIVE'";
        this.activeAllSql = "SELECT " + META + " FROM " + secret + " WHERE enterprise_id = ? AND status = 'ACTIVE'";
        this.liveSealedSql = "SELECT " + META + ", master_key_id, secret_cipher FROM " + secret
                + " WHERE app_id = ? AND status IN ('ACTIVE', 'RETIRING') ORDER BY secret_seq DESC";
        this.startRetiringSql = "UPDATE " + secret + " SET status = 'RETIRING', retire_at = ?, updated_at = ? "
                + "WHERE app_id = ? AND secret_id = ? AND status = 'ACTIVE'";
        this.retireSql = "UPDATE " + secret + " SET status = 'RETIRED', secret_cipher = NULL, master_key_id = NULL, "
                + "retired_at = ?, updated_at = ? WHERE app_id = ? AND status = 'RETIRING'";
    }

    /** 一把密钥和它的密文。 */
    public record SealedSecret(AccessSecret secret, Sealed sealed) {
    }

    /** 插入一把现行的密钥。 */
    public void insert(AccessSecret secret, long enterpriseId, AccessEnv env, Sealed sealed, long createdBy) {
        jdbcTemplate.update(insertSql, secret.secretId(), secret.appId(), enterpriseId, env.name(), secret.seq(),
                secret.status().name(), sealed.cipher(), sealed.masterKeyId(), secret.tail(), secret.expiresAt(),
                createdBy, secret.createdAt(), secret.createdAt());
    }

    /** 一个应用的全部密钥（不带密文），新的在前。 */
    public List<AccessSecret> listByApp(long appId) {
        return jdbcTemplate.query(listByAppSql, MAPPER, appId);
    }

    /** 一家企业在一个环境里各应用现行的密钥（不带密文）。 */
    public List<AccessSecret> active(long enterpriseId, AccessEnv env) {
        return jdbcTemplate.query(activeSql, MAPPER, enterpriseId, env.name());
    }

    /** 一家企业两个环境里各应用现行的密钥（不带密文）。 */
    public List<AccessSecret> activeAll(long enterpriseId) {
        return jdbcTemplate.query(activeAllSql, MAPPER, enterpriseId);
    }

    /** 一个应用还没失效的密钥和密文（现行的，加上并行期里的旧密钥），新的在前。只给验签用。 */
    public List<SealedSecret> liveSealed(long appId) {
        return jdbcTemplate.query(liveSealedSql, SEALED_MAPPER, appId);
    }

    /**
     * 轮换时把现行的密钥放进并行期：到 retireAt 失效。
     *
     * @return 改了没有；这把密钥已经不是现行的了返回 false
     */
    public boolean startRetiring(long appId, long secretId, LocalDateTime retireAt, LocalDateTime now) {
        return jdbcTemplate.update(startRetiringSql, retireAt, now, appId, secretId) == 1;
    }

    /**
     * 让一个应用并行期里的旧密钥失效，同时把密文清掉。
     *
     * @return 失效了几把
     */
    public int retire(long appId, LocalDateTime now) {
        return jdbcTemplate.update(retireSql, now, now, appId);
    }

    /** 给执行计划的自检用。 */
    String activeSql() {
        return activeSql;
    }

    String liveSealedSql() {
        return liveSealedSql;
    }
}
