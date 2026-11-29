package com.sdp.masterdata.region.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.BizException;
import com.sdp.masterdata.region.Region;
import com.sdp.masterdata.region.RegionAdminService;
import com.sdp.masterdata.region.RegionErrorCode;
import com.sdp.masterdata.region.RegionLevel;
import com.sdp.masterdata.region.RegionStatus;
import com.sdp.masterdata.region.RegionSyncBatch;
import com.sdp.masterdata.region.RegionSyncOrigin;
import com.sdp.masterdata.region.RegionView;
import com.sdp.masterdata.region.StatRegion;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * 省、市字典：迁移脚本里的初始数据自己对不对得上，以及字典的查询，连真的 TiDB。
 * 表是照迁移脚本建的临时表（it_region_dict_ 开头），数据就是迁移脚本 V46 里的那一份。
 *
 * <p>这里只能查出“自己和自己对不上”的错（层级、上级、代码的写法、个数），查不出“和官方文件不一样”的错：
 * 这份清单是凭记忆整理的，没有对照官方文件核对过。
 */
@SdpIntegrationTest
class RegionDictionaryIT {

    private static RegionItDb db;

    @BeforeAll
    static void createTables() {
        db = new RegionItDb("dict");
        db.create();
    }

    @AfterAll
    static void dropTables() {
        db.close();
    }

    // ---------------------------------------------------------------- 初始数据

    @Test
    void 初始数据_省级34个_地级一层342个_没有县级_全部启用() {
        Map<String, Region> all = db.regions.loadAll();

        assertThat(all.values()).filteredOn(r -> r.level() == RegionLevel.PROVINCE).hasSize(34);
        assertThat(all.values()).filteredOn(r -> r.level() == RegionLevel.CITY).hasSize(342);
        assertThat(all.values()).filteredOn(r -> r.level() == RegionLevel.DISTRICT).isEmpty();
        assertThat(all.values()).allMatch(Region::enabled);
        assertThat(all.values()).allMatch(r -> r.successorCode() == null);
        assertThat(all).hasSize(376);
    }

    @Test
    void 初始数据_代码的写法和层级对得上_地级的上级是同一个省() {
        Map<String, Region> all = db.regions.loadAll();

        for (Region region : all.values()) {
            assertThat(region.code()).as("代码要是 6 位数字").matches("[0-9]{6}");
            assertThat(region.name()).as(region.code()).isNotBlank().doesNotContain(" ");
            if (region.level() == RegionLevel.PROVINCE) {
                assertThat(region.code()).as("省级代码后四位是 0").endsWith("0000");
                assertThat(region.parentCode()).isNull();
            } else {
                assertThat(region.code()).as("地级代码后两位是 0").endsWith("00").doesNotEndWith("0000");
                assertThat(region.parentCode()).as(region.code() + " 的上级").isEqualTo(
                        region.code().substring(0, 2) + "0000");
                assertThat(all.get(region.parentCode())).as(region.code() + " 的上级要在字典里").isNotNull()
                        .matches(parent -> parent.level() == RegionLevel.PROVINCE);
            }
        }
    }

    @Test
    void 初始数据_同一个省里地级的名称不重复_省级名称不重复() {
        Map<String, Region> all = db.regions.loadAll();

        assertThat(all.values().stream().filter(r -> r.level() == RegionLevel.PROVINCE).map(Region::name))
                .doesNotHaveDuplicates();
        assertThat(all.values().stream().filter(r -> r.level() == RegionLevel.CITY)
                .map(r -> r.parentCode() + r.name())).doesNotHaveDuplicates();
    }

