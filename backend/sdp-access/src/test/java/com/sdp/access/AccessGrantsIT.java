package com.sdp.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.access.AccessAppService.Issued;
import com.sdp.access.AccessTestKit.TestClock;
import com.sdp.access.AccessTestKit.TestIds;
import com.sdp.access.persistence.biz.JdbcAccessAppStore;
import com.sdp.access.persistence.biz.JdbcAccessCallLogStore;
import com.sdp.access.persistence.biz.JdbcAccessSecretStore;
import com.sdp.common.app.SdpApp;
import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditActors;
import com.sdp.common.crypto.LocalMasterKeyPort;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.zaxxer.hikari.HikariDataSource;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 核对 T-M2-01 加的表级授权，一条不多一条不少：
 * 下游业务服务的账号对应用表、密钥表能查询、插入、更新，对调用日志只能查询，三张表都不能删除；
 * 上游查询服务的账号这三张表一张都读不了；开放接入网关的账号只读得了应用和密钥（T-M2-02 加的，这里的断言跟着改了）。
 *
 * <p>用的是正式表（迁移 V170 至 V172 建的）。写进去的企业标识是 9615301 至 9615303（测试专用段 9615000 至 9619999 里的），
 * 开始前和结束后都用迁移账号把这几家的行删掉，最多几十行。
 */
@SdpIntegrationTest
class AccessGrantsIT {

    private static final long FIRST = 9_615_301L;
    private static final long LAST = 9_615_303L;
    private static final List<String> TABLES = List.of(JdbcAccessAppStore.DEFAULT_APP,
            JdbcAccessSecretStore.DEFAULT_SECRET, JdbcAccessCallLogStore.DEFAULT_LOG);

    private static HikariDataSource adminDataSource;
    private static HikariDataSource downstreamDataSource;
    private static HikariDataSource upstreamDataSource;
    private static HikariDataSource gatewayDataSource;
    private static HikariDataSource bizDataSource;
    private static JdbcTemplate admin;
    private static JdbcTemplate downstream;
    private static JdbcTemplate upstream;
    private static JdbcTemplate gateway;
    private static JdbcTemplate biz;

    @BeforeAll
    static void connect() {
        AccessItDb.ENV.requireUp();
        adminDataSource = AccessItDb.dataSource(AccessItDb.ENV.tidbAdminAccount(), 1);
        downstreamDataSource = AccessItDb.dataSource(SdpApp.DOWNSTREAM_API.transactionalAccount(), 2);
        upstreamDataSource = AccessItDb.dataSource(SdpApp.UPSTREAM_API.transactionalAccount(), 1);
        gatewayDataSource = AccessItDb.dataSource(SdpApp.GATEWAY.transactionalAccount(), 1);
        bizDataSource = AccessItDb.dataSource(SdpApp.BIZ_API.transactionalAccount(), 2);
        admin = new JdbcTemplate(adminDataSource);
        downstream = new JdbcTemplate(downstreamDataSource);
        upstream = new JdbcTemplate(upstreamDataSource);
        gateway = new JdbcTemplate(gatewayDataSource);
        biz = new JdbcTemplate(bizDataSource);
        deleteOwnRows();
    }

    @AfterAll
    static void close() {
        try {
            if (admin != null) {
                deleteOwnRows();
            }
        } finally {
            for (HikariDataSource dataSource : List.of(adminDataSource, downstreamDataSource, upstreamDataSource,
                    gatewayDataSource, bizDataSource)) {
                if (dataSource != null) {
                    dataSource.close();
                }
            }
        }
    }

    /** 删掉这个测试自己的几家企业的行（最多几十行），别的行不碰。 */
    private static void deleteOwnRows() {
        for (long enterpriseId = FIRST; enterpriseId <= LAST; enterpriseId++) {
            admin.update("DELETE FROM access_call_log WHERE enterprise_id = ? AND call_date >= '2026-11-01' "
                    + "AND call_date < '2027-03-01' LIMIT 1000", enterpriseId);
            admin.update("DELETE FROM access_app_secret WHERE enterprise_id = ? LIMIT 1000", enterpriseId);
            admin.update("DELETE FROM access_app WHERE enterprise_id = ? LIMIT 1000", enterpriseId);
        }
    }

