package com.sdp.masterdata.region.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCode;
import com.sdp.masterdata.region.Region;
import com.sdp.masterdata.region.RegionChangeLogEntry;
import com.sdp.masterdata.region.RegionChangeLogEntry.Action;
import com.sdp.masterdata.region.RegionErrorCode;
import com.sdp.masterdata.region.RegionLevel;
import com.sdp.masterdata.region.RegionStatus;
import com.sdp.masterdata.region.RegionWarehouseEvent;
import com.sdp.masterdata.region.StatRegion;
import com.sdp.masterdata.region.Warehouse;
import com.sdp.masterdata.region.WarehouseAdminService;
import com.sdp.masterdata.region.WarehouseAlias;
import com.sdp.masterdata.region.WarehouseCommands;
import com.sdp.masterdata.region.WarehouseMatch;
import com.sdp.masterdata.region.WarehouseStatus;
import com.sdp.masterdata.region.WarehouseView;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 标准仓库的新增、修改、启用、停用、合并，连真的 TiDB（US-O12、PG-O08）。
 * 表是照迁移脚本建的临时表（it_region_wh_ 开头），带着迁移脚本里的省级、地级初始数据；被测的组件用 sdp_biz 账号。
 */
@SdpIntegrationTest
class WarehouseAdminServiceIT {

    private static final String SUZHOU = "320500";
    private static final String WUXI = "320200";
    private static final String SHANGHAI = "310100";
    private static final String XIANGCHENG = "320507";
    private static final String BAOSHAN = "310113";

    private static RegionItDb db;
    private static WarehouseAdminService service;

    @BeforeAll
    static void createTables() {
        db = new RegionItDb("wh");
        db.create();
        // 初始数据里没有县级，这里放两个；再放一个停用的地级
        db.regions.insert(List.of(
                new Region(XIANGCHENG, "相城区", RegionLevel.DISTRICT, SUZHOU, RegionStatus.ENABLED, null),
                new Region(BAOSHAN, "宝山区", RegionLevel.DISTRICT, SHANGHAI, RegionStatus.ENABLED, null),
                new Region("329900", "测试停用市", RegionLevel.CITY, "320000", RegionStatus.DISABLED, null)), 1L);
        service = db.warehouseAdmin;
    }

    @AfterAll
    static void dropTables() {
        db.close();
    }

    @BeforeEach
    void login() {
        db.admin.execute("TRUNCATE TABLE " + db.warehouse);
        db.admin.execute("TRUNCATE TABLE " + db.alias);
        db.admin.execute("TRUNCATE TABLE " + db.log);
        db.audit.clear();
        db.events.clear();
        RegionItDb.loginAs(9_520_001L, "主数据管理员甲");
    }

    @AfterEach
    void logout() {
        RegionItDb.logout();
    }

    private static WarehouseCommands.Create draft(String name, String cityCode, String address, String... aliases) {
        return new WarehouseCommands.Create(name, cityCode, null, address, List.of(aliases), null);
    }

    private static WarehouseCommands.Update edit(WarehouseView view, WarehouseStatus status) {
        return new WarehouseCommands.Update(view.warehouse().name(), view.warehouse().address(), view.aliases(),
                status);
    }

