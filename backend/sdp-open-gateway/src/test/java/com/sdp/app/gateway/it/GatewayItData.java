package com.sdp.app.gateway.it;

import com.sdp.access.AccessEnv;
import com.sdp.access.AccessKeyGenerator;
import com.sdp.access.AccessSecretPlain;
import com.sdp.access.AccessSecretVault;
import com.sdp.access.AccessSecretVault.Sealed;
import com.sdp.access.gateway.AccessSignature;
import com.sdp.common.app.SdpDatabase;
import com.sdp.testsupport.env.SdpTestEnv;
import com.zaxxer.hikari.HikariDataSource;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 网关集成测试往业务库正式表里放的数据：接入应用、密钥、企业的板块状态、限流配额。
 *
 * <p>用迁移账号写（网关自己的账号是只读的）。企业标识只用 6C 线专用的 9635000 至 9639999，每个测试类用其中一小段；
 * 开始前和结束后把这一小段企业的行删掉，别的行不碰。一个测试类最多写几十行。
 * 密钥是当场随机生成的，用测试环境的本地主密钥加密后存进去，和下游经销端创建应用时存的是一个格式。
 */
public final class GatewayItData implements AutoCloseable {

    private static final long LINE_FIRST = 9_635_000L;
    private static final long LINE_LAST = 9_639_999L;

    private final long first;
    private final long last;
    private final HikariDataSource dataSource;
    private final JdbcTemplate admin;
    private final AccessSecretVault vault;
    private final AccessKeyGenerator generator = new AccessKeyGenerator();
    private final AtomicLong sequence = new AtomicLong();
    private final Set<Long> used = new TreeSet<>();

    /** 一个接入应用和它的密钥明文。 */
    public record App(long appId, long secretId, String appKey, long enterpriseId, AccessEnv env, String sourceSystem,
                      String secret) {

        /** 给一次请求算好四个签名用的请求头。 */
        public Map<String, String> sign(String method, String pathWithQuery, byte[] body, long timestamp, String nonce) {
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("X-App-Key", appKey);
            headers.put("X-Timestamp", String.valueOf(timestamp));
            headers.put("X-Nonce", nonce);
            headers.put("X-Signature", AccessSignature.sign(
                    AccessSignature.keyOf(secret.getBytes(StandardCharsets.UTF_8)),
                    AccessSignature.signingString(method, pathWithQuery, String.valueOf(timestamp), nonce,
                            body == null ? new byte[0] : body)));
            return headers;
        }

        @Override
        public String toString() {
            return "App{" + appKey + "}";
        }
    }

    /**
     * @param first 这个测试类用的企业标识从哪个开始
     * @param last  到哪个为止（含）
     * @param vault 加密密钥用的保管箱，要和被测的网关用同一把主密钥
     */
    public GatewayItData(long first, long last, AccessSecretVault vault) {
        if (first < LINE_FIRST || last > LINE_LAST || last < first || last - first > 200) {
            throw new IllegalArgumentException("企业标识只能用 9635000 至 9639999 里的一小段");
        }
        SdpTestEnv env = SdpTestEnv.get();
        env.requireUp();
        this.first = first;
        this.last = last;
        this.vault = vault;
        this.dataSource = new HikariDataSource();
        dataSource.setJdbcUrl(env.tidbUrl(SdpDatabase.BIZ));
        dataSource.setUsername(env.tidbAdminAccount());
        dataSource.setPassword(env.tidbPassword(env.tidbAdminAccount()));
        dataSource.setMaximumPoolSize(2);
        dataSource.setMinimumIdle(0);
        dataSource.setPoolName("it-gw-admin");
        dataSource.addDataSourceProperty("characterEncoding", "UTF-8");
        dataSource.addDataSourceProperty("connectionTimeZone", "Asia/Shanghai");
        dataSource.addDataSourceProperty("forceConnectionTimeZoneToSession", "true");
        this.admin = new JdbcTemplate(dataSource);
        deleteOwnRows();
    }

    public JdbcTemplate admin() {
        return admin;
    }

    private void own(long enterpriseId) {
        if (enterpriseId < first || enterpriseId > last) {
            throw new IllegalArgumentException("企业 " + enterpriseId + " 不在这个测试类的范围 " + first + " 至 " + last);
        }
        used.add(enterpriseId);
    }

    /** 建一个启用的应用和一把现行的密钥（有效期一年）。企业的板块状态要另外用 {@link #status} 放。 */
    public App app(long enterpriseId, AccessEnv env) {
        return app(enterpriseId, env, LocalDateTime.now().plusYears(1));
    }

