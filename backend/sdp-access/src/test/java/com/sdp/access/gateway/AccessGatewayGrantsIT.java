package com.sdp.access.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.access.AccessCallLogWriter;
import com.sdp.access.AccessCallRecord;
import com.sdp.access.AccessEnv;
import com.sdp.access.AccessItDb;
import com.sdp.access.AccessKeyGenerator;
import com.sdp.access.AccessSecretPlain;
import com.sdp.access.AccessSecretVault;
import com.sdp.access.AccessSecretVault.Sealed;
import com.sdp.access.AccessTime;
import com.sdp.access.persistence.biz.JdbcAccessAppStore;
import com.sdp.access.persistence.biz.JdbcAccessCallLogStore;
import com.sdp.access.persistence.biz.JdbcAccessSecretStore;
import com.sdp.common.app.SdpApp;
import com.sdp.common.crypto.LocalMasterKeyPort;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.zaxxer.hikari.HikariDataSource;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 核对 T-M2-02 加的三条表级授权，一条不多一条不少：
 * 开放接入网关的账号对应用表、密钥表只能查询（验签要读），调用日志表什么都做不了；
 * 数据处理服务的账号对调用日志表只能插入（替网关落库），应用表、密钥表什么都做不了。
 *
 * <p>用的是正式表。写进去的企业标识是 9635901、9635902（6C 线专用段 9635000 至 9639999 里的），
 * 开始前和结束后都用迁移账号把这两家的行删掉，一共不到十行。
 */
@SdpIntegrationTest
class AccessGatewayGrantsIT {

    private static final long APP_ENTERPRISE = 9_635_901L;
    private static final long LOG_ENTERPRISE = 9_635_902L;
    private static final long APP_ID = 9_635_901_001L;
    private static final long SECRET_ID = 9_635_901_501L;
    private static final String APP_KEY = "hyit9635901grant";

    private static HikariDataSource adminDataSource;
    private static HikariDataSource gatewayDataSource;
    private static HikariDataSource processorDataSource;
    private static JdbcTemplate admin;
    private static JdbcTemplate gateway;
    private static JdbcTemplate processor;

    @BeforeAll
    static void connect() {
        AccessItDb.ENV.requireUp();
        adminDataSource = AccessItDb.dataSource(AccessItDb.ENV.tidbAdminAccount(), 1);
        gatewayDataSource = AccessItDb.dataSource(SdpApp.GATEWAY.transactionalAccount(), 2);
        processorDataSource = AccessItDb.dataSource(SdpApp.PROCESSOR.transactionalAccount(), 2);
        admin = new JdbcTemplate(adminDataSource);
        gateway = new JdbcTemplate(gatewayDataSource);
        processor = new JdbcTemplate(processorDataSource);
        deleteOwnRows();
    }

    @AfterAll
    static void close() {
        try {
            if (admin != null) {
                deleteOwnRows();
            }
        } finally {
            for (HikariDataSource dataSource : new HikariDataSource[] {adminDataSource, gatewayDataSource,
                processorDataSource}) {
                if (dataSource != null) {
                    dataSource.close();
                }
            }
        }
    }

    private static void deleteOwnRows() {
        for (long enterpriseId : new long[] {APP_ENTERPRISE, LOG_ENTERPRISE}) {
            admin.update("DELETE FROM access_call_log WHERE enterprise_id = ? AND call_date >= '2026-11-01' "
                    + "AND call_date < '2027-03-01' LIMIT 1000", enterpriseId);
            admin.update("DELETE FROM access_app_secret WHERE enterprise_id = ? LIMIT 1000", enterpriseId);
            admin.update("DELETE FROM access_app WHERE enterprise_id = ? LIMIT 1000", enterpriseId);
        }
    }

    private static void assertDenied(String what, ThrowingCallable call) {
        assertThatThrownBy(call).as(what).isInstanceOf(DataAccessException.class).rootCause()
                .hasMessageContaining("command denied");
    }

    private static AccessCallLogWriter writer(JdbcTemplate jdbc, HikariDataSource dataSource) {
        return new AccessCallLogWriter(new JdbcAccessCallLogStore(jdbc,
                new TransactionTemplate(new DataSourceTransactionManager(dataSource))), Clock.system(AccessTime.ZONE));
    }

