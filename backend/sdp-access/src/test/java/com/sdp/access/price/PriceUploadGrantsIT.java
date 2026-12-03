package com.sdp.access.price;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.access.AccessEnv;
import com.sdp.access.AccessItDb;
import com.sdp.access.AccessTestKit;
import com.sdp.access.AccessTestKit.TestClock;
import com.sdp.access.AccessTestKit.TestIds;
import com.sdp.access.AccessTime;
import com.sdp.access.RepoFiles;
import com.sdp.access.gateway.PriceFieldGate;
import com.sdp.access.price.PriceUploadService.CloseResult;
import com.sdp.access.price.PriceUploadService.View;
import com.sdp.access.price.persistence.biz.JdbcPricePurgeStore;
import com.sdp.access.price.persistence.biz.JdbcPriceUploadStore;
import com.sdp.access.setting.UploadSettingPrice;
import com.sdp.common.app.SdpApp;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.notify.InMemoryNotificationPublisher;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.zaxxer.hikari.HikariDataSource;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 核对 T-M2-05 加的表级授权，一条不多一条不少：
 * 下游业务服务的账号对价格上传设置表能查询、插入、更新，对变更记录表能查询、插入，对清除请求表能查询、插入、更新，三张表都不能删除；
 * 开放接入网关的账号只能查询设置表（上传时决定价格字段留不留、回答“价格上传开没开”），变更记录和清除请求读不了，三张表都写不了；
 * 上游查询服务的账号三张表读不了也写不了（价格上传设置不对上游披露）。
 *
 * <p>用的是正式表（迁移 V260、V261、V262 建的）。写进去的企业标识是 9660901 至 9660904，
 * 开始前和结束后都用迁移账号把这几家的行删掉，最多十几行。
 */
@SdpIntegrationTest
@Timeout(value = 2, unit = TimeUnit.MINUTES)
class PriceUploadGrantsIT {

