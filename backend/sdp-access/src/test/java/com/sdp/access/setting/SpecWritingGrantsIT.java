package com.sdp.access.setting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.access.AccessEnv;
import com.sdp.access.AccessItDb;
import com.sdp.access.AccessTestKit;
import com.sdp.access.AccessTestKit.TestClock;
import com.sdp.access.AccessTestKit.TestIds;
import com.sdp.access.AccessTime;
import com.sdp.access.RepoFiles;
import com.sdp.access.setting.SpecWritingService.Current;
import com.sdp.access.setting.persistence.biz.JdbcSpecWritingStore;
import com.sdp.common.app.SdpApp;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.zaxxer.hikari.HikariDataSource;
import java.time.Instant;
import java.time.LocalDateTime;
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
 * 核对 T-M2-03 第二步给规格写法声明表加的表级授权，一条不多一条不少：下游业务服务的账号能查询、插入，
 * 不能改旧行、不能删除（一次变更一行，旧行不动）；上游查询服务、开放接入网关的账号读不了也写不了。
 *
 * <p>用的是正式表（迁移 V231 建的）。写进去的企业标识是 9640801 至 9640803（这条线专用的 9640000 至 9644999 里的），
 * 开始前和结束后都用迁移账号把这几家的行删掉，最多十几行。
 */
@SdpIntegrationTest
class SpecWritingGrantsIT {

    private static final long FIRST = 9_640_801L;
    private static final long LAST = 9_640_803L;
    private static final String TABLE = JdbcSpecWritingStore.DEFAULT_TABLE;
    private static final long WELDED = SpecWritingProduct.WELDED_PIPE.productId();
    private static final long GALVANIZED = SpecWritingProduct.GALVANIZED_PIPE.productId();
    /** 东八区 2026-12-01 10:00。 */
    private static final Instant START = Instant.parse("2026-12-01T02:00:00Z");

    private static HikariDataSource adminDataSource;
    private static HikariDataSource downstreamDataSource;
    private static HikariDataSource upstreamDataSource;
    private static HikariDataSource gatewayDataSource;
    private static JdbcTemplate admin;
    private static JdbcTemplate downstream;
    private static JdbcTemplate upstream;
    private static JdbcTemplate gateway;

