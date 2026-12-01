package com.sdp.access.setting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.access.AccessApp;
import com.sdp.access.AccessAppStatus;
import com.sdp.access.AccessEnv;
import com.sdp.access.AccessItDb;
import com.sdp.access.AccessTestKit;
import com.sdp.access.AccessTestKit.TestClock;
import com.sdp.access.AccessTestKit.TestIds;
import com.sdp.access.AccessTime;
import com.sdp.access.RepoFiles;
import com.sdp.access.gateway.UploadSettingGatewayReader;
import com.sdp.access.persistence.biz.JdbcAccessAppStore;
import com.sdp.access.setting.persistence.biz.JdbcUploadGrainSwitchStore;
import com.sdp.common.app.SdpApp;
import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditActors;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.notify.InMemoryNotificationPublisher;
import com.zaxxer.hikari.HikariDataSource;
import java.time.Instant;
import java.time.LocalDate;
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
 * 核对 T-M2-03 加的表级授权，一条不多一条不少：下游业务服务的账号对粒度切换表能查询、插入、更新，不能删除；
 * 开放接入网关的账号只能查询（第二步接“上传设置查询”时加的），插入、更新、删除都不行；
 * 上游查询服务的账号读不了也写不了；业务后台服务的账号（库级权限）能把到期的切换标成已生效。
 *
 * <p>用的是正式表（迁移 V230 建的粒度切换表、V170 建的应用表）。写进去的企业标识是 9640301 至 9640303
 * （这条线专用的 9640000 至 9644999 里的），开始前和结束后都用迁移账号把这几家的行删掉，最多十几行。
 * 不在正式表上调“处理所有到期的”那个入口：拨快了的时钟会把别的企业还没到期的切换也当成到期。
 */
@SdpIntegrationTest
class UploadSettingGrantsIT {

