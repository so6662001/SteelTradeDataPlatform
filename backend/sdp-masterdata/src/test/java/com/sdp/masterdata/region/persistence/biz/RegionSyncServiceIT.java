package com.sdp.masterdata.region.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCode;
import com.sdp.common.paging.KeysetPage;
import com.sdp.masterdata.region.Region;
import com.sdp.masterdata.region.RegionChangeLogEntry;
import com.sdp.masterdata.region.RegionErrorCode;
import com.sdp.masterdata.region.RegionLevel;
import com.sdp.masterdata.region.RegionStatus;
import com.sdp.masterdata.region.RegionSyncBatch;
import com.sdp.masterdata.region.RegionSyncChange;
import com.sdp.masterdata.region.RegionSyncChangeType;
import com.sdp.masterdata.region.RegionSyncInput;
import com.sdp.masterdata.region.RegionSyncInput.Entry;
import com.sdp.masterdata.region.RegionSyncInput.Retire;
import com.sdp.masterdata.region.RegionSyncOrigin;
import com.sdp.masterdata.region.RegionSyncService;
import com.sdp.masterdata.region.RegionWarehouseEvent;
import com.sdp.masterdata.region.StatRegion;
import com.sdp.masterdata.region.WarehouseCommands;
import com.sdp.masterdata.region.WarehouseView;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 同步行政区划：拿一份清单和字典比对、生效，连真的 TiDB（PG-O08）。这也是以后用官方文件校正初始数据的办法。
 * 每个用例都从迁移脚本的初始数据开始（临时表 it_region_sync_ 开头），互不相干。
 */
@SdpIntegrationTest
class RegionSyncServiceIT {

    private RegionItDb db;
    private RegionSyncService service;

    @BeforeEach
    void createTables() {
        db = new RegionItDb("sync");
        db.create();
        service = db.regionSync;
        RegionItDb.loginAs(9_520_101L, "主数据管理员乙");
    }

    @AfterEach
    void dropTables() {
        RegionItDb.logout();
        db.close();
    }

    private static RegionSyncInput input(boolean full, List<Entry> entries, List<Retire> retired) {
        return new RegionSyncInput("2025 年版", "测试用的清单，不是官方文件", full, entries, retired);
    }

    private static Entry city(String code, String name, String parent) {
        return new Entry(code, name, RegionLevel.CITY, parent);
    }

    private static Entry district(String code, String name, String parent) {
        return new Entry(code, name, RegionLevel.DISTRICT, parent);
    }

