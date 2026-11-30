package com.sdp.enterprise.ops.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.app.SdpApp;
import com.sdp.enterprise.EnterpriseItDb;
import com.sdp.enterprise.RepoFiles;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.zaxxer.hikari.HikariDataSource;
import java.util.List;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 限流配额表的表级授权在共用环境里真的是这样：开放接入网关和下游业务服务的账号只能读、不能写；上游查询服务的账号读不了；
 * 业务后台的账号能读能写（它对业务库有库级权限）。用的是正式表（迁移 V90 建的），只读不写：
 * 试的那一家企业标识在 L 线专用段里，表里没有它的行。
 */
@SdpIntegrationTest
class EnterpriseOpsGrantsIT {

    private static final long NOBODY = 9_569_990L;
    private static final String QUOTA = EnterpriseOpsTables.DEFAULT.quota();

    private static HikariDataSource gatewayDataSource;
    private static HikariDataSource upstreamDataSource;
    private static HikariDataSource downstreamDataSource;
    private static HikariDataSource bizDataSource;
    private static JdbcTemplate gateway;
    private static JdbcTemplate upstream;
    private static JdbcTemplate downstream;
    private static JdbcTemplate biz;

    @BeforeAll
    static void connect() {
        EnterpriseItDb.ENV.requireUp();
        gatewayDataSource = EnterpriseItDb.dataSource(SdpApp.GATEWAY.transactionalAccount(), 1);
        upstreamDataSource = EnterpriseItDb.dataSource(SdpApp.UPSTREAM_API.transactionalAccount(), 1);
        downstreamDataSource = EnterpriseItDb.dataSource(SdpApp.DOWNSTREAM_API.transactionalAccount(), 1);
        bizDataSource = EnterpriseItDb.dataSource(SdpApp.BIZ_API.transactionalAccount(), 1);
        gateway = new JdbcTemplate(gatewayDataSource);
        upstream = new JdbcTemplate(upstreamDataSource);
        downstream = new JdbcTemplate(downstreamDataSource);
        biz = new JdbcTemplate(bizDataSource);
    }

    @AfterAll
    static void close() {
        for (HikariDataSource dataSource : List.of(gatewayDataSource, upstreamDataSource, downstreamDataSource,
                bizDataSource)) {
            if (dataSource != null) {
                dataSource.close();
            }
        }
    }

    private static void assertDenied(String what, ThrowingCallable call) {
        assertThatThrownBy(call).as(what).isInstanceOf(DataAccessException.class).rootCause()
                .hasMessageContaining("command denied");
    }

    @Test
    void 网关账号能按企业标识读限流配额_用的就是存储类里的那条语句() {
        assertThat(new JdbcIngestQuotaStore(gateway).find(NOBODY)).isEmpty();
    }

    @Test
    void 网关账号改不了限流配额() {
        assertDenied("网关账号不该能写限流配额", () -> gateway.update("INSERT INTO " + QUOTA
                + " (enterprise_id, rate_per_minute, batch_max_rows, quota_version, created_at, updated_at) "
                + "VALUES (?, 6000, 5000, 1, NOW(3), NOW(3))", NOBODY));
        assertDenied("网关账号不该能改限流配额", () -> gateway.update("UPDATE " + QUOTA
                + " SET rate_per_minute = 6000 WHERE enterprise_id = ?", NOBODY));
        assertDenied("网关账号不该能删限流配额", () -> gateway.update("DELETE FROM " + QUOTA
                + " WHERE enterprise_id = ?", NOBODY));
    }

    @Test
    void 上游查询服务的账号读不了限流配额() {
        // 不能用 SELECT COUNT(*) 来试：这个版本的 TiDB 对不引用任何列的计数不检查表级权限
        String sql = "SELECT enterprise_id FROM " + QUOTA + " WHERE enterprise_id = ?";
        assertDenied("上游查询服务的账号不该能读限流配额", () -> upstream.queryForList(sql, NOBODY));
    }

    /** 下游经销端的“ERP 接口接入”页要显示本企业现在生效的配额（T-M2-01），所以下游业务服务的账号能读；调整只在业务后台。 */
    @Test
    void 下游业务服务的账号只能读限流配额_不能写不能改不能删() {
        assertThat(new JdbcIngestQuotaStore(downstream).find(NOBODY)).isEmpty();
        assertDenied("下游业务服务的账号不该能写限流配额", () -> downstream.update("INSERT INTO " + QUOTA
                + " (enterprise_id, rate_per_minute, batch_max_rows, quota_version, created_at, updated_at) "
                + "VALUES (?, 6000, 5000, 1, NOW(3), NOW(3))", NOBODY));
        assertDenied("下游业务服务的账号不该能改限流配额", () -> downstream.update("UPDATE " + QUOTA
                + " SET rate_per_minute = 6000 WHERE enterprise_id = ?", NOBODY));
        assertDenied("下游业务服务的账号不该能删限流配额", () -> downstream.update("DELETE FROM " + QUOTA
                + " WHERE enterprise_id = ?", NOBODY));
    }

    @Test
    void 业务后台的账号能读限流配额_写的语句也有权限() {
        assertThat(new JdbcIngestQuotaStore(biz).find(NOBODY)).isEmpty();
        // 一行也改不到（没有这家企业的行），只看有没有权限
        assertThat(biz.update("UPDATE " + QUOTA + " SET quota_version = quota_version WHERE enterprise_id = ?",
                NOBODY)).isZero();
        assertThat(biz.update("DELETE FROM " + QUOTA + " WHERE enterprise_id = ?", NOBODY)).isZero();
    }

    @Test
    void 授权脚本里限流配额表只有两条授权_给网关和下游业务服务_都是只读() {
        List<String> grants = RepoFiles.read("deploy/init/tidb/90-table-grants.sql").lines()
                .filter(line -> line.startsWith("GRANT"))
                .filter(line -> line.contains(" sdp_biz.enterprise_ingest_quota "))
                .toList();

        assertThat(grants).containsExactly("GRANT SELECT ON sdp_biz.enterprise_ingest_quota TO 'sdp_gateway'@'%';",
                "GRANT SELECT ON sdp_biz.enterprise_ingest_quota TO 'sdp_downstream'@'%';");
    }
}
