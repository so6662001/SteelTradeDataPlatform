package com.sdp.access.rule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.access.AccessItDb;
import com.sdp.access.AccessTestKit;
import com.sdp.access.AccessTestKit.TestClock;
import com.sdp.access.AccessTestKit.TestIds;
import com.sdp.access.AccessTime;
import com.sdp.access.RepoFiles;
import com.sdp.access.gateway.UploadRuleGatewayReader;
import com.sdp.access.rule.UploadRuleService.Timing;
import com.sdp.access.rule.persistence.biz.JdbcUploadRuleStore;
import com.sdp.common.app.SdpApp;
import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditActors;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.zaxxer.hikari.HikariDataSource;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 核对 T-M2-04 加的表级授权，一条不多一条不少：下游业务服务的账号对规则版本表能查询、插入、更新，不能删除；
 * 开放接入网关的账号只能查询（拉生效规则、上传时按规则过滤），插入、更新、删除都不行；
 * 上游查询服务的账号读不了也写不了；业务后台服务的账号（库级权限）能把到期的版本标成生效中。
 *
 * <p>用的是正式表（迁移 V250 建的规则版本表）。写进去的企业标识是 9655301 至 9655304
 * （这条线专用的 9655000 至 9659999 里的），开始前和结束后都用迁移账号把这几家的行删掉，最多十几行。
 * 时钟是测试里拨的（从真的现在起），待生效的版本生效时间在四天以后；
 * 不在正式表上调“处理所有到期的”那个入口：拨快了的时钟会把别的企业还没到期的版本也当成到期。
 */
@SdpIntegrationTest
class UploadRuleGrantsIT {

    private static final long FIRST = 9_655_301L;
    private static final long LAST = 9_655_304L;
    private static final String TABLE = JdbcUploadRuleStore.DEFAULT_TABLE;
    /** 从真的现在起算（取整到秒）：待生效的版本生效时间在四天以后，哪天跑都不会被真的到期生效任务碰到。 */
    private static final Instant START = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    private static final LocalDateTime LATER = LocalDateTime.ofInstant(START, AccessTime.ZONE).plusDays(4);
    private static final UploadRuleDataType SALES = UploadRuleDataType.SALES;

