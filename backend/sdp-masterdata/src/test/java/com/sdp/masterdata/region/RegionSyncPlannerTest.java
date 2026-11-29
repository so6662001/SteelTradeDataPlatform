package com.sdp.masterdata.region;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.BizException;
import com.sdp.masterdata.region.RegionSyncInput.Entry;
import com.sdp.masterdata.region.RegionSyncInput.Retire;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 行政区划清单和字典的比对规则（PG-O08“同步行政区划”）：代码不变、名称和上级以清单为准、只停用不删除。
 */
class RegionSyncPlannerTest {

    private static Map<String, Region> dictionary() {
        Map<String, Region> all = new HashMap<>();
        put(all, "320000", "江苏省", RegionLevel.PROVINCE, null, true);
        put(all, "320500", "苏州市", RegionLevel.CITY, "320000", true);
        put(all, "320200", "无锡市", RegionLevel.CITY, "320000", true);
        put(all, "320507", "相城区", RegionLevel.DISTRICT, "320500", true);
        put(all, "320508", "姑苏区", RegionLevel.DISTRICT, "320500", true);
        put(all, "320503", "平江区", RegionLevel.DISTRICT, "320500", false);
        put(all, "370000", "山东省", RegionLevel.PROVINCE, null, true);
        put(all, "370100", "济南市", RegionLevel.CITY, "370000", true);
        put(all, "371200", "莱芜市", RegionLevel.CITY, "370000", true);
        put(all, "371202", "莱城区", RegionLevel.DISTRICT, "371200", true);
        return all;
    }

    private static void put(Map<String, Region> all, String code, String name, RegionLevel level, String parent,
            boolean enabled) {
        all.put(code, new Region(code, name, level, parent, enabled ? RegionStatus.ENABLED : RegionStatus.DISABLED,
                null));
    }

    private static RegionSyncInput input(boolean full, List<Entry> entries, List<Retire> retired) {
        return new RegionSyncInput("2025", "测试用的清单", full, entries, retired);
    }

    private static Entry province(String code, String name) {
        return new Entry(code, name, RegionLevel.PROVINCE, null);
    }

    private static Entry city(String code, String name, String parent) {
        return new Entry(code, name, RegionLevel.CITY, parent);
    }

    private static Entry district(String code, String name, String parent) {
        return new Entry(code, name, RegionLevel.DISTRICT, parent);
    }

    private static void assertInvalid(RegionSyncInput input, String messagePart) {
        assertThatThrownBy(() -> RegionSyncPlanner.plan(dictionary(), input))
                .isInstanceOfSatisfying(BizException.class, e -> {
                    assertThat(e.errorCode()).isEqualTo(RegionErrorCode.REGION_SYNC_INVALID);
                    assertThat(e.getMessage()).contains(messagePart);
                });
    }

    // ---------------------------------------------------------------- 算差异

    @Test
    void 清单和字典一致_没有变化() {
        RegionSyncPlan plan = RegionSyncPlanner.plan(dictionary(), input(false, List.of(
                province("320000", "江苏省"), city("320500", "苏州市", "320000"),
                district("320507", " 相城区 ", "320500")), List.of()));

        assertThat(plan.isEmpty()).isTrue();
        assertThat(plan.added()).isEmpty();
        assertThat(plan.updated()).isEmpty();
    }

    @Test
    void 字典里没有的代码是新增_省地县可以在一份清单里一起来() {
        RegionSyncPlan plan = RegionSyncPlanner.plan(dictionary(), input(false, List.of(
                district("320509", "吴江区", "320500"), province("330000", "浙江省"),
                city("330100", "杭州市", "330000"), district("330102", "上城区", "330100")), List.of()));

        assertThat(plan.changes()).extracting(RegionSyncChange::regionCode)
                .containsExactly("320509", "330000", "330100", "330102");
        assertThat(plan.changes()).allMatch(c -> c.type() == RegionSyncChangeType.ADDED && c.oldName() == null);
        assertThat(plan.count(RegionSyncChangeType.ADDED)).isEqualTo(4);
        assertThat(plan.added()).extracting(Region::code).containsExactly("320509", "330000", "330100", "330102");
        assertThat(plan.added()).allMatch(Region::enabled);
        assertThat(plan.updated()).isEmpty();
    }