    private static AccessCallRecord record(long seq) {
        return new AccessCallRecord(LOG_ENTERPRISE * 1_000_000 + seq, LOG_ENTERPRISE, AccessEnv.SANDBOX, 1L, "ERP-NC",
                LocalDateTime.of(2026, 12, 1, 9, 0, 0), "GET /ping", null, null, 200, 0, "成功", List.of(), 1,
                "req-grant-" + seq);
    }

    @Test
    void 网关的账号_用给它的两条查询授权_读出应用_解开密钥_验签通过() {
        AccessSecretVault vault = new AccessSecretVault(new LocalMasterKeyPort(AccessItDb.ENV.localMasterKey()));
        AccessSecretPlain secret = new AccessKeyGenerator().newSecret(AccessEnv.PROD);
        Sealed sealed = vault.seal(APP_ENTERPRISE, SECRET_ID, 1, secret);
        admin.update("INSERT INTO access_app (app_id, enterprise_id, env, app_key, app_name, source_system, "
                + "source_system_name, status, ip_whitelist_enabled, ip_whitelist, rotation_ends_at, disabled_by, "
                + "app_version, created_by, created_at, updated_at) VALUES (?, ?, 'PROD', ?, '授权自检的应用', 'ERP-NC', "
                + "'用友 NC', 'ENABLED', 1, '203.0.113.24', NULL, NULL, 4, 1, NOW(3), NOW(3))", APP_ID, APP_ENTERPRISE,
                APP_KEY);
        admin.update("INSERT INTO access_app_secret (secret_id, app_id, enterprise_id, env, secret_seq, status, "
                + "secret_cipher, master_key_id, secret_tail, expires_at, retire_at, retired_at, created_by, "
                + "created_at, updated_at) VALUES (?, ?, ?, 'PROD', 1, 'ACTIVE', ?, ?, ?, '2027-12-01 00:00:00', NULL, "
                + "NULL, 1, NOW(3), NOW(3))", SECRET_ID, APP_ID, APP_ENTERPRISE, sealed.cipher(), sealed.masterKeyId(),
                secret.tail());

        AccessCredentialReader reader = new AccessCredentialReader(new JdbcAccessAppStore(gateway),
                new JdbcAccessSecretStore(gateway), vault, Clock.system(AccessTime.ZONE));
        AccessCredential credential = reader.find(APP_KEY).orElseThrow();

        assertThat(credential.appId()).isEqualTo(APP_ID);
        assertThat(credential.enterpriseId()).isEqualTo(APP_ENTERPRISE);
        assertThat(credential.version()).isEqualTo(4);
        assertThat(credential.ipAllowed("203.0.113.24")).isTrue();
        assertThat(credential.ipAllowed("203.0.113.25")).isFalse();
        assertThat(reader.versionOf(APP_KEY)).contains(4L);
        String signing = AccessSignature.signingString("GET", "/openapi/v1/ping", "1796090400000", "n".repeat(16),
                new byte[0]);
        String signature = AccessSignature.sign(
                AccessSignature.keyOf(secret.reveal().getBytes(StandardCharsets.UTF_8)), signing);
        assertThat(credential.signatureValid(signing, signature, LocalDateTime.of(2026, 12, 1, 10, 0))).isTrue();
        assertThat(reader.find("hyNoSuchApp0000")).isEmpty();
    }

    @Test
    void 网关的账号_应用表和密钥表不能插入_更新_删除_清空() {
        assertDenied("网关插入应用", () -> gateway.update("INSERT INTO access_app (app_id, enterprise_id, env, app_key, "
                + "app_name, source_system, source_system_name, status, app_version, created_by, created_at, "
                + "updated_at) VALUES (9635901999, 9635901, 'PROD', 'hyit9635901deny1', 'x', 'X', 'x', 'ENABLED', 1, 1, "
                + "NOW(3), NOW(3))"));
        assertDenied("网关改应用", () -> gateway.update(
                "UPDATE access_app SET status = 'ENABLED' WHERE app_id = 9635901999"));
        assertDenied("网关删应用", () -> gateway.update("DELETE FROM access_app WHERE app_id = 9635901999"));
        assertDenied("网关改密钥", () -> gateway.update(
                "UPDATE access_app_secret SET status = 'ACTIVE' WHERE secret_id = 9635901999"));
        assertDenied("网关删密钥", () -> gateway.update("DELETE FROM access_app_secret WHERE secret_id = 9635901999"));
        assertDenied("网关插入密钥", () -> gateway.update("INSERT INTO access_app_secret (secret_id, app_id, "
                + "enterprise_id, env, secret_seq, status, secret_tail, expires_at, created_by, created_at, updated_at) "
                + "VALUES (9635901999, 9635901999, 9635901, 'PROD', 1, 'ACTIVE', 'abcd', NOW(3), 1, NOW(3), NOW(3))"));
        assertDenied("网关清空应用", () -> gateway.execute("TRUNCATE TABLE access_app"));
    }

