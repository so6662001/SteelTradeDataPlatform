package com.sdp.datagen;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.app.SdpDatabase;
import com.sdp.datagen.core.Checkpoint;
import com.sdp.datagen.core.CleanRunner;
import com.sdp.datagen.core.DomainGenerator;
import com.sdp.datagen.core.GenContext;
import com.sdp.datagen.core.GenIds;
import com.sdp.datagen.core.GenStore;
import com.sdp.datagen.core.GenTestSupport;
import com.sdp.datagen.core.LoadOptions;
import com.sdp.datagen.core.LoadRunner;
import com.sdp.datagen.core.ReferenceData.City;
import com.sdp.datagen.core.TableSpec;
import com.sdp.datagen.domain.buyer.BuyerGenerator;
import com.sdp.datagen.domain.enterprise.EnterpriseGenerator;
import com.sdp.datagen.domain.enterprise.EnterpriseLayout;
import com.sdp.datagen.domain.warehouse.WarehouseGenerator;
import com.sdp.datagen.persistence.biz.BizGenDatabase;
import com.sdp.datagen.scale.ScaleProfile;
import com.sdp.datagen.scale.ScaleTier;
import com.sdp.enterprise.EnterpriseProfile;
import com.sdp.enterprise.buyer.Buyer;
import com.sdp.enterprise.buyer.BuyerMember;
import com.sdp.enterprise.buyer.BuyerStatus;
import com.sdp.enterprise.buyer.BuyerType;
import com.sdp.enterprise.buyer.MemberRole;
import com.sdp.enterprise.buyer.MemberStatus;
import com.sdp.enterprise.persistence.biz.EnterpriseTables;
import com.sdp.enterprise.persistence.biz.JdbcBuyerStore;
import com.sdp.enterprise.persistence.biz.JdbcEnterpriseStore;
import com.sdp.enterprise.persistence.biz.JdbcSectorStatusEventStore;
import com.sdp.enterprise.persistence.biz.JdbcSectorStatusStore;
import com.sdp.enterprise.status.DownstreamStatus;
import com.sdp.enterprise.status.SectorStatus;
import com.sdp.enterprise.status.SectorStatusChangedEvent;
import com.sdp.masterdata.region.Warehouse;
import com.sdp.masterdata.region.WarehouseAlias;
import com.sdp.masterdata.region.WarehouseNames;
import com.sdp.masterdata.region.WarehouseStatus;
import com.sdp.masterdata.region.persistence.biz.JdbcWarehouseStore;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 在真的 TiDB 上跑造数工具的“造、查、清、查干净”，用的是照迁移脚本建的 it_datagen_ 临时表，不往正式的表里写。
 * 一条测试最多写七千行上下，每批不超过 500 行，做完清空。
 *
 * <p>正式的七张表上的效果（deploy/datagen.sh load S、clean）不在这里验证，在共用环境里手工跑，结果记在任务的汇报里。
 */
@SdpIntegrationTest
class DatagenLoadCleanIT {

    private static final TableSpec ENTERPRISE = EnterpriseGenerator.ENTERPRISE;
    private static final TableSpec STATUS = EnterpriseGenerator.STATUS;
    private static final TableSpec EVENT = EnterpriseGenerator.EVENT;
    private static final TableSpec BUYER = BuyerGenerator.BUYER;
    private static final TableSpec MEMBER = BuyerGenerator.MEMBER;
    private static final TableSpec WAREHOUSE = WarehouseGenerator.WAREHOUSE;
    private static final TableSpec ALIAS = WarehouseGenerator.ALIAS;
    private static final List<TableSpec> ALL = List.of(ENTERPRISE, STATUS, EVENT, BUYER, MEMBER, WAREHOUSE, ALIAS);

    private static final List<DomainGenerator> GENERATORS = Domains.generators();
    private static final LoadOptions OPTIONS = new LoadOptions(200, 1, 0);

    private static DatagenItDb db;

    @BeforeAll
    static void createTables() {
        db = DatagenItDb.create("it_datagen_lc_");
    }

    @AfterAll
    static void dropTables() {
        if (db != null) {
            db.close();
        }
    }

    @BeforeEach
    void empty() {
        db.truncate();
    }

    private static Function<SdpDatabase, GenStore> stores(GenStore store) {
        return database -> {
            assertThat(database).isEqualTo(SdpDatabase.BIZ);
            return store;
        };
    }