    private static final long FIRST = 9_640_301L;
    private static final long LAST = 9_640_303L;
    private static final String TABLE = JdbcUploadGrainSwitchStore.DEFAULT_TABLE;
    /** 东八区 2026-12-01 10:00。 */
    private static final Instant START = Instant.parse("2026-12-01T02:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 1);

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

    /** 删掉这个测试自己的几家企业的行（最多十几行），别的行不碰。 */
    private static void deleteOwnRows() {
        for (long enterpriseId = FIRST; enterpriseId <= LAST; enterpriseId++) {
            admin.update("DELETE FROM " + TABLE + " WHERE enterprise_id = ? LIMIT 1000", enterpriseId);
            admin.update("DELETE FROM access_app WHERE enterprise_id = ? LIMIT 1000", enterpriseId);
        }
    }

    /** 用迁移账号给这家企业登记一个来源系统（造一个应用）。 */
    private static void registerSource(long enterpriseId, AccessEnv env, String sourceSystem) {
        long appId = enterpriseId * 1000 + (env == AccessEnv.PROD ? 1 : 2);
        LocalDateTime createdAt = LocalDateTime.of(2026, 9, 21, 9, 5);
        new JdbcAccessAppStore(admin).insert(new AccessApp(appId, enterpriseId, env,
                env.appKeyPrefix() + "ups" + appId, "授权自检的应用", sourceSystem, "授权自检的来源系统",
                AccessAppStatus.ENABLED, false, List.of(), null, null, 1, createdAt, createdAt), 1L);
    }

    private static UploadGrainService service(JdbcTemplate jdbc, HikariDataSource dataSource, TestClock clock) {
        return new UploadGrainService(new JdbcUploadGrainSwitchStore(jdbc), new JdbcAccessAppStore(jdbc),
                new TransactionTemplate(new DataSourceTransactionManager(dataSource)), new InMemoryAuditLogger(),
                new TestIds(), () -> 3, clock);
    }

    /** 读一行的一列。不能用 SELECT COUNT(*) 来试：这个版本的 TiDB 对不引用任何列的计数不检查表级权限。 */
    private static String firstRowSql() {
        return "SELECT enterprise_id FROM " + TABLE + " WHERE enterprise_id = 9640399";
    }

    private static void assertDenied(String what, ThrowingCallable call) {
        assertThatThrownBy(call).as(what).isInstanceOf(DataAccessException.class).rootCause()
                .hasMessageContaining("command denied");
    }

    @Test
    void 下游业务服务的账号_用给它的授权把看粒度_提交_撤销_再提交_看切换记录走通() {
        long enterpriseId = FIRST;
        registerSource(enterpriseId, AccessEnv.PROD, "SRC-HQ");
        TestClock clock = new TestClock(START);
        UploadGrainService service = service(downstream, downstreamDataSource, clock);

        AccessTestKit.as(AccessTestKit.admin(enterpriseId), () -> {
            assertThat(service.overview(AccessEnv.PROD).sources()).hasSize(1);
            UploadGrainSwitch first = service.submit(AccessEnv.PROD, "SRC-HQ", UploadGrain.DAILY_SUMMARY,
                    TODAY.plusDays(1));
            assertThat(first.status()).isEqualTo(UploadGrainSwitchStatus.PENDING);
            assertThat(service.cancel(first.switchId()).status()).isEqualTo(UploadGrainSwitchStatus.CANCELLED);
            UploadGrainSwitch second = service.submit(AccessEnv.PROD, "SRC-HQ", UploadGrain.DAILY_SUMMARY,
                    TODAY.plusDays(2));
            assertThat(service.page(AccessEnv.PROD, null, null, 20).items())
                    .extracting(UploadGrainSwitch::switchId).containsExactly(second.switchId(), first.switchId());
            assertThat(service.overview(AccessEnv.PROD).sources().get(0).pendingSwitch().switchId())
                    .isEqualTo(second.switchId());
        });
        // 只读入口用下游的账号也读得了
        JdbcUploadGrainSwitchStore store = new JdbcUploadGrainSwitchStore(downstream);
        assertThat(new UploadGrainReader(store).grainAt(enterpriseId, AccessEnv.PROD, "SRC-HQ", TODAY.plusDays(2)))
                .isEqualTo(UploadGrain.DAILY_SUMMARY);
        assertThat(new UploadGrainReader(store).grainAt(enterpriseId, AccessEnv.PROD, "SRC-HQ", TODAY.plusDays(1)))
                .isEqualTo(UploadGrain.LINE);
        assertThat(admin.queryForList("SELECT status FROM " + TABLE + " WHERE enterprise_id = ? ORDER BY switch_id",
                String.class, enterpriseId)).containsExactly("CANCELLED", "PENDING");
    }

    @Test
    void 下游业务服务的账号_粒度切换表不能删除也不能清空() {
        assertDenied("不能删除", () -> downstream.update(
                "DELETE FROM " + TABLE + " WHERE enterprise_id = 9640399 LIMIT 1"));
        assertDenied("不能清空", () -> downstream.execute("TRUNCATE TABLE " + TABLE));
        assertDenied("不能改表", () -> downstream.execute("ALTER TABLE " + TABLE + " ADD COLUMN it_ups_x INT NULL"));
    }

    @Test
    void 上游查询服务的账号_粒度切换表读不了也写不了() {
        assertDenied("上游读", () -> upstream.queryForList(firstRowSql()));
        assertDenied("上游插入", () -> new JdbcUploadGrainSwitchStore(upstream).insertPending(pendingOf(LAST)));
        assertDenied("上游改", () -> upstream.update(
                "UPDATE " + TABLE + " SET status = 'CANCELLED' WHERE switch_id = 9640399"));
        assertDenied("上游删", () -> upstream.update(
                "DELETE FROM " + TABLE + " WHERE enterprise_id = 9640399 LIMIT 1"));
    }

    @Test
    void 开放接入网关的账号_能查上传设置_粒度切换表插入更新删除都不行() {
        long enterpriseId = LAST;
        registerSource(enterpriseId, AccessEnv.PROD, "SRC-GW");
        TestClock clock = new TestClock(START);
        UploadGrainSwitch pending = AccessTestKit.call(AccessTestKit.admin(enterpriseId),
                () -> service(downstream, downstreamDataSource, clock).submit(AccessEnv.PROD, "SRC-GW",
                        UploadGrain.DAILY_SUMMARY, TODAY.plusDays(3)));

        // 网关的只读入口用网关自己的账号读得出来：读的是接入应用表和粒度切换表
        JdbcUploadGrainSwitchStore gatewayStore = new JdbcUploadGrainSwitchStore(gateway);
        UploadSettingGatewayReader reader = new UploadSettingGatewayReader(new UploadSettingQueryService(
                new JdbcAccessAppStore(gateway), gatewayStore, (id, env, source) -> UploadSettingPrice.OFF, clock));
        UploadSettingGatewayReader.Setting setting = reader.find(enterpriseId, AccessEnv.PROD, "SRC-GW")
                .orElseThrow();
        assertThat(setting.grain()).isEqualTo("LINE");
        assertThat(setting.grainEffectiveFrom()).isEqualTo(LocalDate.of(2026, 9, 21));
        assertThat(setting.pendingSwitch().toGrain()).isEqualTo("DAILY_SUMMARY");
        assertThat(setting.pendingSwitch().effectiveDate()).isEqualTo(TODAY.plusDays(3));
        assertThat(setting.priceUpload().enabled()).isFalse();
        assertThat(new UploadGrainReader(gatewayStore).grainAt(enterpriseId, AccessEnv.PROD, "SRC-GW",
                TODAY.plusDays(3))).isEqualTo(UploadGrain.DAILY_SUMMARY);

        assertDenied("网关插入", () -> gatewayStore.insertPending(pendingOf(FIRST + 1)));
        assertDenied("网关撤销", () -> gatewayStore.cancel(enterpriseId, pending.switchId(), TODAY, 1L, "网关",
                AccessTime.now(clock)));
        assertDenied("网关标成已生效", () -> gatewayStore.activate(pending.switchId(), TODAY.plusDays(3),
                AccessTime.now(clock)));
        assertDenied("网关改", () -> gateway.update(
                "UPDATE " + TABLE + " SET status = 'CANCELLED' WHERE switch_id = 9640399"));
        assertDenied("网关删", () -> gateway.update(
                "DELETE FROM " + TABLE + " WHERE enterprise_id = 9640399 LIMIT 1"));
        assertDenied("网关清空", () -> gateway.execute("TRUNCATE TABLE " + TABLE));
        assertThat(admin.queryForObject("SELECT status FROM " + TABLE + " WHERE switch_id = ?", String.class,
                pending.switchId())).isEqualTo("PENDING");
    }

    private static UploadGrainSwitch pendingOf(long enterpriseId) {
        LocalDateTime now = AccessTime.now(new TestClock(START));
        return new UploadGrainSwitch(enterpriseId * 1000 + 901, enterpriseId, AccessEnv.PROD, "SRC-HQ",
                UploadGrain.LINE, UploadGrain.DAILY_SUMMARY, TODAY.plusDays(1), UploadGrainSwitchStatus.PENDING, 1L,
                "授权自检", now, null, null, null, null, now);
    }

    @Test
    void 业务后台服务的账号_到生效业务日期把切换标成已生效_下游的账号读得到() {
        long enterpriseId = FIRST + 1;
        registerSource(enterpriseId, AccessEnv.PROD, "SRC-HQ");
        TestClock clock = new TestClock(START);
        UploadGrainSwitch pending = AccessTestKit.call(AccessTestKit.admin(enterpriseId),
                () -> service(downstream, downstreamDataSource, clock).submit(AccessEnv.PROD, "SRC-HQ",
                        UploadGrain.DAILY_SUMMARY, TODAY.plusDays(1)));

        clock.set(TODAY.plusDays(1).atTime(0, 5).atZone(AccessTime.ZONE).toInstant());
        JdbcUploadGrainSwitchStore bizStore = new JdbcUploadGrainSwitchStore(biz);
        InMemoryNotificationPublisher notify = new InMemoryNotificationPublisher();
        UploadGrainActivator activator = new UploadGrainActivator(bizStore,
                new TransactionTemplate(new DataSourceTransactionManager(bizDataSource)), new InMemoryAuditLogger(),
                notify, clock);
        AuditActors.runAs(AuditActor.systemOnBehalfOf(enterpriseId, UploadGrainActivator.TASK),
                () -> activator.activate(bizStore.find(pending.switchId()).orElseThrow()));

        assertThat(notify.published()).hasSize(1);
        assertThat(notify.published().get(0).event()).isEqualTo(NotifyEvent.DN_GRAIN_SWITCH_EFFECTIVE);
        UploadGrainSwitch seenByDownstream = new JdbcUploadGrainSwitchStore(downstream)
                .findOwn(enterpriseId, pending.switchId()).orElseThrow();
        assertThat(seenByDownstream.status()).isEqualTo(UploadGrainSwitchStatus.ACTIVE);
        assertThat(seenByDownstream.activatedAt()).isEqualTo(LocalDateTime.of(2026, 12, 2, 0, 5));
        assertThat(AccessTestKit.call(AccessTestKit.admin(enterpriseId),
                () -> service(downstream, downstreamDataSource, clock).overview(AccessEnv.PROD)).sources().get(0)
                .grain()).isEqualTo(UploadGrain.DAILY_SUMMARY);
    }

    @Test
    void 授权脚本里_粒度切换表的授权正好是两条_下游业务服务读写_开放接入网关只读() {
        List<String> grants = RepoFiles.read("deploy/init/tidb/90-table-grants.sql").lines()
                .filter(line -> line.startsWith("GRANT ") && line.contains(" sdp_biz.upload_grain_")).toList();
        assertThat(grants).containsExactly(
                "GRANT SELECT, INSERT, UPDATE ON sdp_biz.upload_grain_switch TO 'sdp_downstream'@'%';",
                "GRANT SELECT ON sdp_biz.upload_grain_switch TO 'sdp_gateway'@'%';");
    }

    /** 各账号看自己的授权（迁移账号看不了别人的，所以不用它来看）。 */
    @Test
    void 库里实际的授权_下游业务服务和开放接入网关对粒度切换表也正好各一条_上游一条都没有() {
        List<String> actual = downstream.queryForList("SHOW GRANTS", String.class).stream()
                .filter(line -> line.contains("`upload_grain_")).toList();
        assertThat(actual).containsExactly(
                "GRANT SELECT,INSERT,UPDATE ON `sdp_biz`.`upload_grain_switch` TO 'sdp_downstream'@'%'");
        assertThat(upstream.queryForList("SHOW GRANTS", String.class)).as("上游查询服务")
                .isNotEmpty().noneMatch(line -> line.contains("`upload_grain_"));
        assertThat(gateway.queryForList("SHOW GRANTS", String.class).stream()
                .filter(line -> line.contains("`upload_grain_")).toList()).as("开放接入网关").containsExactly(
                        "GRANT SELECT ON `sdp_biz`.`upload_grain_switch` TO 'sdp_gateway'@'%'");
    }
}