    @Test
    void 网关的账号_调用日志读不了也写不了() {
        assertDenied("网关读调用日志", () -> gateway.queryForList("SELECT enterprise_id FROM access_call_log "
                + "WHERE enterprise_id = 9635902 AND call_date >= '2026-12-01' AND call_date < '2027-01-01'"));
        assertDenied("网关写调用日志", () -> writer(gateway, gatewayDataSource).write(List.of(record(1))));
        assertDenied("网关删调用日志", () -> gateway.update("DELETE FROM access_call_log WHERE enterprise_id = 9635902 "
                + "AND call_date >= '2026-12-01' AND call_date < '2027-01-01' LIMIT 1"));
    }

    @Test
    void 数据处理服务的账号_用给它的插入授权把调用日志写进去_同一条再写一遍报主键冲突() {
        writer(processor, processorDataSource).write(List.of(record(11), record(12)));

        assertThat(admin.queryForObject("SELECT COUNT(*) FROM access_call_log WHERE enterprise_id = ? "
                + "AND call_date = '2026-12-01' AND call_id IN (?, ?)", Long.class, LOG_ENTERPRISE,
                LOG_ENTERPRISE * 1_000_000 + 11, LOG_ENTERPRISE * 1_000_000 + 12)).isEqualTo(2);
        assertThatThrownBy(() -> writer(processor, processorDataSource).write(List.of(record(11))))
                .isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void 数据处理服务的账号_调用日志不能读_改_删_应用和密钥读不了() {
        assertDenied("数据处理服务读调用日志", () -> processor.queryForList("SELECT enterprise_id FROM access_call_log "
                + "WHERE enterprise_id = 9635902 AND call_date >= '2026-12-01' AND call_date < '2027-01-01'"));
        assertDenied("数据处理服务改调用日志", () -> processor.update("UPDATE access_call_log SET success = 1 "
                + "WHERE enterprise_id = 9635902 AND call_date >= '2026-12-01' AND call_date < '2027-01-01'"));
        assertDenied("数据处理服务删调用日志", () -> processor.update("DELETE FROM access_call_log "
                + "WHERE enterprise_id = 9635902 AND call_date >= '2026-12-01' AND call_date < '2027-01-01' LIMIT 1"));
        assertDenied("数据处理服务读应用", () -> processor.queryForList(
                "SELECT app_id FROM access_app WHERE enterprise_id = 9635901"));
        assertDenied("数据处理服务读密钥", () -> processor.queryForList(
                "SELECT secret_id FROM access_app_secret WHERE enterprise_id = 9635901"));
    }

    /** 各账号看自己的授权（迁移账号看不了别人的）。 */
    @Test
    void 库里实际的授权_网关对这三张表正好两条查询_数据处理服务正好一条插入() {
        assertThat(gateway.queryForList("SHOW GRANTS", String.class).stream()
                .filter(line -> line.contains("`access_")).sorted().toList()).containsExactly(
                        "GRANT SELECT ON `sdp_biz`.`access_app_secret` TO 'sdp_gateway'@'%'",
                        "GRANT SELECT ON `sdp_biz`.`access_app` TO 'sdp_gateway'@'%'");
        assertThat(processor.queryForList("SHOW GRANTS", String.class).stream()
                .filter(line -> line.contains("`access_")).toList()).containsExactly(
                        "GRANT INSERT ON `sdp_biz`.`access_call_log` TO 'sdp_processor'@'%'");
    }

    @Test
    void 网关的账号对业务库还是只读_除了发号要用的租约表_没有任何表能写() {
        List<String> writable = gateway.queryForList("SHOW GRANTS", String.class).stream()
                .filter(line -> line.matches(".*\\b(INSERT|UPDATE|DELETE|ALL PRIVILEGES|CREATE|DROP|ALTER)\\b.*"))
                .toList();
        assertThat(writable).containsExactly(
                "GRANT SELECT,INSERT,UPDATE ON `sdp_biz`.`sys_worker_lease` TO 'sdp_gateway'@'%'");
    }
}