    private static final long FIRST = 9_660_901L;
    private static final long LAST = 9_660_904L;
    private static final long NOBODY = 9_660_999L;
    private static final String SETTING = JdbcPriceUploadStore.DEFAULT_SETTING;
    private static final String CHANGELOG = JdbcPriceUploadStore.DEFAULT_CHANGELOG;
    private static final String PURGE = JdbcPricePurgeStore.DEFAULT_TABLE;
    private static final Instant START = Instant.now().truncatedTo(ChronoUnit.SECONDS);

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
            for (String table : List.of(SETTING, CHANGELOG, PURGE)) {
                admin.update("DELETE FROM " + table + " WHERE enterprise_id = ? LIMIT 1000", enterpriseId);
            }
        }
    }

    /** 用下游业务服务的账号装一套服务：和应用里一样，只是审计、通知在内存里，清除的消息不真的发。 */
    private static PriceUploadService service(TestClock clock) {
        JdbcPriceUploadStore store = new JdbcPriceUploadStore(downstream);
        JdbcPricePurgeStore purges = new JdbcPricePurgeStore(downstream);
        TransactionTemplate tx = new TransactionTemplate(new DataSourceTransactionManager(downstreamDataSource));
        PricePurgeDispatcher dispatcher = new PricePurgeDispatcher(purges, message -> true, clock);
        return new PriceUploadService(store, purges, PriceUploadEligibility.ALL, PriceScopeCatalog.ACCEPT_ALL,
                dispatcher, new InMemoryNotificationPublisher(), tx, new InMemoryAuditLogger(), new TestIds(), clock,
                false);
    }

    /** 读一行的一列。不能用 SELECT COUNT(*) 来试：这个版本的 TiDB 对不引用任何列的计数不检查表级权限。 */
    private static String firstRowSql(String table) {
        return "SELECT enterprise_id FROM " + table + " WHERE enterprise_id = " + NOBODY;
    }

    private static void assertDenied(String what, ThrowingCallable call) {
        assertThatThrownBy(call).as(what).isInstanceOf(DataAccessException.class).rootCause()
                .hasMessageContaining("command denied");
    }

    private static PriceUploadChange changeOf(long enterpriseId) {
        return new PriceUploadChange(enterpriseId * 1000 + 901, enterpriseId, PriceUploadChange.Type.SWITCH, "授权自检",
                null, 1L, "授权自检", AccessTime.now(new TestClock(START)));
    }

    private static PricePurgeRequest purgeOf(long enterpriseId) {
        return new PricePurgeRequest(enterpriseId * 1000 + 902, enterpriseId, PricePurgeRequest.Range.ALL, null,
                PricePurgeRequest.Status.REQUESTED, 1L, "授权自检", AccessTime.now(new TestClock(START)), null, null);
    }

    private static Map<String, Object> pricedRow() {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("docNo", "XS2611230158");
        row.put("weight", "12.5");
        row.put("unitPrice", "3500");
        row.put("amount", "43750");
        return row;
    }

    @Test
    void 下游业务服务的账号_用给它的授权把开启_改范围_改口径_提交清除_关闭_看记录走通() {
        long enterpriseId = FIRST;
        TestClock clock = new TestClock(START);
        PriceUploadService service = service(clock);

        AccessTestKit.as(AccessTestKit.admin(enterpriseId), () -> {
            assertThat(service.view().setting().status()).as("没有行就是关闭").isEqualTo(PriceUploadStatus.OFF);
            View opened = service.open(true, PriceUploadStatus.ON_SHARE,
                    PriceScope.normalized(List.of("PIPE"), null, null, List.of("WH01")), null);
            assertThat(opened.setting().status()).isEqualTo(PriceUploadStatus.ON_SHARE);
            service.changeScope(PriceScope.normalized(List.of("PIPE", "SECTION_STEEL"), null, null, null));
            service.changeDefaults(new PriceDefaults(false, PriceDefaults.Term.DELIVERED,
                    PriceDefaults.WeightMode.SCALE));
            assertThat(service.submitPurge(PricePurgeRequest.Range.ALL, null).dispatched()).isTrue();
            CloseResult closed = service.close(true);
            assertThat(closed.view().setting().status()).isEqualTo(PriceUploadStatus.OFF);
            assertThat(closed.purge().dispatched()).isTrue();
            // 关闭并清除是一次变更，留一条“开关”的记录（说明里写着同时清除）
            assertThat(service.changes(null, 20).items()).extracting(PriceUploadChange::type).containsExactly(
                    PriceUploadChange.Type.SWITCH, PriceUploadChange.Type.PURGE, PriceUploadChange.Type.DEFAULTS,
                    PriceUploadChange.Type.SCOPE, PriceUploadChange.Type.SWITCH);
            assertThat(service.purgeRequests(null, 20).items()).hasSize(2)
                    .allSatisfy(request -> assertThat(request.status())
                            .isEqualTo(PricePurgeRequest.Status.DISPATCHED));
        });
        // 只读入口和给上传设置的查询用下游的账号也读得了
        PriceUploadReader reader = new PriceUploadReader(new JdbcPriceUploadStore(downstream));
        assertThat(reader.enabled(enterpriseId)).isFalse();
        assertThat(new PriceUploadSettingLookup(reader).priceOf(enterpriseId, AccessEnv.PROD, null).enabled()).isFalse();
        assertThat(admin.queryForObject("SELECT status FROM " + SETTING + " WHERE enterprise_id = ?", String.class,
                enterpriseId)).isEqualTo("OFF");
    }

    @Test
    void 下游业务服务的账号_三张表都不能删除_不能清空_不能改表() {
        for (String table : List.of(SETTING, CHANGELOG, PURGE)) {
            assertDenied(table + " 不能删除", () -> downstream.update(
                    "DELETE FROM " + table + " WHERE enterprise_id = " + NOBODY + " LIMIT 1"));
            assertDenied(table + " 不能清空", () -> downstream.execute("TRUNCATE TABLE " + table));
            assertDenied(table + " 不能改表",
                    () -> downstream.execute("ALTER TABLE " + table + " ADD COLUMN it_prc_x INT NULL"));
        }
        assertDenied("变更记录不能改", () -> downstream.update(
                "UPDATE " + CHANGELOG + " SET summary = 'x' WHERE change_id = " + NOBODY));
    }

    @Test
    void 上游查询服务的账号_三张表读不了也写不了() {
        for (String table : List.of(SETTING, CHANGELOG, PURGE)) {
            assertDenied("上游读 " + table, () -> upstream.queryForList(firstRowSql(table)));
            assertDenied("上游删 " + table, () -> upstream.update(
                    "DELETE FROM " + table + " WHERE enterprise_id = " + NOBODY + " LIMIT 1"));
        }
        JdbcPriceUploadStore store = new JdbcPriceUploadStore(upstream);
        assertDenied("上游经只读入口读", () -> new PriceUploadReader(store).settingOf(FIRST));
        assertDenied("上游插入设置", () -> store.insert(PriceUploadSetting.initial(LAST)));
        assertDenied("上游插入变更记录", () -> store.insertChange(changeOf(LAST)));
        assertDenied("上游插入清除请求", () -> new JdbcPricePurgeStore(upstream).insert(purgeOf(LAST)));
        assertDenied("上游改设置", () -> upstream.update(
                "UPDATE " + SETTING + " SET status = 'OFF' WHERE enterprise_id = " + NOBODY));
        assertDenied("上游改清除请求",
                () -> new JdbcPricePurgeStore(upstream).markDispatched(NOBODY, LocalDateTime.now()));
    }

    @Test
    void 开放接入网关的账号_读得出设置_能按设置丢弃价格字段_三张表都写不了_变更记录和清除请求读不了() {
        long enterpriseId = FIRST + 1;
        TestClock clock = new TestClock(START);
        PriceUploadService service = service(clock);
        AccessTestKit.as(AccessTestKit.admin(enterpriseId), () -> service.open(true, PriceUploadStatus.ON_SHARE,
                PriceScope.normalized(List.of("PIPE"), null, null, null), null));

        // 网关的入口用网关自己的账号读得出来：只读设置表
        JdbcPriceUploadStore gatewayStore = new JdbcPriceUploadStore(gateway);
        PriceUploadReader reader = new PriceUploadReader(gatewayStore);
        assertThat(reader.settingOf(enterpriseId).status()).isEqualTo(PriceUploadStatus.ON_SHARE);
        UploadSettingPrice price = new PriceUploadSettingLookup(reader).priceOf(enterpriseId, AccessEnv.PROD, null);
        assertThat(price.enabled()).isTrue();
        assertThat(price.scope().categories()).containsExactly("PIPE");

        PriceFieldGate gate = new PriceFieldGate(reader);
        PriceFieldGate.Outcome outcome = gate.apply(enterpriseId, PriceFieldGate.DataType.SALES_LINE, List.of(
                new PriceFieldGate.Row(pricedRow(), true, "PIPE", "700501", "730001"),
                new PriceFieldGate.Row(pricedRow(), true, "MEDIUM_PLATE", "700301", "730001")));
        assertThat(outcome.priceEnabled()).isTrue();
        assertThat(outcome.rows().get(0)).containsKeys("unitPrice", "amount");
        assertThat(outcome.rows().get(1)).as("范围以外的行：价格丢掉，销量留着").doesNotContainKeys("unitPrice", "amount")
                .containsEntry("weight", "12.5");
        assertThat(outcome.priceKeptRows()).isEqualTo(1);
        assertThat(outcome.priceDroppedRows()).isEqualTo(1);
        PriceFieldGate.Outcome off = gate.apply(FIRST + 2, PriceFieldGate.DataType.SALES_LINE,
                List.of(new PriceFieldGate.Row(pricedRow(), true, "PIPE", "700501", "730001")));
        assertThat(off.priceEnabled()).as("没有设置过的企业：关闭").isFalse();
        assertThat(off.rows().get(0)).doesNotContainKeys("unitPrice", "amount");

        assertDenied("网关插入设置", () -> gatewayStore.insert(PriceUploadSetting.initial(LAST)));
        assertDenied("网关改设置", () -> gatewayStore.update(reader.settingOf(enterpriseId), 1L,
                PriceUploadStatus.ON_SHARE));
        assertDenied("网关删设置", () -> gateway.update(
                "DELETE FROM " + SETTING + " WHERE enterprise_id = " + NOBODY + " LIMIT 1"));
        assertDenied("网关清空设置", () -> gateway.execute("TRUNCATE TABLE " + SETTING));
        assertDenied("网关读变更记录", () -> gateway.queryForList(firstRowSql(CHANGELOG)));
        assertDenied("网关经数据访问类读变更记录", () -> gatewayStore.changes(enterpriseId, null, 21));
        assertDenied("网关插入变更记录", () -> gatewayStore.insertChange(changeOf(LAST)));
        JdbcPricePurgeStore gatewayPurges = new JdbcPricePurgeStore(gateway);
        assertDenied("网关读清除请求", () -> gateway.queryForList(firstRowSql(PURGE)));
        assertDenied("网关插入清除请求", () -> gatewayPurges.insert(purgeOf(LAST)));
        assertDenied("网关改清除请求", () -> gatewayPurges.markDispatched(NOBODY, LocalDateTime.now()));
        assertThat(admin.queryForObject("SELECT status FROM " + SETTING + " WHERE enterprise_id = ?", String.class,
                enterpriseId)).isEqualTo("ON_SHARE");
        assertThat(admin.queryForList("SELECT enterprise_id FROM " + SETTING + " WHERE enterprise_id = ?", LAST))
                .isEmpty();
    }

    @Test
    void 授权脚本里登记的就是这几条_执行过的和脚本里写的一致() {
        String script = RepoFiles.read("deploy/init/tidb/90-table-grants.sql");
        assertThat(script).contains(
                "GRANT SELECT, INSERT, UPDATE ON sdp_biz.price_upload_setting TO 'sdp_downstream'@'%';",
                "GRANT SELECT, INSERT ON sdp_biz.price_upload_change_log TO 'sdp_downstream'@'%';",
                "GRANT SELECT, INSERT, UPDATE ON sdp_biz.price_purge_request TO 'sdp_downstream'@'%';",
                "GRANT SELECT ON sdp_biz.price_upload_setting TO 'sdp_gateway'@'%';");
        assertThat(script.lines().filter(line -> line.startsWith("GRANT") && line.contains("sdp_biz.price_")))
                .hasSize(4);
        // 各个账号用自己的连接看自己的授权（迁移账号看不了别的账号的）
        Map<String, JdbcTemplate> accounts = new LinkedHashMap<>();
        accounts.put("sdp_downstream", downstream);
        accounts.put("sdp_gateway", gateway);
        accounts.put("sdp_upstream", upstream);
        accounts.forEach((account, jdbc) -> {
            List<String> granted = jdbc.queryForList("SHOW GRANTS", String.class).stream()
                    .filter(line -> line.contains("price_upload_") || line.contains("price_purge_"))
                    .map(PriceUploadGrantsIT::plain).sorted().toList();
            List<String> expected = script.lines()
                    .filter(line -> line.startsWith("GRANT") && line.contains("sdp_biz.price_")
                            && line.contains("'" + account + "'"))
                    .map(line -> plain(line.substring(0, line.length() - 1))).sorted().toList();
            assertThat(granted).as(account + " 在这三张表上的授权").containsExactlyElementsOf(expected);
        });
    }

    /** 把授权语句写法上的差别抹掉（反引号、引号、大小写、逗号后的空格），只比内容。 */
    private static String plain(String grant) {
        return grant.replace("`", "").replace("'", "").replace(", ", ",").toUpperCase();
    }
}