    private static GenContext context(ScaleProfile profile) {
        return new GenContext(profile, GenContext.DEFAULT_SEED, GenTestSupport.AS_OF, db.reference());
    }

    private static Checkpoint newCheckpoint(ScaleProfile profile) {
        return new Checkpoint(profile.name(), GenContext.DEFAULT_SEED, GenTestSupport.AS_OF);
    }

    /** 不连库把同样的数据再造一遍：库里应当正好是这些行。 */
    private static Map<TableSpec, List<String>> expected(GenContext context) {
        Map<TableSpec, List<String>> expected = new LinkedHashMap<>();
        for (DomainGenerator generator : GENERATORS) {
            GenTestSupport.generateAll(generator, context)
                    .forEach((table, rows) -> expected.put(table, DatagenItDb.text(rows)));
        }
        return expected;
    }

    private static Map<TableSpec, List<String>> inDatabase() {
        Map<TableSpec, List<String>> rows = new LinkedHashMap<>();
        ALL.forEach(table -> rows.put(table, db.rows(table)));
        return rows;
    }

    @Test
    void 用的是业务后台服务的账号_读到的行政区划是启用的地级() {
        assertThat(BizGenDatabase.ACCOUNT).isEqualTo("sdp_biz");
        assertThat(db.app().queryForObject("SELECT CURRENT_USER()", String.class)).startsWith("sdp_biz@");

        List<City> cities = db.reference().enabledCities();
        Long enabled = db.admin().queryForObject("SELECT COUNT(*) FROM md_region c JOIN md_region p "
                + "ON p.region_code = c.parent_code WHERE c.level = 2 AND c.status = 'ENABLED' "
                + "AND p.level = 1 AND p.status = 'ENABLED'", Long.class);
        assertThat(cities).hasSize(enabled.intValue()).hasSizeGreaterThanOrEqualTo(5)
                .isSortedAccordingTo((a, b) -> a.cityCode().compareTo(b.cityCode()));
        assertThat(cities).allSatisfy(city -> {
            assertThat(city.cityCode()).matches("\\d{6}");
            assertThat(city.provinceCode()).matches("\\d{2}0000");
            assertThat(city.name()).isNotBlank();
            assertThat(city.provinceName()).isNotBlank();
        });
    }

    @Test
    void S档_造进去_行数和内容都对_各模块自己读得回来_重复执行不多行_清得干净() {
        ScaleProfile profile = ScaleProfile.of(ScaleTier.S);
        GenContext context = context(profile);
        GenStore store = db.store(OPTIONS.batchRows());
        LoadRunner runner = new LoadRunner(GENERATORS, stores(store), OPTIONS);

        // 造
        LoadRunner.Result first = runner.run(context, newCheckpoint(profile), saved -> { });
        assertThat(first.tables()).allMatch(LoadRunner.TableResult::consistent);
        assertThat(first.submittedRows()).isEqualTo(935);
        assertThat(first.unitsSkipped()).isZero();
        assertThat(ALL.stream().mapToLong(db::count).sum()).as("迁移账号数出来的总行数").isEqualTo(935);
        // 库里的内容正好是生成器造的那些行，一列不差
        Map<TableSpec, List<String>> expected = expected(context);
        assertThat(inDatabase()).isEqualTo(expected);

        // 查：用企业模块、主数据模块自己的读法读回来
        readBackWithOwnersCode(context);

        // 重复执行：从头再造一遍，行数、内容都不变
        LoadRunner.Result again = runner.run(context, newCheckpoint(profile), saved -> { });
        assertThat(again.submittedRows()).isEqualTo(935);
        assertThat(again.tables()).allMatch(LoadRunner.TableResult::consistent);
        assertThat(inDatabase()).isEqualTo(expected);

        // 清：分批删，每批不超过 200 行
        CleanRunner.Result cleaned = new CleanRunner(GENERATORS, stores(store), OPTIONS).run();
        assertThat(cleaned.clean()).isTrue();
        assertThat(cleaned.deletedRows()).isEqualTo(935);
        // 查干净
        ALL.forEach(table -> assertThat(db.count(table)).as(table.name()).isZero());
        // 再清一次什么都删不出来
        assertThat(new CleanRunner(GENERATORS, stores(store), OPTIONS).run().deletedRows()).isZero();
    }