    private static void assertRejected(ThrowingCallable call, ErrorCode expected) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BizException.class,
                e -> assertThat(e.errorCode()).isEqualTo(expected));
    }

    private static List<RegionChangeLogEntry> logs() {
        return db.changeLogs.page(null, 100).items();
    }

    private static int rows(String table) {
        return db.biz.queryForObject("SELECT COUNT(1) FROM " + table, Integer.class);
    }

    // ---------------------------------------------------------------- 新增

    @Test
    void 新增_生成编码_带出省市区_名称和别名进词表_留痕并发事件() {
        WarehouseView created = service.create(new WarehouseCommands.Create(" 望亭物流园 1 号库 ", SUZHOU, XIANGCHENG,
                "相城区望亭镇迎湖路 88 号", List.of("望亭1号库", "望亭一号库"), null));

        Warehouse row = created.warehouse();
        assertThat(row.warehouseCode()).isEqualTo("WH-320500-001");
        assertThat(row.name()).isEqualTo("望亭物流园 1 号库");
        assertThat(row.provinceCode()).isEqualTo("320000");
        assertThat(row.cityCode()).isEqualTo(SUZHOU);
        assertThat(row.districtCode()).isEqualTo(XIANGCHENG);
        assertThat(row.status()).isEqualTo(WarehouseStatus.ENABLED);
        assertThat(row.updatedAt()).isNotNull();
        assertThat(created.regionName()).isEqualTo("江苏省 · 苏州市 · 相城区");
        assertThat(created.cityName()).isEqualTo("苏州市");
        assertThat(created.aliases()).containsExactly("望亭1号库", "望亭一号库");

        List<WarehouseAlias> words = db.warehouses.aliasesOf(List.of(row.warehouseId()));
        assertThat(words).extracting(WarehouseAlias::aliasNorm, WarehouseAlias::kind, WarehouseAlias::source)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple("望亭物流园1号库", WarehouseAlias.Kind.NAME,
                                WarehouseAlias.Source.STANDARD),
                        org.assertj.core.groups.Tuple.tuple("望亭1号库", WarehouseAlias.Kind.ALIAS,
                                WarehouseAlias.Source.MANUAL),
                        org.assertj.core.groups.Tuple.tuple("望亭一号库", WarehouseAlias.Kind.ALIAS,
                                WarehouseAlias.Source.MANUAL));
        assertThat(words).allMatch(word -> word.cityCode().equals(SUZHOU));

        assertThat(logs()).singleElement().satisfies(log -> {
            assertThat(log.objectType()).isEqualTo(RegionChangeLogEntry.ObjectType.WAREHOUSE);
            assertThat(log.objectId()).isEqualTo(Long.toString(row.warehouseId()));
            assertThat(log.objectName()).isEqualTo("望亭物流园 1 号库");
            assertThat(log.action()).isEqualTo(Action.CREATE);
            assertThat(log.content()).contains("WH-320500-001").contains("别名 2 个");
            assertThat(log.operatorName()).isEqualTo("主数据管理员甲");
            assertThat(log.occurredAt()).isNotNull();
        });
        assertThat(db.audit.of(AuditAction.MASTER_DATA_CHANGE)).extracting(InMemoryAuditLogger.Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.SUCCESS);
        assertThat(db.lastAudit().objectType()).isEqualTo("WAREHOUSE");
        assertThat(db.lastAudit().objectId()).isEqualTo(Long.toString(row.warehouseId()));
        assertThat(db.lastAudit().after().toJson()).contains("望亭物流园 1 号库").contains("望亭一号库");
        assertThat(db.events(RegionWarehouseEvent.WarehouseChanged.class)).containsExactly(
                new RegionWarehouseEvent.WarehouseChanged(row.warehouseId(), "WH-320500-001", SUZHOU, Action.CREATE));
    }

    @Test
    void 新增_直辖市的仓库_所在市显示直辖市的名称() {
        WarehouseView created = service.create(new WarehouseCommands.Create("宝山钢材库", SHANGHAI, BAOSHAN, null,
                null, WarehouseStatus.DISABLED));

        assertThat(created.warehouse().warehouseCode()).isEqualTo("WH-310100-001");
        assertThat(created.warehouse().provinceCode()).isEqualTo("310000");
        assertThat(created.warehouse().status()).isEqualTo(WarehouseStatus.DISABLED);
        assertThat(created.warehouse().address()).isEmpty();
        assertThat(created.cityName()).isEqualTo("上海市");
        assertThat(created.regionName()).isEqualTo("上海市（市辖区） · 宝山区");
        assertThat(created.aliases()).isEmpty();
    }

    @Test
    void 新增_同一个市里序号接着往下排_不同的市各排各的() {
        assertThat(service.create(draft("苏州甲库", SUZHOU, null)).warehouse().warehouseCode())
                .isEqualTo("WH-320500-001");
        assertThat(service.create(draft("苏州乙库", SUZHOU, null)).warehouse().warehouseCode())
                .isEqualTo("WH-320500-002");
        assertThat(service.create(draft("无锡甲库", WUXI, null)).warehouse().warehouseCode())
                .isEqualTo("WH-320200-001");
    }

    @Test
    void 新增_同一个市里名称或别名归一以后和已有的重复_拒绝_不同的市可以同名() {
        service.create(draft("望亭物流园 1 号库", SUZHOU, null, "望亭A库"));
        int before = rows(db.warehouse);

        // 和标准名称重复：全角数字、没有空格
        assertRejected(() -> service.create(draft("望亭物流园１号库", SUZHOU, null)),
                RegionErrorCode.WAREHOUSE_NAME_CONFLICT);
        // 新仓库的名称和已有的别名重复：大小写不同
        assertRejected(() -> service.create(draft("望亭a库", SUZHOU, null)), RegionErrorCode.WAREHOUSE_NAME_CONFLICT);
        // 新仓库的别名和已有的标准名称重复
        assertThatThrownBy(() -> service.create(draft("另一个库", SUZHOU, null, "望亭物流园1号库")))
                .isInstanceOfSatisfying(BizException.class, e -> {
                    assertThat(e.errorCode()).isEqualTo(RegionErrorCode.WAREHOUSE_NAME_CONFLICT);
                    assertThat(e.getMessage()).contains("望亭物流园 1 号库").contains("标准名称");
                });
        assertThat(rows(db.warehouse)).isEqualTo(before);
        assertThat(rows(db.alias)).isEqualTo(2);
        assertThat(db.audit.rows()).filteredOn(r -> r.outcome() == AuditOutcome.FAILURE).isEmpty();

        // 不同的市可以同名
        assertThat(service.create(draft("望亭物流园 1 号库", WUXI, null, "望亭A库")).warehouse().warehouseCode())
                .isEqualTo("WH-320200-001");
    }

    @Test
    void 新增_自己的别名里有重复的或者和名称一样的_只留一个() {
        WarehouseView created = service.create(draft("望亭库", SUZHOU, null, "望亭 库", "望亭仓", "望亭仓", " 望亭仓 "));

        assertThat(created.aliases()).containsExactly("望亭仓");
        assertThat(rows(db.alias)).isEqualTo(2);
    }

    @Test
    void 新增_所在地区要选到启用的地级_区县要是它的下级() {
        assertRejected(() -> service.create(draft("甲库", "320000", null)), RegionErrorCode.REGION_NOT_USABLE);
        assertRejected(() -> service.create(draft("甲库", "999999", null)), RegionErrorCode.REGION_NOT_USABLE);
        assertRejected(() -> service.create(draft("甲库", "329900", null)), RegionErrorCode.REGION_NOT_USABLE);
        assertRejected(() -> service.create(draft("甲库", XIANGCHENG, null)), RegionErrorCode.REGION_NOT_USABLE);
        assertRejected(() -> service.create(new WarehouseCommands.Create("甲库", WUXI, XIANGCHENG, null, null, null)),
                RegionErrorCode.REGION_NOT_USABLE);
        assertRejected(() -> service.create(new WarehouseCommands.Create("甲库", SUZHOU, SUZHOU, null, null, null)),
                RegionErrorCode.REGION_NOT_USABLE);
        assertThat(rows(db.warehouse)).isZero();
        assertThat(db.audit.rows()).isEmpty();
    }

    @Test
    void 新增_名称为空或太长_别名太多_状态不能直接是已合并() {
        assertRejected(() -> service.create(draft(" ", SUZHOU, null)), CommonErrorCode.REQUIRED_FIELD_MISSING);
        assertRejected(() -> service.create(draft("库".repeat(65), SUZHOU, null)),
                CommonErrorCode.INVALID_FIELD_FORMAT);
        assertRejected(() -> service.create(draft("甲库", SUZHOU, "路".repeat(201))),
                CommonErrorCode.INVALID_FIELD_FORMAT);
        String[] tooMany = IntStream.rangeClosed(1, 51).mapToObj(i -> "别名" + i).toArray(String[]::new);
        assertRejected(() -> service.create(draft("甲库", SUZHOU, null, tooMany)),
                CommonErrorCode.INVALID_FIELD_FORMAT);
        assertRejected(() -> service.create(draft("甲库", SUZHOU, null, "别名", " ")),
                CommonErrorCode.INVALID_FIELD_FORMAT);
        assertRejected(() -> service.create(new WarehouseCommands.Create("甲库", SUZHOU, null, null, null,
                WarehouseStatus.MERGED)), CommonErrorCode.INVALID_FIELD_FORMAT);
        assertThat(rows(db.warehouse)).isZero();
    }

    @Test
    void 新增_没有登录_拒绝() {
        RegionItDb.logout();

        assertRejected(() -> service.create(draft("甲库", SUZHOU, null)), CommonErrorCode.UNAUTHENTICATED);
        assertThat(rows(db.warehouse)).isZero();
    }

    @Test
    void 新增_几个人同时在一个市里新增_编码不重复_序号连着() throws Exception {
        int threads = 4;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CyclicBarrier barrier = new CyclicBarrier(threads);
        try {
            List<Future<String>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                int n = i;
                futures.add(pool.submit(() -> {
                    RegionItDb.loginAs(9_520_010L + n, "并发" + n);
                    try {
                        barrier.await(10, TimeUnit.SECONDS);
                        return service.create(draft("并发库" + n, SUZHOU, null)).warehouse().warehouseCode();
                    } finally {
                        RegionItDb.logout();
                    }
                }));
            }
            List<String> codes = new ArrayList<>();
            for (Future<String> future : futures) {
                codes.add(future.get(60, TimeUnit.SECONDS));
            }
            assertThat(codes).containsExactlyInAnyOrder("WH-320500-001", "WH-320500-002", "WH-320500-003",
                    "WH-320500-004");
        } finally {
            pool.shutdownNow();
        }
        assertThat(rows(db.warehouse)).isEqualTo(threads);
        assertThat(rows(db.alias)).isEqualTo(threads);
        assertThat(logs()).hasSize(threads);
    }

    @Test
    void 新增_两个人同时新增同名的仓库_只有一个成功() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CyclicBarrier barrier = new CyclicBarrier(2);
        try {
            Callable<Object> task = () -> {
                RegionItDb.loginAs(9_520_020L, "并发");
                try {
                    barrier.await(10, TimeUnit.SECONDS);
                    return service.create(draft("同名库", SUZHOU, null));
                } catch (BizException e) {
                    return e.errorCode();
                } finally {
                    RegionItDb.logout();
                }
            };
            Future<Object> first = pool.submit(task);
            Future<Object> second = pool.submit(task);
            List<Object> results = List.of(first.get(60, TimeUnit.SECONDS), second.get(60, TimeUnit.SECONDS));

            assertThat(results).filteredOn(WarehouseView.class::isInstance).hasSize(1);
            assertThat(results).filteredOn(ErrorCode.class::isInstance)
                    .containsExactly(RegionErrorCode.WAREHOUSE_NAME_CONFLICT);
        } finally {
            pool.shutdownNow();
        }
        assertThat(rows(db.warehouse)).isEqualTo(1);
        assertThat(rows(db.alias)).isEqualTo(1);
    }

    // ---------------------------------------------------------------- 修改

    @Test
    void 修改_改名以后旧名称自动留作别名_别名可以增删_地址可以改() {
        WarehouseView created = service.create(draft("望亭物流园 1 号库", SUZHOU, "迎湖路 88 号", "望亭1号库", "望亭老库"));
        long id = created.warehouse().warehouseId();
        db.audit.clear();
        db.events.clear();

        WarehouseView updated = service.update(id, new WarehouseCommands.Update("望亭钢材物流库", "迎湖路 90 号",
                List.of("望亭1号库", "望亭新库"), WarehouseStatus.ENABLED));

        assertThat(updated.warehouse().name()).isEqualTo("望亭钢材物流库");
        assertThat(updated.warehouse().address()).isEqualTo("迎湖路 90 号");
        assertThat(updated.warehouse().warehouseCode()).isEqualTo("WH-320500-001");
        assertThat(updated.aliases()).containsExactlyInAnyOrder("望亭1号库", "望亭新库", "望亭物流园 1 号库");
        assertThat(db.warehouses.aliasesOf(List.of(id)))
                .extracting(WarehouseAlias::alias, WarehouseAlias::kind, WarehouseAlias::source)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple("望亭钢材物流库", WarehouseAlias.Kind.NAME,
                                WarehouseAlias.Source.STANDARD),
                        org.assertj.core.groups.Tuple.tuple("望亭1号库", WarehouseAlias.Kind.ALIAS,
                                WarehouseAlias.Source.MANUAL),
                        org.assertj.core.groups.Tuple.tuple("望亭新库", WarehouseAlias.Kind.ALIAS,
                                WarehouseAlias.Source.MANUAL),
                        org.assertj.core.groups.Tuple.tuple("望亭物流园 1 号库", WarehouseAlias.Kind.ALIAS,
                                WarehouseAlias.Source.RENAME));
        // 企业上传的还是旧名称：照样对得上
        assertThat(db.directory.matchByName("望亭物流园1号库", SUZHOU)).singleElement()
                .satisfies(match -> {
                    assertThat(match.warehouse().warehouseId()).isEqualTo(id);
                    assertThat(match.matchedBy()).isEqualTo(WarehouseAlias.Kind.ALIAS);
                });
        assertThat(db.directory.matchByName("望亭老库", SUZHOU)).isEmpty();

        RegionChangeLogEntry log = logs().get(0);
        assertThat(log.action()).isEqualTo(Action.UPDATE);
        assertThat(log.objectName()).isEqualTo("望亭钢材物流库");
        assertThat(log.content()).contains("名称由“望亭物流园 1 号库”改为“望亭钢材物流库”").contains("改了地址").contains("别名");
        assertThat(db.lastAudit().before().toJson()).contains("望亭物流园 1 号库").contains("望亭老库");
        assertThat(db.lastAudit().after().toJson()).contains("望亭钢材物流库").contains("望亭新库");
        assertThat(db.events(RegionWarehouseEvent.WarehouseChanged.class)).extracting(
                RegionWarehouseEvent.WarehouseChanged::action).containsExactly(Action.UPDATE);
    }

    @Test
    void 修改_把旧名称改回来_它从别名变回标准名称() {
        long id = service.create(draft("甲库", SUZHOU, null)).warehouse().warehouseId();
        service.update(id, new WarehouseCommands.Update("乙库", "", List.of(), WarehouseStatus.ENABLED));

        WarehouseView back = service.update(id, new WarehouseCommands.Update("甲库", "", List.of("乙库"),
                WarehouseStatus.ENABLED));

        assertThat(back.warehouse().name()).isEqualTo("甲库");
        assertThat(back.aliases()).containsExactly("乙库");
        assertThat(db.warehouses.aliasesOf(List.of(id))).filteredOn(w -> w.kind() == WarehouseAlias.Kind.NAME)
                .extracting(WarehouseAlias::alias).containsExactly("甲库");
        assertThat(rows(db.alias)).isEqualTo(2);
    }

    @Test
    void 修改_新的名称或别名和同市别的仓库重复_拒绝_什么都没改() {
        service.create(draft("甲库", SUZHOU, null, "甲仓"));
        WarehouseView second = service.create(draft("乙库", SUZHOU, null));
        long id = second.warehouse().warehouseId();
        db.audit.clear();

        assertRejected(() -> service.update(id, new WarehouseCommands.Update("甲 库", "", List.of(),
                WarehouseStatus.ENABLED)), RegionErrorCode.WAREHOUSE_NAME_CONFLICT);
        assertRejected(() -> service.update(id, new WarehouseCommands.Update("乙库", "", List.of("甲仓"),
                WarehouseStatus.ENABLED)), RegionErrorCode.WAREHOUSE_NAME_CONFLICT);

        assertThat(service.get(id).warehouse().name()).isEqualTo("乙库");
        assertThat(service.get(id).aliases()).isEmpty();
        assertThat(db.audit.rows()).isEmpty();
        assertThat(logs()).hasSize(2);
    }

    @Test
    void 修改_仓库不存在_名称为空_状态没给或者给了已合并() {
        long id = service.create(draft("甲库", SUZHOU, null)).warehouse().warehouseId();

        assertRejected(() -> service.update(404L, new WarehouseCommands.Update("甲库", "", List.of(),
                WarehouseStatus.ENABLED)), RegionErrorCode.WAREHOUSE_NOT_FOUND);
        assertRejected(() -> service.update(id, new WarehouseCommands.Update("", "", List.of(),
                WarehouseStatus.ENABLED)), CommonErrorCode.REQUIRED_FIELD_MISSING);
        assertRejected(() -> service.update(id, new WarehouseCommands.Update("甲库", "", List.of(), null)),
                CommonErrorCode.REQUIRED_FIELD_MISSING);
        assertRejected(() -> service.update(id, new WarehouseCommands.Update("甲库", "", List.of(),
                WarehouseStatus.MERGED)), CommonErrorCode.INVALID_FIELD_FORMAT);
        assertRejected(() -> service.get(404L), RegionErrorCode.WAREHOUSE_NOT_FOUND);
    }

    // ---------------------------------------------------------------- 启用、停用

    @Test
    void 停用_不再作为自动匹配的候选_名称仍然占着_所在地照样查得到_可以重新启用() {
        WarehouseView created = service.create(draft("甲库", SUZHOU, null, "甲仓"));
        long id = created.warehouse().warehouseId();
        db.events.clear();

        WarehouseView disabled = service.update(id, edit(created, WarehouseStatus.DISABLED));

        assertThat(disabled.warehouse().status()).isEqualTo(WarehouseStatus.DISABLED);
        assertThat(logs().get(0).action()).isEqualTo(Action.DISABLE);
        assertThat(logs().get(0).impact()).contains("不再作为自动匹配的候选");
        assertThat(db.lastAudit().summary()).isEqualTo("停用标准仓库");
        // 自动匹配找不到；要告诉企业“这个仓库已停用”时找得到
        assertThat(db.directory.matchByName("甲仓", SUZHOU)).isEmpty();
        assertThat(db.directory.matchByName("甲仓", SUZHOU, true)).extracting(m -> m.warehouse().warehouseId())
                .containsExactly(id);
        // 名称和别名仍然占着
        assertRejected(() -> service.create(draft("甲仓", SUZHOU, null)), RegionErrorCode.WAREHOUSE_NAME_CONFLICT);
        // 历史数据的归属不变
        assertThat(db.directory.statRegionOf(id)).contains(new StatRegion("320000", SUZHOU));

        WarehouseView enabled = service.update(id, edit(disabled, WarehouseStatus.ENABLED));

        assertThat(enabled.warehouse().status()).isEqualTo(WarehouseStatus.ENABLED);
        assertThat(logs().get(0).action()).isEqualTo(Action.ENABLE);
        assertThat(db.directory.matchByName("甲仓", SUZHOU)).hasSize(1);
        assertThat(db.events(RegionWarehouseEvent.WarehouseChanged.class))
                .extracting(RegionWarehouseEvent.WarehouseChanged::action)
                .containsExactly(Action.DISABLE, Action.ENABLE);
    }

    @Test
    void 状态变更用带条件的更新_读出来以后被别人改了状态_拒绝_不覆盖别人的修改() {
        WarehouseView created = service.create(draft("甲库", SUZHOU, null));
        long id = created.warehouse().warehouseId();
        Warehouse stale = created.warehouse();
        // 别人已经把它停用了
        service.update(id, edit(created, WarehouseStatus.DISABLED));
        // 这个人读到的还是停用以前的样子
        JdbcWarehouseStore staleStore = new JdbcWarehouseStore(db.biz, db.warehouse, db.alias) {
            @Override
            public Optional<Warehouse> find(long warehouseId) {
                return warehouseId == id ? Optional.of(stale) : super.find(warehouseId);
            }
        };
        WarehouseAdminService staleService = new WarehouseAdminService(staleStore, db.regions, db.changeLogs,
                db.bizTransaction, db.ids, db.audit, db.events::add);
        db.audit.clear();
        int logsBefore = logs().size();

        assertRejected(() -> staleService.update(id, new WarehouseCommands.Update("甲库改名", "", List.of(),
                WarehouseStatus.ENABLED)), RegionErrorCode.WAREHOUSE_STATE_CHANGED);

        Warehouse now = db.warehouses.find(id).orElseThrow();
        assertThat(now.status()).isEqualTo(WarehouseStatus.DISABLED);
        assertThat(now.name()).isEqualTo("甲库");
        assertThat(db.warehouses.aliasesOf(List.of(id))).extracting(WarehouseAlias::alias).containsExactly("甲库");
        assertThat(logs()).hasSize(logsBefore);
        assertThat(db.audit.rows()).extracting(InMemoryAuditLogger.Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.FAILURE);
        assertThat(db.audit.rows().get(1).errorCode()).isEqualTo(RegionErrorCode.WAREHOUSE_STATE_CHANGED.code());
        // 访问层：条件对不上时一行都不改
        assertThat(db.warehouses.update(id, WarehouseStatus.ENABLED, "x", "", "", WarehouseStatus.ENABLED, 1L))
                .isZero();
        assertThat(db.warehouses.update(id, WarehouseStatus.MERGED, "x", "", "", WarehouseStatus.ENABLED, 1L))
                .isZero();
    }

    // ---------------------------------------------------------------- 合并

    @Test
    void 合并_名称和别名迁到目标仓库_被合并的变成已合并_按旧名称找到的是目标仓库() {
        WarehouseView source = service.create(draft("望亭 1 号库", SUZHOU, null, "望亭一号", "望亭A"));
        WarehouseView target = service.create(draft("望亭物流园 1 号库", SUZHOU, null, "望亭物流园"));
        long sourceId = source.warehouse().warehouseId();
        long targetId = target.warehouse().warehouseId();
        db.audit.clear();
        db.events.clear();

        WarehouseCommands.MergePreview preview = service.previewMerge(sourceId, targetId);
        assertThat(preview.aliasMoveCount()).isEqualTo(3);
        assertThat(preview.source().warehouse().warehouseId()).isEqualTo(sourceId);
        assertThat(preview.target().warehouse().warehouseId()).isEqualTo(targetId);
        assertThat(db.audit.rows()).isEmpty();

        WarehouseView merged = service.merge(sourceId, targetId);

        assertThat(merged.warehouse().warehouseId()).isEqualTo(targetId);
        assertThat(merged.warehouse().status()).isEqualTo(WarehouseStatus.ENABLED);
        assertThat(merged.aliases()).containsExactlyInAnyOrder("望亭物流园", "望亭 1 号库", "望亭一号", "望亭A");
        Warehouse gone = db.warehouses.find(sourceId).orElseThrow();
        assertThat(gone.status()).isEqualTo(WarehouseStatus.MERGED);
        assertThat(gone.mergedIntoId()).isEqualTo(targetId);
        assertThat(service.get(sourceId).aliases()).isEmpty();
        assertThat(db.warehouses.aliasesOf(List.of(sourceId))).isEmpty();
        assertThat(db.warehouses.aliasesOf(List.of(targetId))).filteredOn(w -> w.source() == WarehouseAlias.Source.MERGE)
                .extracting(WarehouseAlias::alias).containsExactlyInAnyOrder("望亭 1 号库", "望亭一号", "望亭A");

        List<WarehouseMatch> matches = db.directory.matchByName("望亭1号库", SUZHOU);
        assertThat(matches).singleElement().satisfies(match -> {
            assertThat(match.warehouse().warehouseId()).isEqualTo(targetId);
            assertThat(match.matchedBy()).isEqualTo(WarehouseAlias.Kind.ALIAS);
        });
        assertThat(db.directory.locate(sourceId).orElseThrow().warehouseId()).isEqualTo(targetId);

        RegionChangeLogEntry log = logs().get(0);
        assertThat(log.action()).isEqualTo(Action.MERGE);
        assertThat(log.objectId()).isEqualTo(Long.toString(sourceId));
        assertThat(log.content()).contains("望亭物流园 1 号库").contains("3 个");
        assertThat(db.audit.rows()).extracting(InMemoryAuditLogger.Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.SUCCESS);
        assertThat(db.lastAudit().summary()).isEqualTo("合并标准仓库");
        assertThat(db.lastAudit().after().toJson()).contains("WH-320500-002");
        assertThat(db.events(RegionWarehouseEvent.WarehouseMerged.class)).containsExactly(
                new RegionWarehouseEvent.WarehouseMerged(sourceId, targetId, SUZHOU, 3));
    }

    @Test
    void 合并_停用的仓库也可以被合并_连着合并两次_合并关系压成一层() {
        WarehouseView a = service.create(draft("甲库", SUZHOU, null));
        WarehouseView b = service.create(draft("乙库", SUZHOU, null));
        WarehouseView c = service.create(draft("丙库", SUZHOU, null));
        long aId = a.warehouse().warehouseId();
        long bId = b.warehouse().warehouseId();
        long cId = c.warehouse().warehouseId();
        service.update(aId, edit(a, WarehouseStatus.DISABLED));

        service.merge(aId, bId);
        service.merge(bId, cId);

        assertThat(db.warehouses.find(aId).orElseThrow().mergedIntoId()).isEqualTo(cId);
        assertThat(db.warehouses.find(bId).orElseThrow().mergedIntoId()).isEqualTo(cId);
        assertThat(service.get(cId).aliases()).containsExactlyInAnyOrder("甲库", "乙库");
        assertThat(db.directory.matchByName("甲库", SUZHOU)).extracting(m -> m.warehouse().warehouseId())
                .containsExactly(cId);
        assertThat(db.directory.locate(aId).orElseThrow().warehouseId()).isEqualTo(cId);
    }

    @Test
    void 合并_不允许的情况_各有明确的错误码_什么都不改() {
        WarehouseView a = service.create(draft("甲库", SUZHOU, null));
        WarehouseView b = service.create(draft("乙库", SUZHOU, null));
        WarehouseView disabled = service.create(new WarehouseCommands.Create("停用库", SUZHOU, null, null, null,
                WarehouseStatus.DISABLED));
        WarehouseView other = service.create(draft("无锡库", WUXI, null));
        WarehouseView gone = service.create(draft("已合并库", SUZHOU, null));
        long aId = a.warehouse().warehouseId();
        long bId = b.warehouse().warehouseId();
        long goneId = gone.warehouse().warehouseId();
        service.merge(goneId, bId);
        db.audit.clear();
        int logsBefore = logs().size();

        // 仓库不存在
        assertRejected(() -> service.merge(404L, bId), RegionErrorCode.WAREHOUSE_NOT_FOUND);
        assertRejected(() -> service.merge(aId, 404L), RegionErrorCode.WAREHOUSE_NOT_FOUND);
        // 合并到自己
        assertRejected(() -> service.merge(aId, aId), RegionErrorCode.WAREHOUSE_MERGE_TARGET_UNAVAILABLE);
        // 跨市
        assertRejected(() -> service.merge(aId, other.warehouse().warehouseId()),
                RegionErrorCode.WAREHOUSE_MERGE_CROSS_CITY);
        // 目标是停用的
        assertRejected(() -> service.merge(aId, disabled.warehouse().warehouseId()),
                RegionErrorCode.WAREHOUSE_MERGE_TARGET_UNAVAILABLE);
        // 目标已经合并到别处
        assertRejected(() -> service.merge(aId, goneId), RegionErrorCode.WAREHOUSE_MERGE_TARGET_UNAVAILABLE);
        // 已合并是终态：不能再合并、再修改、再启用
        assertRejected(() -> service.merge(goneId, aId), RegionErrorCode.WAREHOUSE_MERGED);
        assertRejected(() -> service.update(goneId, new WarehouseCommands.Update("已合并库", "", List.of(),
                WarehouseStatus.ENABLED)), RegionErrorCode.WAREHOUSE_MERGED);
        assertRejected(() -> service.update(goneId, new WarehouseCommands.Update("已合并库", "", List.of(),
                WarehouseStatus.DISABLED)), RegionErrorCode.WAREHOUSE_MERGED);
        // 比对用的预览也是一样的规则
        assertRejected(() -> service.previewMerge(aId, other.warehouse().warehouseId()),
                RegionErrorCode.WAREHOUSE_MERGE_CROSS_CITY);
        assertRejected(() -> service.previewMerge(goneId, aId), RegionErrorCode.WAREHOUSE_MERGED);

        assertThat(db.warehouses.find(aId).orElseThrow().status()).isEqualTo(WarehouseStatus.ENABLED);
        assertThat(db.warehouses.find(goneId).orElseThrow().mergedIntoId()).isEqualTo(bId);
        assertThat(logs()).hasSize(logsBefore);
        assertThat(db.audit.rows()).isEmpty();
        // 访问层：已合并的不能再标成合并，停用的不能当目标
        assertThat(db.warehouses.markMerged(goneId, aId, 1L)).isZero();
        assertThat(db.warehouses.touchEnabled(disabled.warehouse().warehouseId(), 1L)).isZero();
        assertThat(db.warehouses.touchEnabled(goneId, 1L)).isZero();
    }

    @Test
    void 合并_两个人同时把一个仓库合并到不同的目标_只有一个成功() throws Exception {
        long sourceId = service.create(draft("甲库", SUZHOU, null, "甲仓")).warehouse().warehouseId();
        long firstTarget = service.create(draft("乙库", SUZHOU, null)).warehouse().warehouseId();
        long secondTarget = service.create(draft("丙库", SUZHOU, null)).warehouse().warehouseId();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CyclicBarrier barrier = new CyclicBarrier(2);
        try {
            List<Future<Object>> futures = new ArrayList<>();
            for (long targetId : List.of(firstTarget, secondTarget)) {
                futures.add(pool.submit(() -> {
                    RegionItDb.loginAs(9_520_030L, "并发");
                    try {
                        barrier.await(10, TimeUnit.SECONDS);
                        return service.merge(sourceId, targetId);
                    } catch (BizException e) {
                        return e.errorCode();
                    } finally {
                        RegionItDb.logout();
                    }
                }));
            }
            List<Object> results = List.of(futures.get(0).get(60, TimeUnit.SECONDS),
                    futures.get(1).get(60, TimeUnit.SECONDS));

            assertThat(results).filteredOn(WarehouseView.class::isInstance).hasSize(1);
            assertThat(results).filteredOn(ErrorCode.class::isInstance).containsExactly(RegionErrorCode.WAREHOUSE_MERGED);
        } finally {
            pool.shutdownNow();
        }
        Warehouse source = db.warehouses.find(sourceId).orElseThrow();
        assertThat(source.status()).isEqualTo(WarehouseStatus.MERGED);
        // 两个词只迁了一次，都在合并成功的那个目标上
        assertThat(db.warehouses.aliasesOf(List.of(source.mergedIntoId())))
                .filteredOn(w -> w.source() == WarehouseAlias.Source.MERGE).hasSize(2);
        assertThat(rows(db.alias)).isEqualTo(4);
    }

    // ---------------------------------------------------------------- 疑似重复

    @Test
    void 疑似重复_同市地址基本一样的启用仓库被标出来_不拦保存_停用或合并以后标记去掉() {
        WarehouseView first = service.create(draft("望亭物流园 1 号库", SUZHOU, "相城区望亭镇迎湖路 88 号"));
        WarehouseView second = service.create(draft("望亭 1 号库", SUZHOU, "相城区望亭镇迎湖路88号东门"));
        WarehouseView elsewhere = service.create(draft("无锡望亭库", WUXI, "相城区望亭镇迎湖路 88 号"));
        long firstId = first.warehouse().warehouseId();
        long secondId = second.warehouse().warehouseId();

        assertThat(first.warehouse().dupOfId()).isNull();
        assertThat(second.warehouse().dupOfId()).isEqualTo(firstId);
        assertThat(elsewhere.warehouse().dupOfId()).isNull();
        assertThat(logs().get(1).impact()).contains("疑似重复");
        assertThat(service.summary().suspected()).isEqualTo(1);
        assertThat(service.list(new WarehouseCommands.Query(null, null, null, true, null, 20)).items())
                .extracting(v -> v.warehouse().warehouseId()).containsExactly(secondId);

        // 被指着的那个停用了：标记去掉
        service.update(firstId, edit(first, WarehouseStatus.DISABLED));
        assertThat(db.warehouses.find(secondId).orElseThrow().dupOfId()).isNull();

        // 重新启用：这一次轮到它被标出来（另一个启用的仓库地址和它基本一样）
        WarehouseView reenabled = service.update(firstId, edit(service.get(firstId), WarehouseStatus.ENABLED));
        assertThat(reenabled.warehouse().dupOfId()).isEqualTo(secondId);

        // 合并以后两边都没有标记
        service.merge(firstId, secondId);
        assertThat(db.warehouses.find(firstId).orElseThrow().dupOfId()).isNull();
        assertThat(db.warehouses.find(secondId).orElseThrow().dupOfId()).isNull();
        assertThat(service.summary().suspected()).isZero();
    }

    @Test
    void 疑似重复_改了地址以后重新判断() {
        WarehouseView first = service.create(draft("甲库", SUZHOU, "相城区望亭镇迎湖路 88 号"));
        WarehouseView second = service.create(draft("乙库", SUZHOU, "相城区望亭镇迎湖路 88 号"));
        long firstId = first.warehouse().warehouseId();
        long secondId = second.warehouse().warehouseId();
        assertThat(second.warehouse().dupOfId()).isEqualTo(firstId);

        // 被指着的那个改了地址：指着它的标记去掉
        service.update(firstId, new WarehouseCommands.Update("甲库", "吴中区木渎镇金山路 1 号", List.of(),
                WarehouseStatus.ENABLED));
        assertThat(db.warehouses.find(secondId).orElseThrow().dupOfId()).isNull();

        // 再改回来：自己被标出来
        WarehouseView back = service.update(firstId, new WarehouseCommands.Update("甲库", "相城区望亭镇迎湖路 88 号",
                List.of(), WarehouseStatus.ENABLED));
        assertThat(back.warehouse().dupOfId()).isEqualTo(secondId);
    }

    // ---------------------------------------------------------------- 仓库所在地（D-20）和按名称查找

    @Test
    void US_O12_D20_销量和库存的地区口径按仓库所在地_取标准仓库所在的省和地级() {
        long suzhou = service.create(new WarehouseCommands.Create("苏州库", SUZHOU, XIANGCHENG, null, null, null))
                .warehouse().warehouseId();
        long shanghai = service.create(new WarehouseCommands.Create("上海库", SHANGHAI, BAOSHAN, null, null, null))
                .warehouse().warehouseId();
        long noDistrict = service.create(draft("无锡库", WUXI, null)).warehouse().warehouseId();

        // 县级不带出去：统计只到省和地级
        assertThat(db.directory.statRegionOf(suzhou)).contains(new StatRegion("320000", SUZHOU));
        assertThat(db.directory.statRegionOf(shanghai)).contains(new StatRegion("310000", SHANGHAI));
        assertThat(db.directory.statRegionOf(noDistrict)).contains(new StatRegion("320000", WUXI));
        assertThat(db.directory.statRegionOf(404L)).isEmpty();
        assertThat(db.directory.locate(suzhou).orElseThrow().districtCode()).isEqualTo(XIANGCHENG);
    }

    @Test
    void US_O12_D20_仓库停用或者合并以后_所在地照样查得到_合并的按合并到的仓库() {
        WarehouseView a = service.create(draft("甲库", SUZHOU, null));
        WarehouseView b = service.create(draft("乙库", SUZHOU, null));
        long aId = a.warehouse().warehouseId();

        service.update(aId, edit(a, WarehouseStatus.DISABLED));
        assertThat(db.directory.statRegionOf(aId)).contains(new StatRegion("320000", SUZHOU));

        service.merge(aId, b.warehouse().warehouseId());
        assertThat(db.directory.statRegionOf(aId)).contains(new StatRegion("320000", SUZHOU));
        assertThat(db.directory.locate(aId).orElseThrow().warehouseCode()).isEqualTo("WH-320500-002");
    }

    @Test
    void 按企业上传的仓库名找标准仓库_归一以后和名称别名精确比对_不给市时不同市的同名仓库都返回() {
        long suzhou = service.create(draft("望亭物流园 1 号库", SUZHOU, null, "望亭A库")).warehouse().warehouseId();
        long wuxi = service.create(draft("望亭物流园 1 号库", WUXI, null)).warehouse().warehouseId();

        assertThat(db.directory.matchByName(" 望亭物流园１号库 ", SUZHOU)).singleElement().satisfies(match -> {
            assertThat(match.warehouse().warehouseId()).isEqualTo(suzhou);
            assertThat(match.matchedBy()).isEqualTo(WarehouseAlias.Kind.NAME);
        });
        assertThat(db.directory.matchByName("望亭a库", SUZHOU)).singleElement()
                .satisfies(match -> assertThat(match.matchedBy()).isEqualTo(WarehouseAlias.Kind.ALIAS));
        assertThat(db.directory.matchByName("望亭A库", WUXI)).isEmpty();
        // 不是包含匹配
        assertThat(db.directory.matchByName("望亭物流园", SUZHOU)).isEmpty();
        assertThat(db.directory.matchByName("  ", SUZHOU)).isEmpty();
        assertThat(db.directory.matchByName(null, null)).isEmpty();
        // 不知道在哪个市：两个都返回，按编码排
        assertThat(db.directory.matchByName("望亭物流园1号库", null)).extracting(m -> m.warehouse().warehouseId())
                .containsExactly(wuxi, suzhou);
        assertThat(db.directory.find(suzhou).orElseThrow().name()).isEqualTo("望亭物流园 1 号库");
        assertThat(db.directory.find(404L)).isEmpty();
    }

    // ---------------------------------------------------------------- 列表和概况

    @Test
    void 列表_按地区_关键字_状态筛选_默认不带已合并的() {
        WarehouseView a = service.create(new WarehouseCommands.Create("望亭甲库", SUZHOU, XIANGCHENG, null,
                List.of("老甲仓"), null));
        WarehouseView b = service.create(draft("木渎乙库", SUZHOU, null));
        WarehouseView c = service.create(new WarehouseCommands.Create("无锡丙库", WUXI, null, null, null,
                WarehouseStatus.DISABLED));
        WarehouseView d = service.create(new WarehouseCommands.Create("宝山丁库", SHANGHAI, BAOSHAN, null, null, null));
        WarehouseView e = service.create(draft("望亭戊库", SUZHOU, null));
        service.merge(e.warehouse().warehouseId(), a.warehouse().warehouseId());

        // 默认：启用和停用的，按编码升序
        assertThat(codes(new WarehouseCommands.Query(null, null, null, false, null, 20)))
                .containsExactly("WH-310100-001", "WH-320200-001", "WH-320500-001", "WH-320500-002");
        // 按地区：省、市、区县
        assertThat(codes(new WarehouseCommands.Query("320000", null, null, false, null, 20)))
                .containsExactly("WH-320200-001", "WH-320500-001", "WH-320500-002");
        assertThat(codes(new WarehouseCommands.Query(SUZHOU, null, null, false, null, 20)))
                .containsExactly("WH-320500-001", "WH-320500-002");
        assertThat(codes(new WarehouseCommands.Query(XIANGCHENG, null, null, false, null, 20)))
                .containsExactly("WH-320500-001");
        // 按状态
        assertThat(codes(new WarehouseCommands.Query(null, null, WarehouseStatus.DISABLED, false, null, 20)))
                .containsExactly("WH-320200-001");
        assertThat(codes(new WarehouseCommands.Query(null, null, WarehouseStatus.MERGED, false, null, 20)))
                .containsExactly("WH-320500-003");
        // 关键字：名称里包含、别名里包含（合并迁进来的也算）、编码的开头
        assertThat(codes(new WarehouseCommands.Query(null, "乙", null, false, null, 20)))
                .containsExactly("WH-320500-002");
        assertThat(codes(new WarehouseCommands.Query(null, "老甲", null, false, null, 20)))
                .containsExactly("WH-320500-001");
        assertThat(codes(new WarehouseCommands.Query(null, "戊", null, false, null, 20)))
                .containsExactly("WH-320500-001");
        assertThat(codes(new WarehouseCommands.Query(null, "wh-3205", null, false, null, 20)))
                .containsExactly("WH-320500-001", "WH-320500-002");
        assertThat(codes(new WarehouseCommands.Query(WUXI, "库", null, false, null, 20)))
                .containsExactly("WH-320200-001");
        assertThat(codes(new WarehouseCommands.Query(null, "没有这个词", null, false, null, 20))).isEmpty();
        // 关键字里的通配符按原样匹配
        assertThat(codes(new WarehouseCommands.Query(null, "%", null, false, null, 20))).isEmpty();
        assertThat(codes(new WarehouseCommands.Query(null, "_", null, false, null, 20))).isEmpty();

        WarehouseView listed = service.list(new WarehouseCommands.Query(XIANGCHENG, null, null, false, null, 20))
                .items().get(0);
        assertThat(listed.regionName()).isEqualTo("江苏省 · 苏州市 · 相城区");
        assertThat(listed.aliases()).containsExactlyInAnyOrder("老甲仓", "望亭戊库");
        assertThat(b.warehouse().warehouseCode()).isEqualTo("WH-320500-002");
        assertThat(c.warehouse().status()).isEqualTo(WarehouseStatus.DISABLED);
        assertThat(d.cityName()).isEqualTo("上海市");

        assertRejected(() -> service.list(new WarehouseCommands.Query("999999", null, null, false, null, 20)),
                RegionErrorCode.REGION_NOT_FOUND);
        assertRejected(() -> service.list(new WarehouseCommands.Query(null, null, null, false, null, 0)),
                CommonErrorCode.INVALID_FIELD_FORMAT);
        assertRejected(() -> service.list(new WarehouseCommands.Query(null, null, null, false, null, 101)),
                CommonErrorCode.INVALID_FIELD_FORMAT);
    }

    @Test
    void 列表_翻页_用游标接着往下取_不重不漏() {
        for (int i = 1; i <= 7; i++) {
            service.create(draft("翻页库" + i, SUZHOU, null));
        }

        List<String> seen = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            WarehouseCommands.Page page = service.list(new WarehouseCommands.Query(SUZHOU, "翻页", null, false,
                    cursor, 3));
            page.items().forEach(view -> seen.add(view.warehouse().warehouseCode()));
            assertThat(page.keywordTruncated()).isFalse();
            cursor = page.nextCursor();
            pages++;
        } while (cursor != null);

        assertThat(pages).isEqualTo(3);
        assertThat(seen).containsExactly("WH-320500-001", "WH-320500-002", "WH-320500-003", "WH-320500-004",
                "WH-320500-005", "WH-320500-006", "WH-320500-007");
    }

    @Test
    void 概况_各状态的个数_疑似重复的个数_别名的个数不含标准名称() {
        WarehouseView a = service.create(draft("甲库", SUZHOU, "相城区望亭镇迎湖路 88 号", "甲仓", "甲栈"));
        service.create(draft("乙库", SUZHOU, "相城区望亭镇迎湖路 88 号"));
        service.create(new WarehouseCommands.Create("丙库", WUXI, null, null, List.of("丙仓"), WarehouseStatus.DISABLED));
        WarehouseView d = service.create(draft("丁库", SUZHOU, null));
        service.merge(d.warehouse().warehouseId(), a.warehouse().warehouseId());

        WarehouseCommands.Summary summary = service.summary();

        assertThat(summary.enabled()).isEqualTo(2);
        assertThat(summary.disabled()).isEqualTo(1);
        assertThat(summary.merged()).isEqualTo(1);
        assertThat(summary.suspected()).isEqualTo(1);
        // 甲仓、甲栈、丙仓，加上合并迁进来的“丁库”
        assertThat(summary.aliasCount()).isEqualTo(4);
    }

    private static List<String> codes(WarehouseCommands.Query query) {
        return service.list(query).items().stream().map(view -> view.warehouse().warehouseCode()).toList();
    }
}