    private static final UploadRuleCondition ONLY_WH01 = new UploadRuleCondition(UploadRuleMode.INCLUDE,
            UploadRuleDim.WAREHOUSE, UploadRuleOp.IN, List.of("WH01"));
    private static final UploadRuleCondition NO_BIG = new UploadRuleCondition(UploadRuleMode.EXCLUDE,
            UploadRuleDim.LINE_WEIGHT, UploadRuleOp.GT, List.of("500"));
    private static final UploadRuleCondition THICK = new UploadRuleCondition(UploadRuleMode.INCLUDE,
            UploadRuleDim.THICKNESS, UploadRuleOp.BETWEEN, List.of("2", "6"));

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
        }
    }

    /** 用下游业务服务的账号装一套服务：和应用里一样，只是审计在内存里、时钟可以拨。 */
    private static UploadRuleService service(TestClock clock) {
        JdbcUploadRuleStore store = new JdbcUploadRuleStore(downstream);
        TransactionTemplate tx = new TransactionTemplate(new DataSourceTransactionManager(downstreamDataSource));
        InMemoryAuditLogger audit = new InMemoryAuditLogger();
        return new UploadRuleService(store, new UploadRuleActivator(store, tx, audit, clock), tx, audit, new TestIds(),
                () -> 7, (dim, values) -> Optional.empty(), UploadRuleTrialSource.NONE,
                UploadRuleEnterpriseTraits.NONE, List.of(), clock);
    }

    /** 改草稿、试算、立即生效；做完把时钟往后拨一分钟。 */
    private static UploadRuleVersion saveNow(UploadRuleService service, TestClock clock, long enterpriseId,
            UploadRuleCondition... conditions) {
        UploadRuleVersion saved = AccessTestKit.call(AccessTestKit.admin(enterpriseId), () -> {
            service.putDraft(SALES, List.of(conditions));
            service.trial(SALES);
            return service.save(SALES, Timing.NOW, null, null);
        });
        clock.advance(Duration.ofMinutes(1));
        return saved;
    }

    /** 读一行的一列。不能用 SELECT COUNT(*) 来试：这个版本的 TiDB 对不引用任何列的计数不检查表级权限。 */
    private static String firstRowSql() {
        return "SELECT enterprise_id FROM " + TABLE + " WHERE enterprise_id = 9655399";
    }

    private static void assertDenied(String what, ThrowingCallable call) {
        assertThatThrownBy(call).as(what).isInstanceOf(DataAccessException.class).rootCause()
                .hasMessageContaining("command denied");
    }

    private static UploadRuleVersion draftOf(long enterpriseId) {
        LocalDateTime now = AccessTime.now(new TestClock(START));
        List<UploadRuleCondition> conditions = List.of(ONLY_WH01);
        return new UploadRuleVersion(enterpriseId * 1000 + 901, enterpriseId, SALES, null, UploadRuleStatus.DRAFT,
                conditions, UploadRuleConditions.digest(conditions), null, null, null, null, null, null, 1L, "授权自检",
                "DN_ADMIN", now, null, null, now, now);
    }

    @Test
    void 下游业务服务的账号_用给它的授权把改草稿_试算_保存_取消_回滚_看版本走通() {
        long enterpriseId = FIRST;
        TestClock clock = new TestClock(START);
        UploadRuleService service = service(clock);

        UploadRuleVersion first = saveNow(service, clock, enterpriseId);
        UploadRuleVersion second = saveNow(service, clock, enterpriseId, ONLY_WH01);
        AccessTestKit.as(AccessTestKit.admin(enterpriseId), () -> {
            service.putDraft(SALES, List.of(ONLY_WH01, NO_BIG));
            service.trial(SALES);
            UploadRuleVersion pending = service.save(SALES, Timing.AT, LATER, "四天后生效");
            assertThat(pending.status()).isEqualTo(UploadRuleStatus.PENDING);
            assertThat(service.overview(SALES).pending().version().versionId()).isEqualTo(pending.versionId());
            assertThat(service.cancel(pending.versionId()).status()).isEqualTo(UploadRuleStatus.DRAFT);
            assertThat(service.rollback(first.versionId()).rollbackOfVersionNo()).isEqualTo(1);
            assertThat(service.overview(SALES).effective().version().versionId()).isEqualTo(second.versionId());
            assertThat(service.page(SALES, null, 20).items()).extracting(view -> view.version().versionNo())
                    .containsExactly(2, 1);
            assertThat(service.version(first.versionId()).status()).isEqualTo(UploadRuleStatus.RETIRED);
            assertThat(service.dimensions(SALES).dims()).hasSize(18);
        });
        // 只读入口用下游的账号也读得了
        assertThat(new UploadRuleQueryService(new JdbcUploadRuleStore(downstream), clock)
                .effectiveAt(enterpriseId, SALES, null).orElseThrow().versionNo()).isEqualTo(2);
        assertThat(admin.queryForList("SELECT status FROM " + TABLE + " WHERE enterprise_id = ? ORDER BY version_id",
                String.class, enterpriseId)).containsExactly("RETIRED", "ACTIVE", "DRAFT");
    }

    @Test
    void 下游业务服务的账号_规则版本表不能删除也不能清空() {
        assertDenied("不能删除", () -> downstream.update(
                "DELETE FROM " + TABLE + " WHERE enterprise_id = 9655399 LIMIT 1"));
        assertDenied("不能清空", () -> downstream.execute("TRUNCATE TABLE " + TABLE));
        assertDenied("不能改表", () -> downstream.execute("ALTER TABLE " + TABLE + " ADD COLUMN it_rul_x INT NULL"));
    }

    @Test
    void 上游查询服务的账号_规则版本表读不了也写不了() {
        assertDenied("上游读", () -> upstream.queryForList(firstRowSql()));
        assertDenied("上游经只读入口读", () -> new UploadRuleQueryService(new JdbcUploadRuleStore(upstream),
                new TestClock(START)).effectiveAt(FIRST, SALES, null));
        assertDenied("上游插入", () -> new JdbcUploadRuleStore(upstream).insertDraft(draftOf(LAST)));
        assertDenied("上游改", () -> upstream.update(
                "UPDATE " + TABLE + " SET status = 'RETIRED' WHERE version_id = 9655399"));
        assertDenied("上游删", () -> upstream.update(
                "DELETE FROM " + TABLE + " WHERE enterprise_id = 9655399 LIMIT 1"));
    }

    @Test
    void 开放接入网关的账号_能拉生效规则_能按规则过滤_规则版本表插入更新删除都不行() {
        long enterpriseId = FIRST + 1;
        TestClock clock = new TestClock(START);
        UploadRuleService service = service(clock);
        UploadRuleVersion active = saveNow(service, clock, enterpriseId, ONLY_WH01, THICK, NO_BIG);
        UploadRuleVersion pending = AccessTestKit.call(AccessTestKit.admin(enterpriseId), () -> {
            service.putDraft(SALES, List.of(NO_BIG));
            service.trial(SALES);
            return service.save(SALES, Timing.AT, LATER, null);
        });

        // 网关的只读入口用网关自己的账号读得出来：只读规则版本表
        JdbcUploadRuleStore gatewayStore = new JdbcUploadRuleStore(gateway);
        UploadRuleGatewayReader reader = new UploadRuleGatewayReader(new UploadRuleQueryService(gatewayStore, clock));

        UploadRuleGatewayReader.EffectiveRule rule = reader.effective(enterpriseId, "SALES", true, null);
        assertThat(rule.dataType()).isEqualTo("SALES");
        assertThat(rule.versionNo()).isEqualTo(1);
        assertThat(rule.effectiveFrom()).isEqualTo(active.effectiveAt());
        assertThat(rule.include()).extracting(UploadRuleGatewayReader.Condition::dim)
                .containsExactly("warehouse", "thickness");
        assertThat(rule.include().get(1).op()).isEqualTo("BETWEEN");
        assertThat(rule.include().get(1).values()).containsExactly("2", "6");
        assertThat(rule.include()).allMatch(each -> !each.erpOnly());
        assertThat(rule.exclude()).hasSize(1);
        assertThat(rule.exclude().get(0).dim()).isEqualTo("lineWeight");
        assertThat(rule.exclude().get(0).erpOnly()).as("日汇总的来源系统：单笔吨位只能在 ERP 端过滤").isTrue();
        assertThat(reader.effective(enterpriseId, "SALES", false, null).exclude().get(0).erpOnly()).isFalse();
        assertThat(reader.effective(enterpriseId, "SALES", false, LATER).versionNo()).as("问将来：待生效的也算")
                .isEqualTo(2);
        UploadRuleGatewayReader.EffectiveRule none = reader.effective(enterpriseId, "INVENTORY", true, null);
        assertThat(none.versionNo()).isNull();
        assertThat(none.effectiveFrom()).isNull();
        assertThat(none.include()).isEmpty();
        assertThat(none.exclude()).isEmpty();
        assertThatThrownBy(() -> reader.effective(enterpriseId, "PRICE", false, null))
                .isInstanceOf(IllegalArgumentException.class);

        // 上传时按规则过滤：行用入口自己的类型，规格的键是上传报文里 specAttrs 的字段名
        List<UploadRuleGatewayReader.Row> rows = List.of(
                row("WH01", "PLATE", "30", Map.of("thickness", new BigDecimal("3"))),
                row("WH02", "PLATE", "30", Map.of("thickness", new BigDecimal("3"))),
                row("WH01", "PLATE", "30", Map.of("thickness", new BigDecimal("8"), "color", BigDecimal.ONE)),
                row("WH01", "CONSTRUCTION", "30", Map.of()),
                row("WH01", "PLATE", "600", Map.of("thickness", new BigDecimal("3"))));
        UploadRuleGatewayReader.Filtered<UploadRuleGatewayReader.Row> filtered = reader.filter(enterpriseId, "SALES",
                false, AccessTime.now(clock), rows, each -> each);
        assertThat(filtered.kept()).as("仓库不对的、厚度不在范围里的、单笔超过 500 吨的被过滤；建材不受板材的厚度条件影响")
                .containsExactly(rows.get(0), rows.get(3));
        assertThat(filtered.filtered()).isEqualTo(3);
        assertThat(filtered.undetermined()).isZero();
        assertThat(filtered.versionNo()).isEqualTo(1);
        assertThat(reader.filter(enterpriseId, "SALES", true, AccessTime.now(clock), rows, each -> each).filtered())
                .as("日汇总记录不按单笔吨位过滤").isEqualTo(2);
        assertThat(reader.filter(enterpriseId, "INVENTORY", false, AccessTime.now(clock), rows, each -> each).kept())
                .as("库存没有规则：全量").hasSize(5);
        assertThatThrownBy(() -> reader.filter(enterpriseId, "SALES", false, AccessTime.now(clock), rows, null))
                .isInstanceOf(IllegalArgumentException.class);

        assertDenied("网关插入", () -> gatewayStore.insertDraft(draftOf(LAST)));
        assertDenied("网关取消", () -> gatewayStore.cancel(enterpriseId, pending.versionId(), AccessTime.now(clock)));
        assertDenied("网关标成生效中", () -> gatewayStore.activate(pending.versionId(), LATER));
        assertDenied("网关改", () -> gateway.update(
                "UPDATE " + TABLE + " SET status = 'RETIRED' WHERE version_id = 9655399"));
        assertDenied("网关删", () -> gateway.update(
                "DELETE FROM " + TABLE + " WHERE enterprise_id = 9655399 LIMIT 1"));
        assertDenied("网关清空", () -> gateway.execute("TRUNCATE TABLE " + TABLE));
        assertThat(admin.queryForObject("SELECT status FROM " + TABLE + " WHERE version_id = ?", String.class,
                pending.versionId())).isEqualTo("PENDING");
    }

    private static UploadRuleGatewayReader.Row row(String warehouse, String template, String weight,
            Map<String, BigDecimal> specs) {
        return new UploadRuleGatewayReader.Row(LocalDate.of(2026, 11, 30), "HOT_ROLLED_COIL", "700201", "Q235B",
                "730001", warehouse, "320200", null, null, "TONNAGE", template, null, new BigDecimal(weight), null,
                specs);
    }

    @Test
    void 业务后台服务的账号_到生效时间把版本标成生效中_原来的标成已失效_下游的账号读得到() {
        long enterpriseId = FIRST + 2;
        TestClock clock = new TestClock(START);
        UploadRuleService service = service(clock);
        UploadRuleVersion first = saveNow(service, clock, enterpriseId, ONLY_WH01);
        UploadRuleVersion pending = AccessTestKit.call(AccessTestKit.admin(enterpriseId), () -> {
            service.putDraft(SALES, List.of(ONLY_WH01, NO_BIG));
            service.trial(SALES);
            return service.save(SALES, Timing.AT, LATER, null);
        });

        clock.set(LATER.plusMinutes(5).atZone(AccessTime.ZONE).toInstant());
        JdbcUploadRuleStore bizStore = new JdbcUploadRuleStore(biz);
        UploadRuleActivator activator = new UploadRuleActivator(bizStore,
                new TransactionTemplate(new DataSourceTransactionManager(bizDataSource)), new InMemoryAuditLogger(),
                clock);
        AuditActors.runAs(AuditActor.systemOnBehalfOf(enterpriseId, UploadRuleActivator.TASK),
                () -> activator.activate(bizStore.find(pending.versionId()).orElseThrow()));

        JdbcUploadRuleStore downstreamStore = new JdbcUploadRuleStore(downstream);
        UploadRuleVersion seen = downstreamStore.findOwn(enterpriseId, pending.versionId()).orElseThrow();
        assertThat(seen.status()).isEqualTo(UploadRuleStatus.ACTIVE);
        assertThat(seen.activatedAt()).isEqualTo(LATER.plusMinutes(5));
        assertThat(downstreamStore.findOwn(enterpriseId, first.versionId()).orElseThrow().status())
                .isEqualTo(UploadRuleStatus.RETIRED);
    }

    @Test
    void 授权脚本里_规则版本表的授权正好是两条_下游业务服务读写_开放接入网关只读() {
        List<String> grants = RepoFiles.read("deploy/init/tidb/90-table-grants.sql").lines()
                .filter(line -> line.startsWith("GRANT ") && line.contains(" sdp_biz.upload_rule_")).toList();
        assertThat(grants).containsExactly(
                "GRANT SELECT, INSERT, UPDATE ON sdp_biz.upload_rule_version TO 'sdp_downstream'@'%';",
                "GRANT SELECT ON sdp_biz.upload_rule_version TO 'sdp_gateway'@'%';");
    }

    /** 各账号看自己的授权（迁移账号看不了别人的，所以不用它来看）。 */
    @Test
    void 库里实际的授权_下游业务服务和开放接入网关对规则版本表也正好各一条_上游一条都没有() {
        assertThat(downstream.queryForList("SHOW GRANTS", String.class).stream()
                .filter(line -> line.contains("`upload_rule_")).toList()).containsExactly(
                        "GRANT SELECT,INSERT,UPDATE ON `sdp_biz`.`upload_rule_version` TO 'sdp_downstream'@'%'");
        assertThat(upstream.queryForList("SHOW GRANTS", String.class)).as("上游查询服务")
                .isNotEmpty().noneMatch(line -> line.contains("`upload_rule_"));
        assertThat(gateway.queryForList("SHOW GRANTS", String.class).stream()
                .filter(line -> line.contains("`upload_rule_")).toList()).as("开放接入网关").containsExactly(
                        "GRANT SELECT ON `sdp_biz`.`upload_rule_version` TO 'sdp_gateway'@'%'");
    }
}