    private void readBackWithOwnersCode(GenContext context) {
        EnterpriseLayout layout = EnterpriseLayout.of(context);
        EnterpriseTables tables = EnterpriseTables.withPrefix(db.prefix());
        JdbcEnterpriseStore enterprises = new JdbcEnterpriseStore(db.app(), tables);
        JdbcSectorStatusStore statuses = new JdbcSectorStatusStore(db.app(), tables);
        JdbcSectorStatusEventStore events = new JdbcSectorStatusEventStore(db.app(), tables);
        JdbcBuyerStore buyers = new JdbcBuyerStore(db.app(), tables);

        // 企业档案
        EnterpriseProfile dual = enterprises.find(layout.upstreamId(0)).orElseThrow();
        assertThat(dual.upstream()).isTrue();
        assertThat(dual.downstream()).isTrue();
        assertThat(dual.name()).startsWith("造数厂家");
        assertThat(enterprises.findByCreditCode(GenIds.creditCode(dual.enterpriseId()))).contains(dual);
        List<Long> downstreamIds = new ArrayList<>();
        for (int d = 0; d < layout.downstream(); d++) {
            downstreamIds.add(layout.downstreamId(d));
        }
        assertThat(enterprises.findByIds(downstreamIds)).hasSize(200).allMatch(EnterpriseProfile::downstream);

        // 板块状态和事件：每家下游企业一行状态，版本号是几就有几条事件，最后一条事件走到的就是现在的状态
        List<DownstreamStatus> all = statuses.findByIds(downstreamIds);
        assertThat(all).hasSize(200);
        Map<SectorStatus, Integer> byStatus = new EnumMap<>(SectorStatus.class);
        for (DownstreamStatus status : all) {
            byStatus.merge(status.status(), 1, Integer::sum);
            List<SectorStatusChangedEvent> history = events.historyOf(status.enterpriseId(), 10);
            assertThat(history).hasSize((int) status.statusVersion());
            assertThat(history.get(history.size() - 1).toStatus()).isEqualTo(status.status());
        }
        assertThat(byStatus).containsOnly(Map.entry(SectorStatus.ONBOARDING, 8), Map.entry(SectorStatus.NORMAL, 180),
                Map.entry(SectorStatus.PAUSED, 6), Map.entry(SectorStatus.EXITING, 3),
                Map.entry(SectorStatus.EXITED, 3));
        assertThat(statuses.pageBefore(SectorStatus.PAUSED, Long.MAX_VALUE, 50)).hasSize(6);
        // 造出来的事件都算已经发出：补发器找不到要发的
        assertThat(events.enterprisesWithPending(0, 10)).isEmpty();
        // 冷静期都还没到：到期退出的任务找不到要办的
        assertThat(statuses.findDueExits(context.asOfStart(), 10)).isEmpty();

        // 购买主体：有效的正好是数据池数；集团名下有已生效的关联企业；关联钢厂的购买主体已归并到集团
        assertThat(buyers.countActiveBuyers()).isEqualTo(5);
        assertThat(layout.groups()).isEqualTo(1);
        Buyer group = buyers.findBuyerByPrincipal(layout.upstreamId(layout.principalOfGroup(0))).orElseThrow();
        assertThat(group.type()).isEqualTo(BuyerType.GROUP);
        assertThat(group.status()).isEqualTo(BuyerStatus.ACTIVE);
        List<BuyerMember> active = buyers.findMembers(group.buyerId(), MemberStatus.ACTIVE, 50);
        assertThat(active).extracting(BuyerMember::role)
                .contains(MemberRole.AFFILIATED_TRADER, MemberRole.AFFILIATED_MILL);
        BuyerMember mill = active.stream().filter(m -> m.role() == MemberRole.AFFILIATED_MILL).findFirst()
                .orElseThrow();
        Buyer merged = buyers.findBuyerByPrincipal(mill.enterpriseId()).orElseThrow();
        assertThat(merged.status()).isEqualTo(BuyerStatus.MERGED);
        assertThat(merged.mergedIntoBuyerId()).isEqualTo(group.buyerId());
        assertThat(buyers.findOpenMemberOf(mill.enterpriseId())).contains(mill);
        assertThat(buyers.findMembers(group.buyerId(), MemberStatus.PENDING_REVIEW, 50)).hasSize(1);

        // 标准仓库：各状态的个数、疑似重复的个数、别名的个数；按名称在所在城市里匹配得到
        JdbcWarehouseStore warehouses = new JdbcWarehouseStore(db.app(), db.tables().warehouse(),
                db.tables().alias());
        JdbcWarehouseStore.Counts counts = warehouses.counts();
        assertThat(counts.byStatus()).containsEntry(WarehouseStatus.ENABLED, 27)
                .containsEntry(WarehouseStatus.DISABLED, 2).containsEntry(WarehouseStatus.MERGED, 1);
        assertThat(counts.suspected()).isEqualTo(1);
        assertThat(warehouses.aliasCount()).isEqualTo(31);
        WarehouseGenerator.Layout placed = WarehouseGenerator.layout(context);
        for (int w = 0; w < placed.warehouses(); w++) {
            Warehouse warehouse = warehouses.find(WarehouseGenerator.warehouseId(w)).orElseThrow();
            assertThat(warehouse.cityCode()).isEqualTo(placed.cityOf(w).cityCode());
            List<WarehouseAlias> matched = warehouses.match(WarehouseNames.normalize(warehouse.name()),
                    warehouse.cityCode());
            // 已合并的仓库的名称成了目标仓库的别名，匹配到的是目标仓库
            long expectedId = warehouse.status() == WarehouseStatus.MERGED ? warehouse.mergedIntoId()
                    : warehouse.warehouseId();
            assertThat(matched).extracting(WarehouseAlias::warehouseId).containsExactly(expectedId);
        }
        // 仓库都挂在启用的地级行政区下面，省份代码也对
        Long orphan = db.admin().queryForObject("SELECT COUNT(*) FROM " + db.table(WAREHOUSE) + " w "
                + "LEFT JOIN md_region c ON c.region_code = w.city_code AND c.level = 2 AND c.status = 'ENABLED' "
                + "AND c.parent_code = w.province_code WHERE c.region_code IS NULL", Long.class);
        assertThat(orphan).isZero();
    }