    /** 读一行的一列。不能用 SELECT COUNT(*) 来试：这个版本的 TiDB 对不引用任何列的计数不检查表级权限。 */
    private static String firstRowSql(String table) {
        String more = table.equals(JdbcAccessCallLogStore.DEFAULT_LOG)
                ? " AND call_date >= '2026-11-01' AND call_date < '2026-12-01'" : "";
        return "SELECT enterprise_id FROM " + table + " WHERE enterprise_id = 9615399" + more;
    }

    private static void assertDenied(String what, ThrowingCallable call) {
        assertThatThrownBy(call).as(what).isInstanceOf(DataAccessException.class).rootCause()
                .hasMessageContaining("command denied");
    }

    private static AccessSecretVault vault() {
        byte[] masterKey = new byte[32];
        Arrays.fill(masterKey, (byte) 9);
        return new AccessSecretVault(new LocalMasterKeyPort(java.util.Base64.getEncoder().encodeToString(masterKey)));
    }

    @Test
    void 下游业务服务的账号_用给它的授权把创建_轮换_白名单_停用_启用_看日志走通() {
        long enterpriseId = FIRST;
        TestClock clock = new TestClock(Instant.parse("2026-11-30T02:00:00Z"));
        InMemoryAuditLogger audit = new InMemoryAuditLogger();
        TransactionTemplate tx = new TransactionTemplate(new DataSourceTransactionManager(downstreamDataSource));
        JdbcAccessAppStore apps = new JdbcAccessAppStore(downstream);
        JdbcAccessSecretStore secrets = new JdbcAccessSecretStore(downstream);
        JdbcAccessCallLogStore logs = new JdbcAccessCallLogStore(downstream, tx);
        AccessAppSupport support = new AccessAppSupport(apps, secrets, logs, tx, audit, List.of(), clock);
        AccessAppService service = new AccessAppService(support, vault(), new AccessKeyGenerator(), id -> true,
                new TestIds(), () -> 7);
        AccessCallLogQueries queries = new AccessCallLogQueries(logs, apps, clock);

        AccessTestKit.as(AccessTestKit.admin(enterpriseId), () -> {
            Issued issued = service.create(AccessEnv.SANDBOX, "授权自检的应用", "ERP-NC", "用友 NC", 1);
            long appId = issued.app().app().appId();
            assertThat(service.list(AccessEnv.SANDBOX)).hasSize(1);
            assertThat(service.rotate(appId, 1).app().app().status()).isEqualTo(AccessAppStatus.ROTATING);
            assertThat(service.updateWhitelist(appId, true, List.of("203.0.113.24")).app().whitelist())
                    .containsExactly("203.0.113.24");
            // 从轮换中停用：要把旧密钥标成失效并清掉密文，用的是对密钥表的更新
            assertThat(service.disable(appId).app().status()).isEqualTo(AccessAppStatus.DISABLED);
            assertThat(service.enable(appId).app().status()).isEqualTo(AccessAppStatus.ENABLED);
            assertThat(queries.page(AccessEnv.SANDBOX, null, null, null, 20).items()).isEmpty();
        });
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM access_app_secret WHERE enterprise_id = ? "
                + "AND status = 'RETIRED' AND secret_cipher IS NULL", Long.class, enterpriseId)).isEqualTo(1);
    }

    @Test
    void 下游业务服务的账号_三张表都不能删除_调用日志不能写也不能改() {
        for (String table : TABLES) {
            assertDenied(table + " 不能删除", () -> downstream.update(
                    "DELETE FROM " + table + " WHERE enterprise_id = 9615399 LIMIT 1"));
        }
        assertDenied("调用日志不能插入", () -> new AccessCallLogWriter(
                new JdbcAccessCallLogStore(downstream,
                        new TransactionTemplate(new DataSourceTransactionManager(downstreamDataSource))),
                new TestClock(Instant.parse("2026-11-30T02:00:00Z"))).write(List.of(record(LAST, 1L))));
        assertDenied("调用日志不能更新", () -> downstream.update("UPDATE access_call_log SET success = 1 "
                + "WHERE enterprise_id = 9615399 AND call_date >= '2026-11-01' AND call_date < '2026-12-01'"));
        assertDenied("不能清空", () -> downstream.execute("TRUNCATE TABLE access_app"));
    }

    /**
     * T-M2-02 起网关能读应用和密钥（验签要用），调用日志仍然读不了；三张表它都写不了。
     * 网关和数据处理服务的授权另有 AccessGatewayGrantsIT 逐条核对。
     */
    @Test
    void 上游查询服务的账号_三张表一张都读不了也写不了_开放接入网关只读得了应用和密钥_也写不了() {
        for (String table : TABLES) {
            assertDenied("上游读 " + table, () -> upstream.queryForList(firstRowSql(table)));
            if (table.equals(JdbcAccessCallLogStore.DEFAULT_LOG)) {
                assertDenied("网关读 " + table, () -> gateway.queryForList(firstRowSql(table)));
            } else {
                assertThat(gateway.queryForList(firstRowSql(table))).as("网关读 " + table).isEmpty();
            }
        }
        assertDenied("网关写调用日志", () -> new AccessCallLogWriter(
                new JdbcAccessCallLogStore(gateway,
                        new TransactionTemplate(new DataSourceTransactionManager(gatewayDataSource))),
                new TestClock(Instant.parse("2026-11-30T02:00:00Z"))).write(List.of(record(LAST, 2L))));
        assertDenied("上游改应用", () -> upstream.update(
                "UPDATE access_app SET status = 'DISABLED' WHERE app_id = 9615399"));
    }

    @Test
    void 业务后台服务的账号_写调用日志_看和停用启用_到时间让旧密钥失效都做得了_下游读得到写进去的日志() {
        long enterpriseId = FIRST + 1;
        TestClock clock = new TestClock(Instant.parse("2026-11-30T02:00:00Z"));
        InMemoryAuditLogger audit = new InMemoryAuditLogger();
        TransactionTemplate bizTx = new TransactionTemplate(new DataSourceTransactionManager(bizDataSource));
        JdbcAccessAppStore apps = new JdbcAccessAppStore(biz);
        JdbcAccessSecretStore secrets = new JdbcAccessSecretStore(biz);
        JdbcAccessCallLogStore logs = new JdbcAccessCallLogStore(biz, bizTx);
        AccessAppSupport support = new AccessAppSupport(apps, secrets, logs, bizTx, audit, List.of(), clock);
        AccessAppService service = new AccessAppService(support, vault(), new AccessKeyGenerator(), id -> true,
                new TestIds(), () -> 7);
        AccessAppOpsService ops = new AccessAppOpsService(support);

        Issued issued = AccessTestKit.call(AccessTestKit.admin(enterpriseId),
                () -> service.create(AccessEnv.PROD, "授权自检的应用", "ERP-NC", "用友 NC", 1));
        long appId = issued.app().app().appId();
        AccessTestKit.as(AccessTestKit.admin(enterpriseId), () -> service.rotate(appId, 1));

        new AccessCallLogWriter(logs, clock).write(List.of(
                new AccessCallRecord(9_615_302_000_001L, enterpriseId, AccessEnv.PROD, appId, "ERP-NC",
                        LocalDateTime.of(2026, 11, 30, 9, 12, 7), "POST /sales/batch", "B1", 120, 200, 0, "成功",
                        List.of(), 86, "req-1")));

        // 并行期结束。不在正式表上调“处理所有到期的”那个入口：拨快了的时钟会把别的企业还在并行期里的应用也当成到期
        clock.advance(Duration.ofDays(3));
        AuditActors.runAs(AuditActor.systemOnBehalfOf(enterpriseId, AccessRotationFinisher.TASK),
                () -> support.finishRotation(apps.find(appId).orElseThrow()));
        AccessTestKit.as(AccessTestKit.operator(9_615_901L), () -> {
            List<AccessAppView> views = ops.listOf(enterpriseId);
            assertThat(views).hasSize(1);
            assertThat(views.get(0).app().status()).isEqualTo(AccessAppStatus.ENABLED);
            assertThat(views.get(0).lastCalledAt()).isEqualTo(LocalDateTime.of(2026, 11, 30, 9, 12, 7));
            assertThat(ops.disable(enterpriseId, appId, "授权自检").app().status()).isEqualTo(AccessAppStatus.DISABLED);
            assertThat(ops.enable(enterpriseId, appId, "授权自检").app().status()).isEqualTo(AccessAppStatus.ENABLED);
        });

        // 下游的账号读得到业务后台账号写进去的日志
        TransactionTemplate downstreamTx = new TransactionTemplate(
                new DataSourceTransactionManager(downstreamDataSource));
        AccessCallLogQueries queries = new AccessCallLogQueries(new JdbcAccessCallLogStore(downstream, downstreamTx),
                new JdbcAccessAppStore(downstream), clock);
        assertThat(AccessTestKit.call(AccessTestKit.admin(enterpriseId),
                () -> queries.page(AccessEnv.PROD, "ERP-NC", true, null, 20)).items()).hasSize(1);
    }

    @Test
    void 授权脚本里_这三张表的授权正好是给下游业务服务的三条_加上T_M2_02给网关和数据处理服务的三条() {
        List<String> grants = RepoFiles.read("deploy/init/tidb/90-table-grants.sql").lines()
                .filter(line -> line.startsWith("GRANT ") && line.contains(" sdp_biz.access_")).toList();
        assertThat(grants).containsExactly(
                "GRANT SELECT, INSERT, UPDATE ON sdp_biz.access_app TO 'sdp_downstream'@'%';",
                "GRANT SELECT, INSERT, UPDATE ON sdp_biz.access_app_secret TO 'sdp_downstream'@'%';",
                "GRANT SELECT ON sdp_biz.access_call_log TO 'sdp_downstream'@'%';",
                "GRANT SELECT ON sdp_biz.access_app TO 'sdp_gateway'@'%';",
                "GRANT SELECT ON sdp_biz.access_app_secret TO 'sdp_gateway'@'%';",
                "GRANT INSERT ON sdp_biz.access_call_log TO 'sdp_processor'@'%';");
    }

    /** 各账号看自己的授权（迁移账号看不了别人的，所以不用它来看）。 */
    @Test
    void 库里实际的授权_下游业务服务对这三张表也正好是这三条_上游一条都没有_网关正好是两条查询() {
        List<String> actual = downstream.queryForList("SHOW GRANTS", String.class).stream()
                .filter(line -> line.contains("`access_")).sorted().toList();
        assertThat(actual).containsExactly(
                "GRANT SELECT ON `sdp_biz`.`access_call_log` TO 'sdp_downstream'@'%'",
                "GRANT SELECT,INSERT,UPDATE ON `sdp_biz`.`access_app_secret` TO 'sdp_downstream'@'%'",
                "GRANT SELECT,INSERT,UPDATE ON `sdp_biz`.`access_app` TO 'sdp_downstream'@'%'");
        assertThat(upstream.queryForList("SHOW GRANTS", String.class)).as("上游查询服务")
                .isNotEmpty().noneMatch(line -> line.contains("`access_"));
        assertThat(gateway.queryForList("SHOW GRANTS", String.class).stream()
                .filter(line -> line.contains("`access_")).sorted().toList()).as("开放接入网关（T-M2-02 加的两条）")
                .containsExactly("GRANT SELECT ON `sdp_biz`.`access_app_secret` TO 'sdp_gateway'@'%'",
                        "GRANT SELECT ON `sdp_biz`.`access_app` TO 'sdp_gateway'@'%'");
    }

    private static AccessCallRecord record(long enterpriseId, long seq) {
        return new AccessCallRecord(enterpriseId * 1_000_000 + seq, enterpriseId, AccessEnv.PROD, 1L, "ERP-NC",
                LocalDateTime.of(2026, 11, 30, 9, 0), "GET /ping", null, null, 200, 0, "成功", List.of(), 1, "");
    }
}