    @Test
    void 名称和上级以清单为准_更名和改上级各记一条_代码不变() {
        RegionSyncPlan plan = RegionSyncPlanner.plan(dictionary(), input(false, List.of(
                district("320508", "姑苏新区", "320200")), List.of()));

        assertThat(plan.changes()).extracting(RegionSyncChange::type)
                .containsExactly(RegionSyncChangeType.RENAMED, RegionSyncChangeType.MOVED);
        RegionSyncChange renamed = plan.changes().get(0);
        assertThat(renamed.oldName()).isEqualTo("姑苏区");
        assertThat(renamed.newName()).isEqualTo("姑苏新区");
        assertThat(renamed.oldParentCode()).isEqualTo("320500");
        assertThat(renamed.newParentCode()).isEqualTo("320200");
        assertThat(plan.updated()).containsExactly(
                new Region("320508", "姑苏新区", RegionLevel.DISTRICT, "320200", RegionStatus.ENABLED, null));
        assertThat(plan.added()).isEmpty();
    }

    @Test
    void 已经停用的代码又出现在清单里_重新启用() {
        RegionSyncPlan plan = RegionSyncPlanner.plan(dictionary(), input(false, List.of(
                district("320503", "平江区", "320500")), List.of()));

        assertThat(plan.changes()).extracting(RegionSyncChange::type).containsExactly(RegionSyncChangeType.REENABLED);
        assertThat(plan.updated()).singleElement().matches(Region::enabled);
    }