    @Test
    void 造到一半断了_断点记着做完的单元_接着造出来的和一口气造的一样(@TempDir Path directory) {
        // 1,500 家下游企业：企业这个域有 8 个单元，一共七千行上下
        ScaleProfile profile = ScaleProfile.custom("T", 1_500, 20, 5);
        GenContext context = context(profile);
        GenStore real = db.store(500);
        LoadOptions options = new LoadOptions(500, 1, 0);

        // 第 9 批写不进去
        AtomicInteger batches = new AtomicInteger();
        GenStore failing = new GenStore() {
            @Override
            public void insert(TableSpec table, List<Object[]> rows) {
                if (batches.incrementAndGet() == 9) {
                    throw new IllegalStateException("模拟：数据库连不上了");
                }
                real.insert(table, rows);
            }

            @Override
            public long countGenerated(TableSpec table) {
                return real.countGenerated(table);
            }

            @Override
            public int deleteGenerated(TableSpec table, int limit) {
                return real.deleteGenerated(table, limit);
            }
        };
        Checkpoint checkpoint = newCheckpoint(profile);
        List<Integer> saves = new ArrayList<>();
        assertThatThrownBy(() -> new LoadRunner(GENERATORS, stores(failing), options).run(context, checkpoint,
                saved -> saves.add(saved.doneUnits("enterprise"))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("模拟");
        int done = checkpoint.doneUnits("enterprise");
        assertThat(done).as("断之前做完的单元记下来了").isBetween(1, 7);
        assertThat(saves).as("出错的时候断点存了一次").isNotEmpty().last().isEqualTo(done);
        assertThat(checkpoint.doneUnits("buyer")).isZero();
        long partial = db.count(ENTERPRISE);
        assertThat(partial).as("库里只有一部分").isBetween(1L, 1_500L);

        // 断点存到文件再读回来，接着造
        Path file = directory.resolve("checkpoint.properties");
        checkpoint.write(file);
        Checkpoint resumed = Checkpoint.read(file).orElseThrow();
        LoadRunner.Result result = new LoadRunner(GENERATORS, stores(real), options).run(context, resumed,
                saved -> { });
        assertThat(result.unitsSkipped()).isEqualTo(done);
        assertThat(result.tables()).allMatch(LoadRunner.TableResult::consistent);
        assertThat(inDatabase()).isEqualTo(expected(context));
        assertThat(ALL.stream().mapToLong(db::count).sum()).isLessThan(20_000);

        assertThat(new CleanRunner(GENERATORS, stores(real), options).run().clean()).isTrue();
        ALL.forEach(table -> assertThat(db.count(table)).as(table.name()).isZero());
    }

    @Test
    void 四个线程一起造_落到库里的和一个线程造的一样() {
        ScaleProfile profile = ScaleProfile.custom("T", 1_500, 20, 5);
        GenContext context = context(profile);
        GenStore store = db.store(300);
        LoadRunner.Result result = new LoadRunner(GENERATORS, stores(store), new LoadOptions(300, 4, 0))
                .run(context, newCheckpoint(profile), saved -> { });
        assertThat(result.tables()).allMatch(LoadRunner.TableResult::consistent);
        assertThat(inDatabase()).isEqualTo(expected(context));
        assertThat(new CleanRunner(GENERATORS, stores(store), OPTIONS).run().clean()).isTrue();
    }

    /**
     * 清理只认造数工具自己的标识段：种子企业、自动化测试的企业、雪花标识的数据、造数段里信用代码不是 XXGEN 的企业都不动。
     * 挂在造数企业、造数仓库名下的行（比如有人在页面上操作造数企业多出来的事件）跟着一起删。
     */
    @Test
    void 清理不动别人的数据_挂在造数企业和仓库名下的行一起删() {
        ScaleProfile profile = ScaleProfile.of(ScaleTier.S);
        GenContext context = context(profile);
        Map<TableSpec, List<Object[]>> sample = new LinkedHashMap<>();
        for (DomainGenerator generator : GENERATORS) {
            sample.putAll(GenTestSupport.generateAll(generator, context));
        }

        // 别人的数据：种子企业、I 线测试段的企业、雪花标识的企业，各带状态、事件、购买主体、归并关系
        long seed = 9_200_001L;
        long testing = 9_580_001L;
        long snowflake = 7_300_000_000_000_000_001L;
        int n = 0;
        for (long other : new long[] {seed, testing, snowflake}) {
            n++;
            db.insert(ENTERPRISE, with(ENTERPRISE, sample.get(ENTERPRISE).get(0), Map.of("enterprise_id", other,
                    "name", "别人的企业" + n + "有限公司", "credit_code", "91000000000000000" + n)));
            db.insert(STATUS, with(STATUS, sample.get(STATUS).get(0), Map.of("enterprise_id", other)));
            db.insert(EVENT, with(EVENT, sample.get(EVENT).get(0), Map.of("enterprise_id", other, "event_id",
                    snowflake + 100 + n)));
            db.insert(BUYER, with(BUYER, sample.get(BUYER).get(0), Map.of("buyer_id", other,
                    "principal_enterprise_id", other)));
        }
        db.insert(MEMBER, with(MEMBER, sample.get(MEMBER).get(0), Map.of("member_id", snowflake + 200, "buyer_id",
                seed, "enterprise_id", testing)));
        // 造数段里、但信用代码不是 XXGEN 开头的企业：不是造数工具造的，不删
        long inSegment = 8_999_000L;
        db.insert(ENTERPRISE, with(ENTERPRISE, sample.get(ENTERPRISE).get(0), Map.of("enterprise_id", inSegment,
                "name", "别人放在造数段里的企业有限公司", "credit_code", "910000000000000009")));
        // 别人建的仓库和它的名称：雪花标识，和造数的仓库在同一个城市，市内序号离得远
        Object[] firstWarehouse = sample.get(WAREHOUSE).get(0);
        String city = (String) GenTestSupport.value(WAREHOUSE, firstWarehouse, "city_code");
        db.insert(WAREHOUSE, with(WAREHOUSE, firstWarehouse, Map.of("warehouse_id", snowflake + 300,
                "warehouse_code", "WH-" + city + "-900", "city_seq", 900, "name", "别人的仓库",
                "address", "别人的地址一百号", "address_norm", "别人的地址一百号")));
        db.insert(ALIAS, with(ALIAS, sample.get(ALIAS).get(0), Map.of("alias_id", snowflake + 400, "warehouse_id",
                snowflake + 300, "alias", "别人的仓库", "alias_norm", "别人的仓库")));
        Map<TableSpec, List<String>> others = inDatabase();
        assertThat(others.values().stream().mapToInt(List::size).sum()).isEqualTo(16);

        // 造 S 档
        GenStore store = db.store(OPTIONS.batchRows());
        LoadRunner.Result loaded = new LoadRunner(GENERATORS, stores(store), OPTIONS).run(context,
                newCheckpoint(profile), saved -> { });
        assertThat(loaded.tables()).as("数行数只数造数工具自己的，别人的行不算进去")
                .allMatch(LoadRunner.TableResult::consistent);
        assertThat(ALL.stream().mapToLong(db::count).sum()).isEqualTo(935 + 16);

        // 有人在页面上操作了造数的企业和仓库：多出来的行标识是雪花的，但挂在造数企业、造数仓库名下
        long genTrader = GenIds.DOWNSTREAM_BASE + 150;
        db.insert(EVENT, with(EVENT, sample.get(EVENT).get(0), Map.of("enterprise_id", genTrader, "status_version",
                9L, "event_id", snowflake + 500)));
        db.insert(MEMBER, with(MEMBER, removed(sample.get(MEMBER)), Map.of("member_id", snowflake + 600,
                "enterprise_id", genTrader)));
        db.insert(ALIAS, with(ALIAS, sample.get(ALIAS).get(0), Map.of("alias_id", snowflake + 700, "alias",
                "页面上加的别名", "alias_norm", "页面上加的别名")));

        // 清
        CleanRunner.Result cleaned = new CleanRunner(GENERATORS, stores(store), OPTIONS).run();
        assertThat(cleaned.clean()).isTrue();
        assertThat(cleaned.deletedRows()).isEqualTo(935 + 3);
        assertThat(inDatabase()).as("别人的 16 行一行不少、一列不变").isEqualTo(others);
    }

    /** 造数工具用的标识被别的数据占了：不覆盖别人的行，做完以后行数核对报出来。 */
    @Test
    void 标识被别人的行占了_不覆盖_行数核对报出来() {
        ScaleProfile profile = ScaleProfile.of(ScaleTier.S);
        GenContext context = context(profile);
        Object[] first = GenTestSupport.generateAll(new EnterpriseGenerator(), context).get(ENTERPRISE).get(0);
        long taken = GenIds.UPSTREAM_BASE + 2;
        db.insert(ENTERPRISE, with(ENTERPRISE, first, Map.of("enterprise_id", taken, "name", "别人先占了这个标识有限公司",
                "credit_code", "910000000000000008")));
        List<String> before = db.rows(ENTERPRISE);

        GenStore store = db.store(OPTIONS.batchRows());
        LoadRunner.Result loaded = new LoadRunner(GENERATORS, stores(store), OPTIONS).run(context,
                newCheckpoint(profile), saved -> { });
        assertThat(loaded.consistent()).isFalse();
        LoadRunner.TableResult enterprise = loaded.tables().get(0);
        assertThat(enterprise.table()).isEqualTo(ENTERPRISE);
        assertThat(enterprise.planned()).isEqualTo(205);
        assertThat(enterprise.inDatabase()).isEqualTo(204);
        assertThat(db.rows(ENTERPRISE)).as("别人的那一行没有被改").containsAll(before);

        assertThat(new CleanRunner(GENERATORS, stores(store), OPTIONS).run().clean()).isTrue();
        assertThat(db.rows(ENTERPRISE)).as("清理以后别人的那一行还在").isEqualTo(before);
    }

    /** 照着一行改几列，得到另一行。 */
    private static Object[] with(TableSpec table, Object[] row, Map<String, Object> changes) {
        Object[] copy = row.clone();
        changes.forEach((column, value) -> {
            int index = table.columns().indexOf(column);
            assertThat(index).as(table.name() + "." + column).isNotNegative();
            copy[index] = value;
        });
        return copy;
    }

    /** 一条已经解除的归并关系：它不占“一家企业只有一条没结束的关系”的唯一键。 */
    private static Object[] removed(List<Object[]> members) {
        return members.stream().filter(m -> "REMOVED".equals(GenTestSupport.value(MEMBER, m, "status"))).findFirst()
                .orElseThrow();
    }
}
