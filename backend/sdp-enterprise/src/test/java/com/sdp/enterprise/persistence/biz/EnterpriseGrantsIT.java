package com.sdp.enterprise.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.app.SdpApp;
import com.sdp.enterprise.EnterpriseItDb;
import com.sdp.enterprise.RepoFiles;
import com.sdp.enterprise.buyer.BuyerQueries;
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
 * 表级授权在共用环境里真的是这样：开放接入网关的账号只能读下游企业板块状态这一张表，
 * 企业档案（有企业名称和统一社会信用代码）、状态变更事件、购买主体、归并关系都读不了，状态表也写不了。
 * 用的是正式表（迁移 V50 至 V54 建的），只读不写。
 */
@SdpIntegrationTest
class EnterpriseGrantsIT {

    private static HikariDataSource gatewayDataSource;
    private static HikariDataSource upstreamDataSource;
    private static HikariDataSource bizDataSource;
    private static JdbcTemplate gateway;
    private static JdbcTemplate upstream;
    private static JdbcTemplate biz;

    @BeforeAll
    static void connect() {
        EnterpriseItDb.ENV.requireUp();
        gatewayDataSource = EnterpriseItDb.dataSource(SdpApp.GATEWAY.transactionalAccount(), 1);
        upstreamDataSource = EnterpriseItDb.dataSource(SdpApp.UPSTREAM_API.transactionalAccount(), 1);
        bizDataSource = EnterpriseItDb.dataSource(SdpApp.BIZ_API.transactionalAccount(), 1);
        gateway = new JdbcTemplate(gatewayDataSource);
        upstream = new JdbcTemplate(upstreamDataSource);
        biz = new JdbcTemplate(bizDataSource);
    }

    @AfterAll
    static void close() {
        for (HikariDataSource dataSource : List.of(gatewayDataSource, upstreamDataSource, bizDataSource)) {
            if (dataSource != null) {
                dataSource.close();
            }
        }
    }

    /**
     * 读一行的任意一列。不能用 SELECT COUNT(*) 来试：这个版本的 TiDB 对不引用任何列的计数不检查表级权限
     * （账号在这个库里有别的表的权限就能数行数，读不到列的值），这一点记在任务汇报里。
     */
    private static String firstRowSql(String table) {
        String column = table.equals(JdbcBuyerStore.DEFAULT_BUYER) ? "buyer_id"
                : table.equals(JdbcBuyerStore.DEFAULT_MEMBER) ? "member_id" : "enterprise_id";
        return "SELECT " + column + " FROM " + table + " WHERE " + column + " = 9539999";
    }

    private static void assertDenied(String what, ThrowingCallable call) {
        assertThatThrownBy(call).as(what).isInstanceOf(DataAccessException.class).rootCause()
                .hasMessageContaining("command denied");
    }

    @Test
    void 网关账号能按企业标识读板块状态_用的就是存储类里的那条语句() {
        JdbcSectorStatusStore statuses = new JdbcSectorStatusStore(gateway);

        assertThat(statuses.find(9_539_999L)).isEmpty();
        assertThat(statuses.uploadAccepted(9_539_999L)).as("没有板块状态的企业不收数据").isFalse();
    }

    @Test
    void 网关账号读不了企业档案_状态变更事件_购买主体_归并关系() {
        for (String table : List.of(JdbcEnterpriseStore.DEFAULT_ENTERPRISE, JdbcSectorStatusEventStore.DEFAULT_EVENT,
                JdbcBuyerStore.DEFAULT_BUYER, JdbcBuyerStore.DEFAULT_MEMBER)) {
            assertDenied("网关账号不该能读 " + table, () -> gateway.queryForList(firstRowSql(table)));
        }
    }

    @Test
    void 网关账号改不了板块状态() {
        assertDenied("网关账号不该能改板块状态", () -> gateway.update("UPDATE " + JdbcSectorStatusStore.DEFAULT_STATUS
                + " SET status = 'NORMAL' WHERE enterprise_id = 9539999"));
        assertDenied("网关账号不该能删板块状态", () -> gateway.update("DELETE FROM " + JdbcSectorStatusStore.DEFAULT_STATUS
                + " WHERE enterprise_id = 9539999"));
        assertDenied("网关账号不该能写板块状态", () -> gateway.update("INSERT INTO " + JdbcSectorStatusStore.DEFAULT_STATUS
                + " (enterprise_id, status, status_version, status_changed_at, created_at, updated_at) "
                + "VALUES (9539999, 'NORMAL', 1, NOW(3), NOW(3), NOW(3))"));
    }