    public App app(long enterpriseId, AccessEnv env, LocalDateTime secretExpiresAt) {
        own(enterpriseId);
        long n = sequence.incrementAndGet();
        long appId = enterpriseId * 1000 + n;
        long secretId = enterpriseId * 1000 + 500 + n;
        String appKey = generator.newAppKey(env);
        String sourceSystem = "IT-GW-" + n;
        AccessSecretPlain secret = generator.newSecret(env);
        Sealed sealed = vault.seal(enterpriseId, secretId, 1, secret);
        admin.update("INSERT INTO access_app (app_id, enterprise_id, env, app_key, app_name, source_system, "
                + "source_system_name, status, ip_whitelist_enabled, ip_whitelist, rotation_ends_at, disabled_by, "
                + "app_version, created_by, created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, '网关集成测试的应用', ?, '测试系统', 'ENABLED', 0, '', NULL, NULL, 1, 1, NOW(3), NOW(3))",
                appId, enterpriseId, env.name(), appKey, sourceSystem);
        admin.update("INSERT INTO access_app_secret (secret_id, app_id, enterprise_id, env, secret_seq, status, "
                + "secret_cipher, master_key_id, secret_tail, expires_at, retire_at, retired_at, created_by, "
                + "created_at, updated_at) VALUES (?, ?, ?, ?, 1, 'ACTIVE', ?, ?, ?, ?, NULL, NULL, 1, NOW(3), NOW(3))",
                secretId, appId, enterpriseId, env.name(), sealed.cipher(), sealed.masterKeyId(), secret.tail(),
                secretExpiresAt);
        return new App(appId, secretId, appKey, enterpriseId, env, sourceSystem, secret.reveal());
    }

    /** 停用或启用，版本号加 1（和正式的代码改状态时一样）。 */
    public void appStatus(App app, String status) {
        admin.update("UPDATE access_app SET status = ?, app_version = app_version + 1, updated_at = NOW(3) "
                + "WHERE app_id = ?", status, app.appId());
    }

    /** 只改状态、不动版本号。正式的代码不会这样改，只用来证明网关的缓存是按版本号失效的。 */
    public void appStatusWithoutVersionBump(App app, String status) {
        admin.update("UPDATE access_app SET status = ? WHERE app_id = ?", status, app.appId());
    }

    /** 开白名单，版本号加 1。 */
    public void whitelist(App app, String entries) {
        admin.update("UPDATE access_app SET ip_whitelist_enabled = 1, ip_whitelist = ?, app_version = app_version + 1, "
                + "updated_at = NOW(3) WHERE app_id = ?", entries, app.appId());
    }

    /** 放上或者改掉一家企业的板块状态。 */
    public void status(long enterpriseId, String status) {
        own(enterpriseId);
        int updated = admin.update("UPDATE enterprise_downstream_status SET status = ?, "
                + "status_version = status_version + 1, status_changed_at = NOW(3), updated_at = NOW(3) "
                + "WHERE enterprise_id = ?", status, enterpriseId);
        if (updated == 0) {
            admin.update("INSERT INTO enterprise_downstream_status (enterprise_id, status, status_version, "
                    + "status_changed_at, paused_by, exit_requested_at, cooling_off_ends_at, created_at, updated_at) "
                    + "VALUES (?, ?, 1, NOW(3), NULL, NULL, NULL, NOW(3), NOW(3))", enterpriseId, status);
        }
    }

    public void removeStatus(long enterpriseId) {
        own(enterpriseId);
        admin.update("DELETE FROM enterprise_downstream_status WHERE enterprise_id = ?", enterpriseId);
    }

    /** 运营给一家企业单独定的配额；哪一项是 null 就是那一项跟随平台默认值。 */
    public void quota(long enterpriseId, Integer ratePerMinute, Integer batchMaxRows) {
        own(enterpriseId);
        admin.update("DELETE FROM enterprise_ingest_quota WHERE enterprise_id = ?", enterpriseId);
        admin.update("INSERT INTO enterprise_ingest_quota (enterprise_id, rate_per_minute, batch_max_rows, "
                + "quota_version, created_at, updated_at) VALUES (?, ?, ?, 1, NOW(3), NOW(3))", enterpriseId,
                ratePerMinute, batchMaxRows);
    }

    /** 删掉这个测试类这一小段企业的行，返回删了多少行。别的企业的行不碰。 */
    public int deleteOwnRows() {
        int deleted = 0;
        for (String table : new String[] {"access_app_secret", "access_app", "enterprise_ingest_quota",
            "enterprise_downstream_status"}) {
            deleted += admin.update("DELETE FROM " + table + " WHERE enterprise_id BETWEEN ? AND ? LIMIT 1000", first,
                    last);
        }
        deleted += admin.update("DELETE FROM access_call_log WHERE enterprise_id BETWEEN ? AND ? "
                + "AND call_date >= '2026-11-01' AND call_date < '2027-03-01' LIMIT 5000", first, last);
        return deleted;
    }

    /** 这一小段企业现在在这几张表里一共还有多少行。 */
    public int ownRows() {
        int rows = 0;
        for (String table : new String[] {"access_app_secret", "access_app", "enterprise_ingest_quota",
            "enterprise_downstream_status"}) {
            rows += admin.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE enterprise_id BETWEEN ? AND ?",
                    Integer.class, first, last);
        }
        return rows;
    }

    @Override
    public void close() {
        try {
            deleteOwnRows();
        } finally {
            dataSource.close();
        }
    }
}
