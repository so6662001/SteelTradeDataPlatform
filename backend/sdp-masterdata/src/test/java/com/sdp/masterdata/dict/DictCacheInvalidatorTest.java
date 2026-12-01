package com.sdp.masterdata.dict;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.masterdata.category.CategoryChangeLogEntry;
import com.sdp.masterdata.category.CategoryEvent;
import com.sdp.masterdata.change.DictType;
import com.sdp.masterdata.dimension.DimensionChangeLogEntry;
import com.sdp.masterdata.dimension.DimensionEvent;
import com.sdp.masterdata.material.MaterialChangeLogEntry;
import com.sdp.masterdata.material.MaterialEvent;
import com.sdp.masterdata.mill.MillEvent;
import com.sdp.masterdata.region.RegionChangeLogEntry;
import com.sdp.masterdata.region.RegionWarehouseEvent;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 主数据变更生效时发的领域事件，经 Spring 的事件机制到了 {@link DictCacheInvalidator}，缓存不等信任期就用上新版本。
 */
class DictCacheInvalidatorTest {

    private final FakeDictSource source = FakeDictSource.sample();
    private DictCache cache;
    private AnnotationConfigApplicationContext context;

    @BeforeEach
    void start() {
        // 信任期一小时：只有失效通知到了，才会在这个测试里看到新版本
        cache = new DictCache(new DictAssembler(source, TransactionOperations.withoutTransaction()),
                DictSharedCache.NONE, new DictCache.Settings(Duration.ofHours(1), Duration.ZERO, Duration.ofMinutes(1),
                        1_000_000, Duration.ZERO, "t:dict:"));
        context = new AnnotationConfigApplicationContext();
        context.registerBean(DictCacheInvalidator.class, () -> new DictCacheInvalidator(cache));
        context.refresh();
    }

    @AfterEach
    void stop() {
        context.close();
    }

    static Stream<Object> 变更生效时发的事件() {
        return Stream.of(
                new CategoryEvent.AcceptanceChanged(List.of("PIPE"), List.of()),
                new CategoryEvent.CategoryChanged(1, "CONSTRUCTION", CategoryChangeLogEntry.Action.UPDATE),
                new CategoryEvent.ProductChanged(101, "CONSTRUCTION", CategoryChangeLogEntry.Action.UPDATE),
                new CategoryEvent.ProductMoved(101, "CONSTRUCTION", "PIPE"),
                new DimensionEvent(1, DimensionChangeLogEntry.ChangeType.SPEC_ADD,
                        DimensionChangeLogEntry.ObjectType.STD_VALUE, 201, 131, null,
                        DimensionChangeLogEntry.HistoryHandling.BACKFILL, false, "MC-TEST"),
                new MaterialEvent.GradeChanged(20001, "HRB400E", MaterialChangeLogEntry.Action.UPDATE),
                new MillEvent.MillChanged(31001, MaterialChangeLogEntry.Action.UPDATE),
                new MillEvent.BrandChanged(30001, List.of("PIPE"), MaterialChangeLogEntry.Action.UPDATE),
                new MillEvent.BrandOwnerChanged(30001, null, 9_625_001L),
                new RegionWarehouseEvent.RegionSynced(2, "2026", 3, 1));
    }

    @ParameterizedTest
    @MethodSource("变更生效时发的事件")
    void 听到事件_九种字典下一次查都重新核对版本号(Object event) {
        for (DictType type : DictType.values()) {
            cache.get(type);
        }
        for (DictType type : DictType.values()) {
            source.versions.put(type, "2026.12.01");
        }
        assertThat(cache.get(DictType.CATEGORY).version()).as("没有通知，信任期里还是旧的").isEqualTo("2026.11.01");

        context.publishEvent(event);

        for (DictType type : DictType.values()) {
            assertThat(cache.get(type).version()).as(type.code()).isEqualTo("2026.12.01");
        }
        assertThat(cache.stats().invalidations()).isEqualTo(DictType.values().length);
    }

    @Test
    void 标准仓库的事件不管_仓库不在字典里() {
        cache.get(DictType.REGION);
        source.versions.put(DictType.REGION, "2026.12.01");

        context.publishEvent(new RegionWarehouseEvent.WarehouseChanged(1, "WH01", "320500",
                RegionChangeLogEntry.Action.UPDATE));
        context.publishEvent(new RegionWarehouseEvent.WarehouseMerged(1, 2, "320500", 3));
        context.publishEvent("别的事件");

        assertThat(cache.stats().invalidations()).isZero();
        assertThat(cache.get(DictType.REGION).version()).isEqualTo("2026.11.01");
    }
}