    @Test
    void 上游查询服务的账号读不了企业档案_板块状态_状态变更事件() {
        for (String table : List.of(JdbcEnterpriseStore.DEFAULT_ENTERPRISE, JdbcSectorStatusStore.DEFAULT_STATUS,
                JdbcSectorStatusEventStore.DEFAULT_EVENT)) {
            assertDenied("上游查询服务的账号不该能读 " + table, () -> upstream.queryForList(firstRowSql(table)));
        }
    }

    @Test
    void 上游查询服务的账号能读购买主体和归并关系_只能读_厂家资格的可见范围按集团取并集要用() {
        BuyerQueries buyers = new BuyerQueries(new JdbcBuyerStore(upstream));

        assertThat(buyers.buyerOf(9_539_999L)).isEmpty();
        assertThat(buyers.enterpriseIdsOf(9_539_999L)).isEmpty();
        for (String table : List.of(JdbcBuyerStore.DEFAULT_BUYER, JdbcBuyerStore.DEFAULT_MEMBER)) {
            String key = table.equals(JdbcBuyerStore.DEFAULT_BUYER) ? "buyer_id" : "member_id";
            assertDenied("上游查询服务的账号不该能改 " + table,
                    () -> upstream.update("UPDATE " + table + " SET status = 'ACTIVE' WHERE " + key + " = 9539999"));
            assertDenied("上游查询服务的账号不该能删 " + table,
                    () -> upstream.update("DELETE FROM " + table + " WHERE " + key + " = 9539999"));
        }
        assertDenied("上游查询服务的账号不该能写购买主体", () -> upstream.update("INSERT INTO "
                + JdbcBuyerStore.DEFAULT_BUYER + " (buyer_id) VALUES (9539999)"));
        assertDenied("上游查询服务的账号不该能写归并关系", () -> upstream.update("INSERT INTO "
                + JdbcBuyerStore.DEFAULT_MEMBER + " (member_id) VALUES (9539999)"));
    }

    @Test
    void 业务后台的账号五张表都能读() {
        for (String table : List.of(JdbcEnterpriseStore.DEFAULT_ENTERPRISE, JdbcSectorStatusStore.DEFAULT_STATUS,
                JdbcSectorStatusEventStore.DEFAULT_EVENT, JdbcBuyerStore.DEFAULT_BUYER,
                JdbcBuyerStore.DEFAULT_MEMBER)) {
            assertThat(biz.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE 1 = 0", Long.class)).isZero();
        }
    }

    @Test
    void 授权脚本里这五张表只有三条只读授权_网关读板块状态_下游业务服务读板块状态和购买主体() {
        List<String> grants = RepoFiles.read("deploy/init/tidb/90-table-grants.sql").lines()
                .filter(line -> line.startsWith("GRANT"))
                .filter(line -> line.matches(".* sdp_biz\\.(enterprise|enterprise_downstream_status|"
                        + "enterprise_status_event|buyer|buyer_member) .*"))
                .toList();

        // 第二、三条是上架（T-M1-11）加的：申请上架时看企业是不是在退出；列出、核对可以指定的厂家。
        // 最后两条是厂家资格的可见范围按集团取并集（T-M1-08 交付项 3）加的：上游查询服务要查登录企业在哪个购买主体里、有哪些成员。
        // 再后面一条是指定厂家时的大类重合提示（T-M1-11 交付项 2）加的：下游业务服务要查一个购买主体有哪些已生效的成员。
        // 都只读；企业档案、状态事件谁都没有给
        assertThat(grants).containsExactly(
                "GRANT SELECT ON sdp_biz.enterprise_downstream_status TO 'sdp_gateway'@'%';",
                "GRANT SELECT ON sdp_biz.enterprise_downstream_status TO 'sdp_downstream'@'%';",
                "GRANT SELECT ON sdp_biz.buyer TO 'sdp_downstream'@'%';",
                "GRANT SELECT ON sdp_biz.buyer TO 'sdp_upstream'@'%';",
                "GRANT SELECT ON sdp_biz.buyer_member TO 'sdp_upstream'@'%';",
                "GRANT SELECT ON sdp_biz.buyer_member TO 'sdp_downstream'@'%';");
    }
}
