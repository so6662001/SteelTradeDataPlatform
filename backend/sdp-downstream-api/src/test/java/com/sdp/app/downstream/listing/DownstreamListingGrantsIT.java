package com.sdp.app.downstream.listing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.app.SdpApp;
import com.sdp.common.app.SdpDatabase;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnv;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * 画像里的代理品牌、指定厂家时的大类重合提示要下游业务服务的账号多读四张表：品牌、集团归并关系、厂家资格、
 * 资格大类。这里在共用环境里核对：这四张表只能读，品牌字典和厂家资格别的表还是读不了。用的是正式表，只读不写。
 */
@SdpIntegrationTest
class DownstreamListingGrantsIT {

    private static final List<String> READABLE = List.of("md_brand", "buyer_member", "mill_qualification",
            "qualification_category");

    private static final List<String> UNREADABLE = List.of("md_mill", "md_brand_category", "md_brand_alias",
            "qualification_application", "qualification_application_category", "qualification_application_brand",
            "qualification_material", "qualification_material_item", "qualification_application_material",
            "qualification_review",
            "enterprise");

    private static SdpTestEnv env;
    private static JdbcTemplate downstream;

    @BeforeAll
    static void connect() {
        env = SdpTestEnv.get();
        env.requireUp();
        String account = SdpApp.DOWNSTREAM_API.transactionalAccount();
        downstream = new JdbcTemplate(new DriverManagerDataSource(env.tidbUrl(SdpDatabase.BIZ), account,
                env.tidbPassword(account)));
    }

    private static void assertDenied(String what, ThrowingCallable call) {
        assertThatThrownBy(call).as(what).isInstanceOf(DataAccessException.class).rootCause()
                .hasMessageContaining("command denied");
    }

    @Test
    void 下游业务服务的账号能读品牌_归并关系_厂家资格_资格大类_只能读() {
        for (String table : READABLE) {
            // 要引用到列才检查表级权限，所以不用 COUNT(*)
            assertThat(downstream.queryForList("SELECT * FROM " + table + " WHERE 1 = 0")).as(table).isEmpty();
            assertDenied("不该能改 " + table,
                    () -> downstream.update("UPDATE " + table + " SET status = status WHERE 1 = 0"));
            assertDenied("不该能删 " + table, () -> downstream.update("DELETE FROM " + table + " WHERE 1 = 0"));
            assertDenied("不该能写 " + table,
                    () -> downstream.update("INSERT INTO " + table + " (status) VALUES ('x')"));
        }
    }

    @Test
    void 品牌字典和厂家资格别的表_企业档案_下游业务服务的账号读不了() {
        for (String table : UNREADABLE) {
            assertDenied("不该能读 " + table, () -> downstream.queryForList("SELECT * FROM " + table + " LIMIT 1"));
        }
    }

    @Test
    void 授权脚本里给下游业务服务的账号在这几组表上只有四条只读授权() throws Exception {
        List<String> grants = Files.readAllLines(env.repoRoot().resolve("deploy/init/tidb/90-table-grants.sql"),
                StandardCharsets.UTF_8).stream()
                .filter(line -> line.startsWith("GRANT") && line.endsWith("TO 'sdp_downstream'@'%';"))
                .filter(line -> line.matches(".* ON sdp_biz\\.(md_brand\\w*|md_mill|buyer_member|mill_qualification"
                        + "|qualification_\\w+) TO .*"))
                .toList();

        assertThat(grants).containsExactly(
                "GRANT SELECT ON sdp_biz.md_brand TO 'sdp_downstream'@'%';",
                "GRANT SELECT ON sdp_biz.buyer_member TO 'sdp_downstream'@'%';",
                "GRANT SELECT ON sdp_biz.mill_qualification TO 'sdp_downstream'@'%';",
                "GRANT SELECT ON sdp_biz.qualification_category TO 'sdp_downstream'@'%';");
    }
}