    @Test
    void 明确停用_带上并入了哪个代码_下级要一并处理() {
        RegionSyncPlan plan = RegionSyncPlanner.plan(dictionary(), input(false,
                List.of(district("370116", "莱芜区", "370100")),
                List.of(new Retire("371200", "370100"), new Retire("371202", "370116"))));

        assertThat(plan.count(RegionSyncChangeType.ADDED)).isEqualTo(1);
        assertThat(plan.count(RegionSyncChangeType.DISABLED)).isEqualTo(2);
        assertThat(plan.updated()).extracting(Region::code, Region::status, Region::successorCode)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("371200", RegionStatus.DISABLED, "370100"),
                        org.assertj.core.groups.Tuple.tuple("371202", RegionStatus.DISABLED, "370116"));
        // 停用的代码还在，只是状态变了：代码只停用、不删除
        assertThat(plan.updated()).extracting(Region::name).containsExactly("莱芜市", "莱城区");
    }

    @Test
    void 停用一个代码_它下面还有启用的下级没处理_清单不合法() {
        assertInvalid(input(false, List.of(), List.of(new Retire("371200", "370100"))), "371202");
    }

    @Test
    void 清单是完整的_出现了的上级下面_清单里没有的启用下级被停用() {
        RegionSyncPlan plan = RegionSyncPlanner.plan(dictionary(), input(true, List.of(
                province("320000", "江苏省"), city("320500", "苏州市", "320000"),
                district("320507", "相城区", "320500")), List.of()));

        // 320508 姑苏区：上级 320500 在清单里，自己不在 → 停用；320200 无锡市：上级 320000 在清单里，自己不在 → 停用
        assertThat(plan.changes()).extracting(RegionSyncChange::regionCode, RegionSyncChange::type)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("320200", RegionSyncChangeType.DISABLED),
                        org.assertj.core.groups.Tuple.tuple("320508", RegionSyncChangeType.DISABLED));
        assertThat(plan.changes()).allMatch(c -> c.successorCode() == null);
    }

    @Test
    void 清单是完整的_没有出现的省不受影响_省级只能明确停用() {
        RegionSyncPlan plan = RegionSyncPlanner.plan(dictionary(), input(true, List.of(
                province("320000", "江苏省"), city("320500", "苏州市", "320000"), city("320200", "无锡市", "320000"),
                district("320507", "相城区", "320500"), district("320508", "姑苏区", "320500")), List.of()));

        // 山东省和它下面的代码都不在清单里，清单里也没有它们的上级：一个都不动
        assertThat(plan.isEmpty()).isTrue();
    }

    @Test
    void 清单不是完整的_清单里没有的代码不动() {
        RegionSyncPlan plan = RegionSyncPlanner.plan(dictionary(), input(false, List.of(
                province("320000", "江苏省"), city("320500", "苏州市", "320000")), List.of()));

        assertThat(plan.isEmpty()).isTrue();
    }

    @Test
    void 已经停用的代码再明确停用_去向一样就没有变化_去向不一样就补记() {
        Map<String, Region> current = dictionary();

        assertThat(RegionSyncPlanner.plan(current, input(false, List.of(), List.of(new Retire("320503", null))))
                .isEmpty()).isTrue();
        RegionSyncPlan plan = RegionSyncPlanner.plan(current,
                input(false, List.of(), List.of(new Retire("320503", "320508"))));
        assertThat(plan.updated()).singleElement()
                .matches(r -> !r.enabled() && "320508".equals(r.successorCode()));
    }

    // ---------------------------------------------------------------- 不合法的清单

    @Test
    void 清单是空的_太长_代码格式不对() {
        assertInvalid(input(false, List.of(), List.of()), "空");
        List<Entry> tooMany = new ArrayList<>();
        for (int i = 0; i <= RegionSyncInput.MAX_ENTRIES; i++) {
            tooMany.add(province(String.format("%06d", i), "省" + i));
        }
        assertInvalid(input(false, tooMany, List.of()), "太长");
        assertInvalid(input(false, List.of(province("32000", "江苏省")), List.of()), "6 位数字");
        assertInvalid(input(false, List.of(province("32000a", "江苏省")), List.of()), "6 位数字");
    }

    @Test
    void 名称为空或太长_没有层级() {
        assertInvalid(input(false, List.of(province("330000", " ")), List.of()), "名称");
        assertInvalid(input(false, List.of(province("330000", "省".repeat(65))), List.of()), "名称");
        assertInvalid(input(false, List.of(new Entry("330000", "浙江省", null, null)), List.of()), "层级");
    }

    @Test
    void 同一个代码出现两次() {
        assertInvalid(input(false, List.of(province("330000", "浙江省"), province("330000", "浙江")), List.of()),
                "两次");
        assertInvalid(input(false, List.of(), List.of(new Retire("320508", null), new Retire("320508", null))),
                "两次");
    }

    @Test
    void 层级和上级对不上() {
        assertInvalid(input(false, List.of(new Entry("330000", "浙江省", RegionLevel.PROVINCE, "320000")), List.of()),
                "不应该有上级");
        assertInvalid(input(false, List.of(city("330100", "杭州市", null)), List.of()), "上级");
        assertInvalid(input(false, List.of(city("330100", "杭州市", "330000")), List.of()), "不存在");
        assertInvalid(input(false, List.of(district("320509", "吴江区", "320000")), List.of()), "层级不对");
        assertInvalid(input(false, List.of(city("320600", "南通市", "320500")), List.of()), "层级不对");
        assertInvalid(input(false, List.of(city("320600", "南通市", "320600")), List.of()), "自己");
    }

    @Test
    void 一个代码的层级不许变() {
        assertInvalid(input(false, List.of(new Entry("320500", "苏州市", RegionLevel.DISTRICT, "320200")), List.of()),
                "层级和字典里的不一样");
    }

    @Test
    void 上级是停用的_新增的下级挂不上去() {
        assertInvalid(input(false, List.of(district("371203", "钢城区", "371200")),
                List.of(new Retire("371200", null), new Retire("371202", null))), "停用");
    }

    @Test
    void 要停用的代码不在字典里_又出现在清单里_并入的代码不对() {
        assertInvalid(input(false, List.of(), List.of(new Retire("999999", null))), "不存在");
        assertInvalid(input(false, List.of(district("320508", "姑苏区", "320500")),
                List.of(new Retire("320508", null))), "既在清单里");
        assertInvalid(input(false, List.of(), List.of(new Retire("320508", "320508"))), "并入");
        assertInvalid(input(false, List.of(), List.of(new Retire("320508", "999999"))), "不存在或者不是启用的");
        assertInvalid(input(false, List.of(), List.of(new Retire("320508", "320503"))), "不存在或者不是启用的");
    }
}