    @BeforeAll
    static void connect() {
        AccessItDb.ENV.requireUp();
        adminDataSource = AccessItDb.dataSource(AccessItDb.ENV.tidbAdminAccount(), 1);
        downstreamDataSource = AccessItDb.dataSource(SdpApp.DOWNSTREAM_API.transactionalAccount(), 2);
        upstreamDataSource = AccessItDb.dataSource(SdpApp.UPSTREAM_API.transactionalAccount(), 1);
        gatewayDataSource = AccessItDb.dataSource(SdpApp.GATEWAY.transactionalAccount(), 1);
        admin = new JdbcTemplate(adminDataSource);
        downstream = new JdbcTemplate(downstreamDataSource);
        upstream = new JdbcTemplate(upstreamDataSource);
        gateway = new JdbcTemplate(gatewayDataSource);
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
                    gatewayDataSource)) {
                if (dataSource != null) {
                    dataSource.close();
                }
            }
        }
    }

    /** 删掉这个测试自己的几家企业的行（最多十几行），别的行不碰。 */
    private static void deleteOwnRows() {
        for (long enterpriseId = FIRST; enterpriseId <= LAST; enterpriseId++) {
            admin.update("DELETE FROM " + TABLE + " WHERE enterprise_id = ? LIMIT 1000", enterpriseId);
        }
    }

    /** 读一行的一列。不能用 SELECT COUNT(*) 来试：这个版本的 TiDB 对不引用任何列的计数不检查表级权限。 */
    private static String firstRowSql() {
        return "SELECT enterprise_id FROM " + TABLE + " WHERE enterprise_id = 9640899";
    }

    private static void assertDenied(String what, ThrowingCallable call) {
        assertThatThrownBy(call).as(what).isInstanceOf(DataAccessException.class).rootCause()
                .hasMessageContaining("command denied");
    }

    private static SpecWritingDeclaration rowOf(long enterpriseId) {
        LocalDateTime now = AccessTime.now(new TestClock(START));
        return new SpecWritingDeclaration(enterpriseId * 1000 + 901, enterpriseId, AccessEnv.PROD, WELDED, 1,
                SpecWriting.AUTO, SpecWriting.NOMINAL, now, 1L, "授权自检", now);
    }

    @Test
    void 下游业务服务的账号_用给它的授权把看声明_改声明_看变更记录_按收到时间取声明走通() {
        long enterpriseId = FIRST;
        TestClock clock = new TestClock(START);
        JdbcSpecWritingStore store = new JdbcSpecWritingStore(downstream);
        SpecWritingService service = new SpecWritingService(store,
                new TransactionTemplate(new DataSourceTransactionManager(downstreamDataSource)),
                new InMemoryAuditLogger(), new TestIds(), clock);

        AccessTestKit.as(AccessTestKit.admin(enterpriseId), () -> {
            assertThat(service.overview(AccessEnv.PROD).items()).extracting(Current::writing)
                    .containsOnly(SpecWriting.AUTO);
            service.change(AccessEnv.PROD, List.of(WELDED, GALVANIZED), SpecWriting.OUTER_DIAMETER);
            clock.set(START.plusSeconds(60));
            service.change(AccessEnv.PROD, List.of(WELDED), SpecWriting.NOMINAL);
            assertThat(service.overview(AccessEnv.PROD).items()).extracting(Current::writing)
                    .containsExactly(SpecWriting.NOMINAL, SpecWriting.OUTER_DIAMETER);
            assertThat(service.page(null, null, 20).items()).hasSize(3);
        });
        SpecWritingReader reader = new SpecWritingReader(store);
        assertThat(reader.writingAt(enterpriseId, AccessEnv.PROD, WELDED, START.plusSeconds(30)))
                .isEqualTo(SpecWriting.OUTER_DIAMETER);
        assertThat(reader.writingAt(enterpriseId, AccessEnv.PROD, WELDED, START.plusSeconds(60)))
                .isEqualTo(SpecWriting.NOMINAL);
        assertThat(admin.queryForList("SELECT CONCAT(product_id, ' #', change_seq, ' ', to_writing) FROM " + TABLE
                + " WHERE enterprise_id = ? ORDER BY product_id, change_seq", String.class, enterpriseId))
                .containsExactly("700501 #1 OUTER_DIAMETER", "700501 #2 NOMINAL", "700502 #1 OUTER_DIAMETER");
    }

    @Test
    void 下游业务服务的账号_声明表的旧行改不了_也不能删除_清空_改表() {
        long enterpriseId = FIRST + 1;
        new JdbcSpecWritingStore(downstream).insert(rowOf(enterpriseId));

        assertDenied("不能改旧行", () -> downstream.update(
                "UPDATE " + TABLE + " SET to_writing = 'OUTER_DIAMETER' WHERE declaration_id = ?",
                enterpriseId * 1000 + 901));
        assertDenied("不能删除", () -> downstream.update(
                "DELETE FROM " + TABLE + " WHERE enterprise_id = ? LIMIT 1", enterpriseId));
        assertDenied("不能清空", () -> downstream.execute("TRUNCATE TABLE " + TABLE));
        assertDenied("不能改表", () -> downstream.execute("ALTER TABLE " + TABLE + " ADD COLUMN it_ups_x INT NULL"));
        assertThat(admin.queryForObject("SELECT to_writing FROM " + TABLE + " WHERE declaration_id = ?",
                String.class, enterpriseId * 1000 + 901)).isEqualTo("NOMINAL");
    }

    @Test
    void 上游查询服务和开放接入网关的账号_声明表读不了也写不了() {
        for (JdbcTemplate other : List.of(upstream, gateway)) {
            String who = other == upstream ? "上游" : "网关";
            assertDenied(who + "读", () -> other.queryForList(firstRowSql()));
            assertDenied(who + "按收到时间取声明", () -> new SpecWritingReader(new JdbcSpecWritingStore(other))
                    .writingAt(LAST, AccessEnv.PROD, WELDED, START));
            assertDenied(who + "插入", () -> new JdbcSpecWritingStore(other).insert(rowOf(LAST)));
            assertDenied(who + "改", () -> other.update(
                    "UPDATE " + TABLE + " SET to_writing = 'AUTO' WHERE declaration_id = 9640899"));
            assertDenied(who + "删", () -> other.update(
                    "DELETE FROM " + TABLE + " WHERE enterprise_id = 9640899 LIMIT 1"));
        }
        assertThat(admin.queryForList("SELECT declaration_id FROM " + TABLE + " WHERE enterprise_id = ?", Long.class,
                LAST)).isEmpty();
    }

    @Test
    void 授权脚本里_声明表的授权正好一条_下游业务服务查询和插入() {
        List<String> grants = RepoFiles.read("deploy/init/tidb/90-table-grants.sql").lines()
                .filter(line -> line.startsWith("GRANT ") && line.contains(" sdp_biz.spec_writing_")).toList();
        assertThat(grants).containsExactly(
                "GRANT SELECT, INSERT ON sdp_biz.spec_writing_declaration TO 'sdp_downstream'@'%';");
    }

    /** 各账号看自己的授权（迁移账号看不了别人的，所以不用它来看）。 */
    @Test
    void 库里实际的授权_下游业务服务对声明表也正好一条_上游和网关一条都没有() {
        List<String> actual = downstream.queryForList("SHOW GRANTS", String.class).stream()
                .filter(line -> line.contains("`spec_writing_")).toList();
        assertThat(actual).containsExactly(
                "GRANT SELECT,INSERT ON `sdp_biz`.`spec_writing_declaration` TO 'sdp_downstream'@'%'");
        assertThat(upstream.queryForList("SHOW GRANTS", String.class)).as("上游查询服务")
                .isNotEmpty().noneMatch(line -> line.contains("`spec_writing_"));
        assertThat(gateway.queryForList("SHOW GRANTS", String.class)).as("开放接入网关")
                .isNotEmpty().noneMatch(line -> line.contains("`spec_writing_"));
    }
}