    private static void assertRejected(ThrowingCallable call, ErrorCode expected) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BizException.class,
                e -> assertThat(e.errorCode()).isEqualTo(expected));
    }

    private int rows(String table) {
        return db.biz.queryForObject("SELECT COUNT(1) FROM " + table, Integer.class);
    }

    @Test
    void 比对_只算差异_不改任何数据_不留痕() {
        RegionSyncService.Preview preview = service.preview(input(false, List.of(
                district("320507", "相城区", "320500"), district("320508", "姑苏区", "320500"),
                city("320500", "苏州", "320000")), List.of()));

        assertThat(preview.baseSyncId()).isEqualTo(1L);
        assertThat(preview.plan().count(RegionSyncChangeType.ADDED)).isEqualTo(2);
        assertThat(preview.plan().count(RegionSyncChangeType.RENAMED)).isEqualTo(1);
        assertThat(preview.plan().changes()).extracting(RegionSyncChange::regionCode)
                .containsExactly("320500", "320507", "320508");
        assertThat(preview.warehouseCounts()).isEmpty();

        assertThat(rows(db.region)).isEqualTo(376);
        assertThat(rows(db.sync)).isEqualTo(1);
        assertThat(rows(db.item)).isZero();
        assertThat(rows(db.log)).isZero();
        assertThat(db.regions.find("320500").orElseThrow().name()).isEqualTo("苏州市");
        assertThat(db.audit.rows()).isEmpty();
        assertThat(db.events).isEmpty();
    }

    @Test
    void 生效_代码不变_名称和上级按清单改_新代码加进来_留下批次_逐条记录_变更日志_审计_事件() {
        List<Entry> entries = List.of(district("320507", "相城区", "320500"), district("320508", "姑苏区", "320500"),
                city("320500", "苏州", "320000"));
        long base = service.preview(input(false, entries, List.of())).baseSyncId();

        RegionSyncBatch batch = service.apply(input(false, entries, List.of()), base);

        assertThat(batch.syncSeq()).isEqualTo(2);
        assertThat(batch.version()).isEqualTo("2025 年版");
        assertThat(batch.origin()).isEqualTo(RegionSyncOrigin.IMPORT);
        assertThat(batch.sourceNote()).isEqualTo("测试用的清单，不是官方文件");
        assertThat(batch.addedCount()).isEqualTo(2);
        assertThat(batch.renamedCount()).isEqualTo(1);
        assertThat(batch.movedCount()).isZero();
        assertThat(batch.disabledCount()).isZero();
        assertThat(batch.operatorName()).isEqualTo("主数据管理员乙");
        assertThat(batch.appliedAt()).isNotNull();

        assertThat(db.regions.find("320500").orElseThrow().name()).isEqualTo("苏州");
        assertThat(db.regions.children("320500")).extracting(Region::code, Region::name, Region::level)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("320507", "相城区", RegionLevel.DISTRICT),
                        org.assertj.core.groups.Tuple.tuple("320508", "姑苏区", RegionLevel.DISTRICT));
        assertThat(db.regions.statRegionOf("320507")).contains(new StatRegion("320000", "320500"));
        assertThat(rows(db.region)).isEqualTo(378);
        assertThat(db.biz.queryForObject("SELECT sync_id FROM " + db.region + " WHERE region_code = '320507'",
                Long.class)).isEqualTo(batch.syncId());
        assertThat(db.biz.queryForObject("SELECT sync_id FROM " + db.region + " WHERE region_code = '320100'",
                Long.class)).isEqualTo(1L);

        // 概况跟着变
        assertThat(db.regionAdmin.summary().latest().syncId()).isEqualTo(batch.syncId());
        assertThat(db.regionAdmin.summary().enabledByLevel()).containsEntry(RegionLevel.DISTRICT, 2);

        // 逐条的记录
        KeysetPage<RegionSyncChange> changes = service.changes(batch.syncId(), null, 50);
        assertThat(changes.items()).extracting(RegionSyncChange::regionCode, RegionSyncChange::type)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("320500", RegionSyncChangeType.RENAMED),
                        org.assertj.core.groups.Tuple.tuple("320507", RegionSyncChangeType.ADDED),
                        org.assertj.core.groups.Tuple.tuple("320508", RegionSyncChangeType.ADDED));
        RegionSyncChange renamed = changes.items().get(0);
        assertThat(renamed.oldName()).isEqualTo("苏州市");
        assertThat(renamed.newName()).isEqualTo("苏州");
        assertThat(changes.nextCursor()).isNull();
        assertThat(service.changes(1L, null, 50).items()).as("初始数据那一批没有逐条的记录").isEmpty();

        // 变更日志
        assertThat(db.changeLogs.page(null, 10).items()).singleElement().satisfies(log -> {
            assertThat(log.objectType()).isEqualTo(RegionChangeLogEntry.ObjectType.REGION);
            assertThat(log.action()).isEqualTo(RegionChangeLogEntry.Action.SYNC);
            assertThat(log.objectId()).isEqualTo(Long.toString(batch.syncId()));
            assertThat(log.content()).contains("2025 年版").contains("新增 2").contains("更名 1");
            assertThat(log.impact()).isNull();
            assertThat(log.operatorName()).isEqualTo("主数据管理员乙");
        });

        // 审计和事件
        assertThat(db.audit.of(AuditAction.MASTER_DATA_CHANGE)).extracting(InMemoryAuditLogger.Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.SUCCESS);
        assertThat(db.lastAudit().objectType()).isEqualTo("REGION_SYNC");
        assertThat(db.lastAudit().objectId()).isEqualTo(Long.toString(batch.syncId()));
        assertThat(db.lastAudit().reason()).isEqualTo("测试用的清单，不是官方文件");
        assertThat(db.lastAudit().before().toJson()).contains("初始数据");
        assertThat(db.lastAudit().after().toJson()).contains("2025 年版");
        assertThat(db.events(RegionWarehouseEvent.RegionSynced.class)).containsExactly(
                new RegionWarehouseEvent.RegionSynced(batch.syncId(), "2025 年版", 3, 0));
    }

    @Test
    void 生效_撤并的代码只停用不删除_记下并入了哪个代码_以后还可以重新启用() {
        // 先加一个地级和它的一个县级，再把它们撤并掉
        service.apply(input(false, List.of(city("371200", "莱芜市", "370000"), district("371202", "莱城区", "371200")),
                List.of()), 1L);
        long base = db.syncs.latest().orElseThrow().syncId();

        RegionSyncBatch batch = service.apply(input(false, List.of(district("370116", "莱芜区", "370100")),
                List.of(new Retire("371200", "370100"), new Retire("371202", "370116"))), base);

        assertThat(batch.syncSeq()).isEqualTo(3);
        assertThat(batch.disabledCount()).isEqualTo(2);
        assertThat(batch.addedCount()).isEqualTo(1);
        assertThat(db.regions.find("371200")).contains(
                new Region("371200", "莱芜市", RegionLevel.CITY, "370000", RegionStatus.DISABLED, "370100"));
        assertThat(db.regions.find("371202").orElseThrow().successorCode()).isEqualTo("370116");
        // 停用的代码不出现在“启用的个数”里，但按代码还取得到（历史数据还指着它）
        assertThat(db.regions.children("370000")).extracting(Region::code).contains("371200");
        assertThat(db.regionAdmin.summary().enabledByLevel()).containsEntry(RegionLevel.CITY, 342)
                .containsEntry(RegionLevel.DISTRICT, 1);
        assertThat(service.changes(batch.syncId(), null, 50).items())
                .filteredOn(c -> c.type() == RegionSyncChangeType.DISABLED)
                .extracting(RegionSyncChange::regionCode, RegionSyncChange::successorCode)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("371200", "370100"),
                        org.assertj.core.groups.Tuple.tuple("371202", "370116"));
        assertThat(db.changeLogs.page(null, 10).items().get(0).impact()).isEqualTo("停用的地区里没有标准仓库");

        // 清单里又出现：重新启用，并入的记录清掉
        RegionSyncBatch again = service.apply(input(false, List.of(city("371200", "莱芜市", "370000")), List.of()),
                batch.syncId());
        assertThat(again.reenabledCount()).isEqualTo(1);
        assertThat(db.regions.find("371200")).contains(
                new Region("371200", "莱芜市", RegionLevel.CITY, "370000", RegionStatus.ENABLED, null));
    }

    @Test
    void 生效_停用的地区里还有标准仓库_仓库和它的所在地不动_写进影响评估_停用的地区不能再建仓库() {
        WarehouseView warehouse = db.warehouseAdmin.create(new WarehouseCommands.Create("钢城甲库", "370300", null, null,
                null, null));
        long id = warehouse.warehouse().warehouseId();

        RegionSyncService.Preview preview = service.preview(input(false, List.of(),
                List.of(new Retire("370300", "370100"))));
        assertThat(preview.warehouseCounts()).containsEntry("370300", 1);

        service.apply(input(false, List.of(), List.of(new Retire("370300", "370100"))), preview.baseSyncId());

        assertThat(db.changeLogs.page(null, 10).items().get(0).impact()).contains("1 个还有标准仓库");
        assertThat(db.warehouses.find(id).orElseThrow().cityCode()).isEqualTo("370300");
        assertThat(db.directory.statRegionOf(id)).contains(new StatRegion("370000", "370300"));
        assertThat(db.warehouseAdmin.get(id).regionName()).isEqualTo("山东省 · 淄博市");
        assertRejected(() -> db.warehouseAdmin.create(new WarehouseCommands.Create("钢城乙库", "370300", null, null,
                null, null)), RegionErrorCode.REGION_NOT_USABLE);
        assertThat(db.regionAdmin.detail("370300").warehouseCount()).isEqualTo(1);
    }

    @Test
    void 生效_清单是完整的_出现了的上级下面清单里没有的下级被停用_别的省不动() {
        service.apply(input(false, List.of(district("320507", "相城区", "320500"),
                district("320508", "姑苏区", "320500")), List.of()), 1L);
        long base = db.syncs.latest().orElseThrow().syncId();

        RegionSyncBatch batch = service.apply(input(true, List.of(city("320500", "苏州市", "320000"),
                district("320507", "相城区", "320500")), List.of()), base);

        assertThat(batch.disabledCount()).isEqualTo(1);
        assertThat(db.regions.find("320508").orElseThrow().enabled()).isFalse();
        assertThat(db.regions.find("320507").orElseThrow().enabled()).isTrue();
        // 苏州的上级江苏省不在清单里：江苏别的市不动；别的省也不动
        assertThat(db.regionAdmin.summary().enabledByLevel()).containsEntry(RegionLevel.CITY, 342)
                .containsEntry(RegionLevel.PROVINCE, 34);
    }

    @Test
    void 生效_清单不合法_没有变化_版本没写_都不生效也不留痕() {
        assertThatThrownBy(() -> service.apply(input(false, List.of(district("320507", "相城区", "320000")),
                List.of()), 1L)).isInstanceOfSatisfying(BizException.class, e -> {
                    assertThat(e.errorCode()).isEqualTo(RegionErrorCode.REGION_SYNC_INVALID);
                    assertThat(e.getMessage()).contains("320507");
                });
        assertRejected(() -> service.preview(input(false, List.of(), List.of())),
                RegionErrorCode.REGION_SYNC_INVALID);
        assertRejected(() -> service.apply(input(false, List.of(city("320500", "苏州市", "320000")), List.of()), 1L),
                RegionErrorCode.REGION_SYNC_NO_CHANGE);
        assertRejected(() -> service.apply(new RegionSyncInput(" ", "来源", false,
                List.of(city("320500", "苏州", "320000")), List.of()), 1L), CommonErrorCode.REQUIRED_FIELD_MISSING);
        assertRejected(() -> service.apply(new RegionSyncInput("2025", null, false,
                List.of(city("320500", "苏州", "320000")), List.of()), 1L), CommonErrorCode.REQUIRED_FIELD_MISSING);
        assertRejected(() -> service.apply(new RegionSyncInput("版".repeat(33), "来源", false,
                List.of(city("320500", "苏州", "320000")), List.of()), 1L), CommonErrorCode.INVALID_FIELD_FORMAT);

        assertThat(rows(db.sync)).isEqualTo(1);
        assertThat(rows(db.region)).isEqualTo(376);
        assertThat(rows(db.log)).isZero();
        assertThat(db.audit.rows()).isEmpty();
        assertThat(db.events).isEmpty();
    }

    @Test
    void 生效_比对以后字典被别人同步过_要重新比对() {
        List<Entry> mine = List.of(city("320500", "苏州", "320000"));
        long base = service.preview(input(false, mine, List.of())).baseSyncId();
        // 别人先生效了一批
        service.apply(input(false, List.of(city("320200", "无锡", "320000")), List.of()), base);
        db.audit.clear();

        assertRejected(() -> service.apply(input(false, mine, List.of()), base), RegionErrorCode.REGION_SYNC_STALE);

        assertThat(db.regions.find("320500").orElseThrow().name()).isEqualTo("苏州市");
        assertThat(rows(db.sync)).isEqualTo(2);
        assertThat(db.audit.rows()).isEmpty();
    }

    @Test
    void 生效_两个人同时生效_只有一个成功_另一个整批不生效() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CyclicBarrier barrier = new CyclicBarrier(2);
        List<List<Entry>> lists = List.of(
                List.of(city("320500", "苏州", "320000"), district("320507", "相城区", "320500")),
                List.of(city("320200", "无锡", "320000"), district("320205", "锡山区", "320200")));
        try {
            List<Future<Object>> futures = new ArrayList<>();
            for (List<Entry> entries : lists) {
                futures.add(pool.submit(() -> {
                    RegionItDb.loginAs(9_520_102L, "并发");
                    try {
                        barrier.await(10, TimeUnit.SECONDS);
                        return service.apply(input(false, entries, List.of()), 1L);
                    } catch (BizException e) {
                        return e.errorCode();
                    } finally {
                        RegionItDb.logout();
                    }
                }));
            }
            List<Object> results = List.of(futures.get(0).get(60, TimeUnit.SECONDS),
                    futures.get(1).get(60, TimeUnit.SECONDS));

            assertThat(results).filteredOn(RegionSyncBatch.class::isInstance).hasSize(1);
            assertThat(results).filteredOn(ErrorCode.class::isInstance)
                    .containsExactly(RegionErrorCode.REGION_SYNC_STALE);
        } finally {
            pool.shutdownNow();
        }
        // 只有一批生效：批次两行、新增的县级一个、逐条记录两条、变更日志一条
        assertThat(rows(db.sync)).isEqualTo(2);
        assertThat(rows(db.region)).isEqualTo(377);
        assertThat(rows(db.item)).isEqualTo(2);
        assertThat(rows(db.log)).isEqualTo(1);
        // 输的一方在哪一步被挡住取决于两个线程谁快：两人都过了“基准批次还是不是最新”的检查，输的一方在插入批次时被唯一键挡住，
        // 留下一条失败的留痕；赢的一方先提交了，输的一方在检查那一步就被挡住，和上面“别人先生效了一批”一样不留痕。
        // 两种都算对。不管哪一种，成功的留痕只有一条，失败的留痕最多一条而且原因是基准过期。
        assertThat(db.audit.rows()).filteredOn(r -> r.outcome() == AuditOutcome.SUCCESS).hasSize(1);
        assertThat(db.audit.rows()).filteredOn(r -> r.outcome() == AuditOutcome.FAILURE)
                .hasSizeLessThanOrEqualTo(1)
                .allMatch(r -> r.errorCode() == RegionErrorCode.REGION_SYNC_STALE.code());
    }

    @Test
    void 批次列表_从新到旧_逐条记录_都可以用游标翻页() {
        long base = 1L;
        for (int i = 1; i <= 4; i++) {
            base = service.apply(new RegionSyncInput("第 " + i + " 版", "来源", false,
                    List.of(district("32050" + i, "测试区" + i, "320500")), List.of()), base).syncId();
        }
        List<Entry> many = new ArrayList<>();
        for (int i = 10; i < 17; i++) {
            many.add(district("3202" + i, "测试区" + i, "320200"));
        }
        long last = service.apply(input(false, many, List.of()), base).syncId();

        KeysetPage<RegionSyncBatch> first = service.batches(null, 4);
        assertThat(first.items()).extracting(RegionSyncBatch::syncSeq).containsExactly(6, 5, 4, 3);
        assertThat(first.items().get(0).syncId()).isEqualTo(last);
        KeysetPage<RegionSyncBatch> second = service.batches(first.nextCursor(), 4);
        assertThat(second.items()).extracting(RegionSyncBatch::syncSeq).containsExactly(2, 1);
        assertThat(second.items().get(1).origin()).isEqualTo(RegionSyncOrigin.SEED);
        assertThat(second.nextCursor()).isNull();

        List<String> seen = new ArrayList<>();
        String cursor = null;
        do {
            KeysetPage<RegionSyncChange> page = service.changes(last, cursor, 3);
            page.items().forEach(change -> seen.add(change.regionCode()));
            cursor = page.nextCursor();
        } while (cursor != null);
        assertThat(seen).containsExactly("320210", "320211", "320212", "320213", "320214", "320215", "320216");

        KeysetPage<RegionChangeLogEntry> logs = db.regionAdmin.changeLogs(null, 2);
        assertThat(logs.items()).hasSize(2);
        assertThat(db.regionAdmin.changeLogs(logs.nextCursor(), 10).items()).hasSize(3);
    }
}