    @Test
    void 初始数据_地级行政区按名称的后缀数_地级市293_地区7_自治州30_盟3_另有9个为了挂县级而设的节点() {
        List<Region> cities = db.regions.loadAll().values().stream().filter(r -> r.level() == RegionLevel.CITY)
                .toList();
        Set<String> virtual = Set.of("110100", "120100", "310100", "500100", "500200", "419000", "429000", "469000",
                "659000");

        List<Region> real = cities.stream().filter(r -> !virtual.contains(r.code())).toList();
        assertThat(cities.stream().map(Region::code)).containsAll(virtual);
        assertThat(real).hasSize(333);
        assertThat(real).filteredOn(r -> r.name().endsWith("自治州")).hasSize(30);
        assertThat(real).filteredOn(r -> r.name().endsWith("地区")).hasSize(7);
        assertThat(real).filteredOn(r -> r.name().endsWith("盟")).hasSize(3);
        assertThat(real).filteredOn(r -> r.name().endsWith("市")).hasSize(293);
    }

    @Test
    void 初始数据_直辖市按省级加市辖区处理_港澳台只有省级一行() {
        assertThat(db.regions.children("310000")).extracting(Region::code, Region::name)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("310100", "市辖区"));
        assertThat(db.regions.children("500000")).extracting(Region::code, Region::name).containsExactly(
                org.assertj.core.groups.Tuple.tuple("500100", "市辖区"), org.assertj.core.groups.Tuple.tuple("500200", "县"));
        for (String code : List.of("710000", "810000", "820000")) {
            assertThat(db.regions.find(code)).as(code).isPresent();
            assertThat(db.regions.children(code)).as(code + " 没有地级").isEmpty();
        }
    }

    @Test
    void 初始数据_记成一个来源是初始数据的批次_写明没有对照官方文件核对过_个数和实际的行数一样() {
        RegionSyncBatch seed = db.syncs.latest().orElseThrow();

        assertThat(seed.syncId()).isEqualTo(1L);
        assertThat(seed.syncSeq()).isEqualTo(1);
        assertThat(seed.origin()).isEqualTo(RegionSyncOrigin.SEED);
        assertThat(seed.version()).isEqualTo("初始数据");
        assertThat(seed.sourceNote()).contains("没有对照官方文件核对过");
        assertThat(seed.addedCount()).isEqualTo(db.regions.loadAll().size());
        assertThat(seed.operatorName()).isEqualTo("系统");
        assertThat(seed.appliedAt()).isNotNull();
        assertThat(db.syncs.find(1L)).contains(seed);
        assertThat(db.syncs.find(2L)).isEmpty();
    }

    // ---------------------------------------------------------------- 查询

    @Test
    void 按代码取_取一批_取下级() {
        assertThat(db.regions.find("320500")).contains(
                new Region("320500", "苏州市", RegionLevel.CITY, "320000", RegionStatus.ENABLED, null));
        assertThat(db.regions.find("320000").orElseThrow().parentCode()).isNull();
        assertThat(db.regions.find("999999")).isEmpty();
        assertThat(db.regions.find(null)).isEmpty();

        assertThat(db.regions.findAll(List.of("320500", "320000", "999999", "320500"))).containsOnlyKeys("320500",
                "320000");
        assertThat(db.regions.findAll(List.of())).isEmpty();

        assertThat(db.regions.children("320000")).extracting(Region::name).containsExactly("南京市", "无锡市", "徐州市",
                "常州市", "苏州市", "南通市", "连云港市", "淮安市", "盐城市", "扬州市", "镇江市", "泰州市", "宿迁市");
        assertThat(db.regions.children("320500")).isEmpty();
        assertThat(db.regions.children("999999")).isEmpty();
    }

    @Test
    void 取到某一级为止的全部_按代码升序() {
        List<Region> provinces = db.regions.upTo(RegionLevel.PROVINCE);
        List<Region> cities = db.regions.upTo(RegionLevel.CITY);

        assertThat(provinces).hasSize(34).allMatch(r -> r.level() == RegionLevel.PROVINCE);
        assertThat(provinces.get(0).name()).isEqualTo("北京市");
        assertThat(cities).hasSize(376);
        assertThat(cities).extracting(Region::code).isSorted();
    }

    @Test
    void 按关键字查找_名称里包含或者代码的开头_通配符按原样() {
        assertThat(db.regions.search("苏州", RegionLevel.DISTRICT, 50)).extracting(Region::name)
                .containsExactly("苏州市");
        assertThat(db.regions.search("3205", RegionLevel.DISTRICT, 50)).extracting(Region::code)
                .containsExactly("320500");
        assertThat(db.regions.search("江", RegionLevel.PROVINCE, 50)).extracting(Region::name)
                .containsExactly("黑龙江省", "江苏省", "浙江省", "江西省");
        assertThat(db.regions.search("市", RegionLevel.CITY, 5)).hasSize(5);
        assertThat(db.regions.search("%", RegionLevel.DISTRICT, 50)).isEmpty();
        assertThat(db.regions.search("_", RegionLevel.DISTRICT, 50)).isEmpty();
        assertThat(db.regions.search(" ", RegionLevel.DISTRICT, 50)).isEmpty();
        assertThat(db.regions.search(null, RegionLevel.DISTRICT, 50)).isEmpty();
    }

    @Test
    void 上报的行政区划代码归到统计用的省和地级() {
        assertThat(db.regions.statRegionOf("320500")).contains(new StatRegion("320000", "320500"));
        assertThat(db.regions.statRegionOf("320000")).contains(new StatRegion("320000", null));
        assertThat(db.regions.statRegionOf("310100")).contains(new StatRegion("310000", "310100"));
        assertThat(db.regions.statRegionOf("999999")).isEmpty();
    }

    // ---------------------------------------------------------------- 运营后台用的查询

    @Test
    void 地区列表_不给条件是省级和地级的全部_给上级取下级_给关键字查找_带全称() {
        RegionAdminService service = db.regionAdmin;

        assertThat(service.list(null, null, null)).hasSize(376);
        assertThat(service.list(null, null, RegionLevel.PROVINCE)).hasSize(34);
        assertThat(service.list(null, " ", RegionLevel.DISTRICT)).hasSize(376);
        assertThat(service.list("320000", null, null)).hasSize(13).extracting(RegionView::fullName)
                .contains("江苏省 · 苏州市");
        assertThat(service.list("310000", null, null)).extracting(RegionView::fullName)
                .containsExactly("上海市（市辖区）");
        assertThat(service.list(null, "苏州", null)).extracting(RegionView::fullName)
                .containsExactly("江苏省 · 苏州市");
        assertThat(service.list(null, "市", null)).hasSize(RegionAdminService.SEARCH_LIMIT);
    }

    @Test
    void 地区详情_带上级的名称和这个地区里的标准仓库数_代码不存在时拒绝() {
        RegionAdminService.Detail detail = db.regionAdmin.detail("320500");

        assertThat(detail.view().region().name()).isEqualTo("苏州市");
        assertThat(detail.view().fullName()).isEqualTo("江苏省 · 苏州市");
        assertThat(detail.parentName()).isEqualTo("江苏省");
        assertThat(detail.warehouseCount()).isZero();
        assertThat(db.regionAdmin.detail("320000").parentName()).isNull();
        assertThatThrownBy(() -> db.regionAdmin.detail("999999")).isInstanceOfSatisfying(BizException.class,
                e -> assertThat(e.errorCode()).isEqualTo(RegionErrorCode.REGION_NOT_FOUND));
    }

    @Test
    void 地区概况_各级启用的个数_字典现在的版本() {
        RegionAdminService.Summary summary = db.regionAdmin.summary();

        assertThat(summary.enabledByLevel()).containsEntry(RegionLevel.PROVINCE, 34)
                .containsEntry(RegionLevel.CITY, 342).containsEntry(RegionLevel.DISTRICT, 0);
        assertThat(summary.latest().origin()).isEqualTo(RegionSyncOrigin.SEED);
    }
}
