package com.sdp.disclosure.rollup;

import static com.sdp.disclosure.rollup.RollupFixtures.even;
import static com.sdp.disclosure.rollup.RollupFixtures.params;
import static com.sdp.disclosure.rollup.RollupFixtures.passes;
import static com.sdp.disclosure.rollup.RollupFixtures.pipe;
import static com.sdp.disclosure.rollup.RollupFixtures.total;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.disclosure.CellContributions;
import com.sdp.disclosure.CellDisclosure;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * 时间方向：PRD 08 第 1.1 节第 11 步，PV-86、PV-127、PV-133 第 4 点，
 * 附录 C“不分段：时间序列”“不分段：跨周期的范围”“不分段：跨旬相减”。
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class PeriodRollupTest {

    private static final NodePath DN50 = NodePath.of("DN50");
    private static final NodePath CELL = NodePath.of("DN50", "3.5");
    private static final NodePath WALL_275 = NodePath.of("DN50", "2.75");
    private static final NodePath WALL_40 = NodePath.of("DN50", "4.0");

    /** 这个格子满足门槛的一个周期：6 家，每家 amount。 */
    private static RollupNode visiblePeriod(String amount) {
        return pipe(100, 6, amount);
    }

    /** 这个格子不满足门槛的一个周期：只有 2 家。 */
    private static RollupNode hiddenPeriod() {
        return pipe(100, 2, "40");
    }

    private static RollupNode dn50Only(RollupNode... walls) {
        return RollupNode.branch("焊管", 1, List.of(
                RollupNode.branch("DN40", 40, List.of(
                        RollupNode.leaf("3.0", 20, even(100, 6, "70")),
                        RollupNode.leaf("3.5", 30, even(100, 6, "90")))),
                RollupNode.branch("DN50", 50, List.of(walls))));
    }

    private static BigDecimal shown(CellDisclosure disclosure) {
        assertThat(disclosure).isInstanceOf(CellDisclosure.Shown.class);
        return ((CellDisclosure.Shown) disclosure).value();
    }

    // ------------------------------------------------------------ 时间序列

    @Test
    void appendixC_timeSeries_oneBadMonthHidesTheCellInEveryMonth() {
        // “不分段：时间序列”：DN50 × 3.5 按月的趋势里有一个月不满足披露条件
        List<RollupNode> months = List.of(visiblePeriod("40"), hiddenPeriod(), visiblePeriod("45"));
        // 单看第一个月，这个格子是可见的
        assertThat(TreeRollup.resolve(months.get(0), params()).isStandalone(CELL)).isTrue();

        List<ResolvedTree> series = PeriodRollup.resolveSeries(months, params());
        assertThat(series).hasSize(3);
        for (ResolvedTree month : series) {
            // 整条系列不单独显示这个格子，各月都并入“其他（合并披露）”，不出现部分月份有值
            assertThat(month.present(CELL)).isSameAs(CellDisclosure.MASKED);
            assertThat(month.node(CELL).orElseThrow().state()).isEqualTo(NodeState.MERGED);
            assertThat(month.presentOther(DN50)).isPresent();
            assertThat(month.hiddenPaths()).isEqualTo(series.get(0).hiddenPaths());
            // 没有受牵连的格子各月照常显示
            assertThat(month.isStandalone(WALL_275)).isTrue();
            assertThat(month.isStandalone(NodePath.of("DN40", "3.5"))).isTrue();
            RollupInvariants.assertTreeIsSafe(month);
        }
        // 各月的“其他”是当月重新聚合出来的：第一个月是 3.5（240）加被一起并进去的 4.0（300）
        assertThat(shown(series.get(0).presentOther(DN50).orElseThrow())).isEqualByComparingTo("540");
        assertThat(shown(series.get(1).presentOther(DN50).orElseThrow())).isEqualByComparingTo("380");
    }

    @Test
    void series_usesTheCoarsestLevelNeededByAnyTimePoint() {
        // PV-86：取各时间点所需层级中最粗的。第二个月 DN50 这一行只能给规格合计，各月就都只给规格合计
        RollupNode good = visiblePeriod("40");
        RollupNode rolledUp = dn50Only(
                RollupNode.leaf("2.75", 10, even(100, 2, "100")),
                RollupNode.leaf("3.0", 20, even(102, 2, "80")),
                RollupNode.leaf("3.5", 30, even(100, 6, "40")),
                RollupNode.leaf("4.0", 40, even(100, 6, "50")));
        assertThat(TreeRollup.resolve(rolledUp, params()).node(DN50).orElseThrow().childrenRolledUp()).isTrue();

        List<ResolvedTree> series = PeriodRollup.resolveSeries(List.of(good, rolledUp, good), params());
        for (ResolvedTree month : series) {
            assertThat(month.isStandalone(DN50)).isTrue();
            assertThat(month.node(DN50).orElseThrow().childrenRolledUp()).isTrue();
            assertThat(month.presentOther(DN50)).isEmpty();
            for (String wall : List.of("2.75", "3.0", "3.5", "4.0")) {
                assertThat(month.isStandalone(DN50.child(wall))).as(wall).isFalse();
            }
            // 别的规格不受影响
            assertThat(month.isStandalone(NodePath.of("DN40", "3.0"))).isTrue();
            RollupInvariants.assertTreeIsSafe(month);
        }
    }

    @Test
    void series_cellWithoutDataAtOneTimePoint_isHiddenThroughout() {
        // 〔自行决定：从严〕某个月没有这个格子的数据，也算“不可见”：整条系列不单独显示它（不显示成 0）
        RollupNode without = dn50Only(
                RollupNode.leaf("2.75", 10, even(100, 6, "100")),
                RollupNode.leaf("3.0", 20, even(100, 6, "80")),
                RollupNode.leaf("4.0", 40, even(100, 6, "50")));
        List<ResolvedTree> series = PeriodRollup.resolveSeries(List.of(visiblePeriod("40"), without), params());
        assertThat(series.get(0).isStandalone(CELL)).isFalse();
        assertThat(series.get(1).isStandalone(CELL)).isFalse();
        for (NodePath cell : series.get(1).cellPaths()) {
            assertThat(series.get(0).isStandalone(cell)).as(cell.toString()).isEqualTo(series.get(1).isStandalone(cell));
        }
        series.forEach(RollupInvariants::assertTreeIsSafe);
    }

    @Test
    void series_productMaskedAtOneTimePoint_onlyThatPointLosesTheProductTotal() {
        // 品名一级不统一：品名被屏蔽的那个月没有数，别的月品名照常显示；品名以下各级整条系列都不单独显示
        RollupNode masked = RollupNode.branch("焊管", 1, List.of(RollupNode.branch("DN50", 50, List.of(
                RollupNode.leaf("3.5", 30, even(100, 2, "40"))))));
        List<ResolvedTree> series = PeriodRollup.resolveSeries(List.of(visiblePeriod("40"), masked), params());
        assertThat(series.get(1).node(NodePath.root()).orElseThrow().state()).isEqualTo(NodeState.MASKED);
        assertThat(series.get(0).isStandalone(NodePath.root())).isTrue();
        assertThat(shown(series.get(0).present(NodePath.root()))).isEqualByComparingTo("2580");
        for (NodePath cell : series.get(0).cellPaths()) {
            assertThat(series.get(0).isStandalone(cell)).as(cell.toString()).isFalse();
        }
    }

    @Test
    void series_whenEveryPointPasses_changesNothing() {
        List<RollupNode> months = List.of(visiblePeriod("40"), visiblePeriod("50"));
        List<ResolvedTree> series = PeriodRollup.resolveSeries(months, params());
        assertThat(series.get(0).hiddenPaths()).isEmpty();
        assertThat(series.get(1).hiddenPaths()).isEmpty();
        assertThat(PeriodRollup.resolveSeries(List.of(), params())).isEmpty();
    }

    @Test
    void series_withRegions_keepsOneSetOfCellsPerRegionAndStaysSafeAtEveryPoint() {
        // 分省的趋势：第二个月天津不可见、江苏被追加隐藏；整条系列里这两个省都不单独显示这个格子
        RegionHierarchy hierarchy = RegionHierarchy.of(Map.of("00", List.of("12", "13", "32", "37")));
        List<Map<String, RollupNode>> months = List.of(provinces(6), provinces(2), provinces(6));
        List<RegionalResult> series = RegionalRollup.resolveSeries(hierarchy, months, params());
        assertThat(series).hasSize(3);
        for (RegionalResult month : series) {
            assertThat(month.isStandalone("12", CELL)).isFalse();
            assertThat(month.isStandalone("32", CELL)).isFalse();
            assertThat(month.isStandalone("13", CELL)).isTrue();
            assertThat(month.isStandalone("37", CELL)).isTrue();
            assertThat(month.isStandalone("00", CELL)).isTrue();
            for (String region : month.regions()) {
                assertThat(month.tree(region).orElseThrow().hiddenPaths()).as(region)
                        .isEqualTo(series.get(0).tree(region).orElseThrow().hiddenPaths());
            }
            RollupInvariants.assertRegionsAreSafe(hierarchy, month, params());
        }
    }

    // ------------------------------------------------------------ 跨周期的范围

    @Test
    void appendixC_rangeAcrossPeriods_cannotBeSubtractedDownToTheHiddenPeriod() {
        // “不分段：跨周期的范围”：9 月、10 月可见，11 月不可见。查“9 月至 11 月”和“9 月至 10 月”，两次相减
        RollupNode september = visiblePeriod("40");
        RollupNode october = visiblePeriod("45");
        RollupNode november = hiddenPeriod();

        PeriodRollup.RangeOutcome threeMonths = PeriodRollup.resolveRange(List.of(september, october, november),
                params());
        PeriodRollup.RangeOutcome twoMonths = PeriodRollup.resolveRange(List.of(september, october), params());

        // 9 月至 10 月：可见，是两个月按企业相加重新聚合的数
        assertThat(shown(twoMonths.range().present(CELL))).isEqualByComparingTo("510");
        // 9 月至 11 月：三个月合起来 6 家企业、本来满足门槛，但 11 月不可见，所以这个范围里不单独显示
        assertThat(passes(threeMonths.range().node(CELL).orElseThrow().source().contributions())).isTrue();
        assertThat(threeMonths.range().present(CELL)).isSameAs(CellDisclosure.MASKED);
        assertThat(threeMonths.periods().get(2).isStandalone(CELL)).isFalse();
        assertThat(threeMonths.periods().get(0).isStandalone(CELL)).isTrue();
        RollupInvariants.assertTreeIsSafe(threeMonths.range());

        // 厂家能减出来的：两个范围的“DN50 合计 − 各可见壁厚”相减，得到的是 11 月那一行的“其他”，它本来就能查到
        CellContributions otherOfThree = threeMonths.range().node(DN50).orElseThrow().other().orElseThrow();
        CellContributions visibleInTwo = CellContributions.combine(List.of(
                twoMonths.range().node(CELL).orElseThrow().source().contributions(),
                twoMonths.range().node(WALL_40).orElseThrow().source().contributions()));
        CellContributions novemberOther = threeMonths.periods().get(2).node(DN50).orElseThrow().other()
                .orElseThrow();
        assertThat(otherOfThree.minus(visibleInTwo)).isEqualTo(novemberOther);
        assertThat(passes(novemberOther)).isTrue();
    }

    @Test
    void appendixC_tenDayPeriods_monthQueryIsTheRangeOfItsThreeTenDayPeriods() {
        // “不分段：跨旬相减”：上旬、中旬可见，下旬不可见。整周期取旬时，按整月查就是上旬至下旬这个范围
        List<RollupNode> month = List.of(visiblePeriod("40"), visiblePeriod("45"), hiddenPeriod());
        PeriodRollup.RangeOutcome wholeMonth = PeriodRollup.resolveRange(month, params());
        PeriodRollup.RangeOutcome firstTwo = PeriodRollup.resolveRange(month.subList(0, 2), params());
        assertThat(wholeMonth.range().present(CELL)).isSameAs(CellDisclosure.MASKED);
        assertThat(firstTwo.range().present(CELL)).isInstanceOf(CellDisclosure.Shown.class);
        // 范围里不单独显示的格子，包住了每个周期里不单独显示的格子
        for (ResolvedTree period : wholeMonth.periods()) {
            assertThat(wholeMonth.range().hiddenPaths()).containsAll(period.hiddenPaths());
        }
    }

    @Test
    void range_ofOnePeriod_isThatPeriod_andVisibleCellsAddUp() {
        RollupNode only = hiddenPeriod();
        PeriodRollup.RangeOutcome one = PeriodRollup.resolveRange(List.of(only), params());
        assertThat(one.range().hiddenPaths()).isEqualTo(TreeRollup.resolve(only, params()).hiddenPaths());

        PeriodRollup.RangeOutcome two = PeriodRollup.resolveRange(List.of(visiblePeriod("40"), visiblePeriod("45")),
                params());
        assertThat(two.range().hiddenPaths()).isEmpty();
        assertThat(total(two.range().node(WALL_275).orElseThrow().source().contributions()))
                .isEqualByComparingTo("1200");
    }

    @Test
    void range_withRegions_repeatsTheRegionalCheckOnTheRange() {
        // 两个周期：第二个周期天津不可见、江苏被追加隐藏。范围里这两个省都不单独显示，范围上的地区检查照样成立
        RegionHierarchy hierarchy = RegionHierarchy.of(Map.of("00", List.of("12", "13", "32", "37")));
        RegionalRollup.RangeResult result = RegionalRollup.resolveRange(hierarchy,
                List.of(provinces(6), provinces(2)), params());
        assertThat(result.periods().get(0).isStandalone("32", CELL)).isTrue();
        assertThat(result.periods().get(1).isStandalone("32", CELL)).isFalse();
        assertThat(result.range().isStandalone("12", CELL)).isFalse();
        assertThat(result.range().isStandalone("32", CELL)).isFalse();
        assertThat(result.range().isStandalone("13", CELL)).isTrue();
        assertThat(result.range().isStandalone("00", CELL)).isTrue();
        RollupInvariants.assertRegionsAreSafe(hierarchy, result.range(), params());
        for (String region : result.range().regions()) {
            for (RegionalResult period : result.periods()) {
                assertThat(result.range().tree(region).orElseThrow().hiddenPaths()).as(region)
                        .containsAll(period.tree(region).orElseThrow().hiddenPaths());
            }
        }
    }

    @Test
    void emptyRange_isRejected() {
        assertThatThrownBy(() -> PeriodRollup.resolveRange(List.of(), params()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("至少");
        assertThatThrownBy(() -> PeriodRollup.resolveSeries(null, params()))
                .isInstanceOf(NullPointerException.class);
    }

    /** 全国（00）和河北、山东、江苏、天津四个省；天津的 DN50 × 3.5 有 tianjinCount 家企业。 */
    private static Map<String, RollupNode> provinces(int tianjinCount) {
        Map<String, RollupNode> trees = new LinkedHashMap<>();
        trees.put("13", pipe(100, 6, "100"));
        trees.put("37", pipe(200, 6, "90"));
        trees.put("32", pipe(300, 6, "40"));
        trees.put("12", pipe(400, tianjinCount, "30"));
        trees.put("00", RollupNode.combine(new ArrayList<>(trees.values())));
        return trees;
    }
}
