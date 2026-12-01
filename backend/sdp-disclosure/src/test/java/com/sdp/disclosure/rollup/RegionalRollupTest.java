package com.sdp.disclosure.rollup;

import static com.sdp.disclosure.rollup.RollupFixtures.cell;
import static com.sdp.disclosure.rollup.RollupFixtures.even;
import static com.sdp.disclosure.rollup.RollupFixtures.params;
import static com.sdp.disclosure.rollup.RollupFixtures.passes;
import static com.sdp.disclosure.rollup.RollupFixtures.sales;
import static com.sdp.disclosure.rollup.RollupFixtures.total;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.disclosure.CellContributions;
import com.sdp.disclosure.CellDisclosure;
import com.sdp.disclosure.Measure;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * 上下级地区之间的追加屏蔽：PRD 08 第 1.1 节第 9a 步、第 1.7 节，PV-132，附录 C“不分段：地区方向”四条。
 *
 * <p>数据都是焊管，路径品名 → 规格 → 规格 × 壁厚，盯着 DN50 × 3.5 这个格子。各省的企业编号互不相同
 * （河北 100 起、山东 200 起、江苏 300 起、天津 400 起、山西 500 起），全国的树是各省的树按企业相加。
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class RegionalRollupTest {

    private static final String NATION = "00";
    private static final String TIANJIN = "12";
    private static final String HEBEI = "13";
    private static final String SHANXI = "14";
    private static final String JIANGSU = "32";
    private static final String SHANDONG = "37";
    private static final String NANJING = "3201";
    private static final String WUXI = "3202";
    private static final String SUZHOU = "3205";
    private static final String EAST = "R-华东";

    private static final NodePath CELL = NodePath.of("DN50", "3.5");
    private static final NodePath WALL_275 = NodePath.of("DN50", "2.75");
    private static final NodePath WALL_40 = NodePath.of("DN50", "4.0");

    /**
     * 一个地区的树。DN40 两个壁厚、DN50 的 2.75、3.0、4.0 都是 6 家企业，满足门槛；
     * DN50 × 3.5 是 count35 家企业、每家 amount35。
     */
    private static RollupNode region(int firstEnterprise, int count35, String amount35) {
        return region(Measure.salesTonnage(), firstEnterprise, count35, amount35, "50");
    }

    private static RollupNode region(Measure measure, int firstEnterprise, int count35, String amount35,
                                     String amount40) {
        return RollupNode.branch("焊管", 1, List.of(
                RollupNode.branch("DN40", 40, List.of(
                        RollupNode.leaf("3.0", 20, six(measure, firstEnterprise, "70")),
                        RollupNode.leaf("3.5", 30, six(measure, firstEnterprise, "90")))),
                RollupNode.branch("DN50", 50, List.of(
                        RollupNode.leaf("2.75", 10, six(measure, firstEnterprise, "100")),
                        RollupNode.leaf("3.0", 20, six(measure, firstEnterprise, "80")),
                        RollupNode.leaf("3.5", 30, some(measure, firstEnterprise, count35, amount35)),
                        RollupNode.leaf("4.0", 40, six(measure, firstEnterprise, amount40))))));
    }

    private static CellContributions six(Measure measure, int firstEnterprise, String amount) {
        return some(measure, firstEnterprise, 6, amount);
    }

    private static CellContributions some(Measure measure, int firstEnterprise, int count, String amount) {
        String[] amounts = new String[count];
        java.util.Arrays.fill(amounts, amount);
        return cell(measure, firstEnterprise, amounts);
    }

    private static RollupNode hebei() {
        return region(100, 6, "100");
    }

    private static RollupNode shandong() {
        return region(200, 6, "90");
    }

    private static RollupNode jiangsu() {
        return region(300, 6, "40");
    }

    /** 天津的 DN50 × 3.5 只有 2 家，不满足 k。 */
    private static RollupNode tianjin() {
        return region(400, 2, "30");
    }

    /** 全国和各省：全国的树是各省的树相加。 */
    private static Map<String, RollupNode> nationOf(Map<String, RollupNode> provinces) {
        Map<String, RollupNode> trees = new LinkedHashMap<>(provinces);
        trees.put(NATION, RollupNode.combine(new ArrayList<>(provinces.values())));
        return trees;
    }

    private static RegionHierarchy nationOver(String... provinces) {
        return RegionHierarchy.of(Map.of(NATION, List.of(provinces)));
    }

    private static Map<String, RollupNode> fourProvinces() {
        Map<String, RollupNode> provinces = new LinkedHashMap<>();
        provinces.put(HEBEI, hebei());
        provinces.put(SHANDONG, shandong());
        provinces.put(JIANGSU, jiangsu());
        provinces.put(TIANJIN, tianjin());
        return provinces;
    }

    /** 厂家能做的减法：上级的数减去各可见下级的数。 */
    private static CellContributions parentMinusVisible(RegionalResult result, String parent, NodePath path,
                                                        String... children) {
        CellContributions difference = result.tree(parent).orElseThrow().node(path).orElseThrow().source()
                .contributions();
        for (String child : children) {
            if (result.isStandalone(child, path)) {
                difference = difference.minus(result.tree(child).orElseThrow().node(path).orElseThrow().source()
                        .contributions());
            }
        }
        return difference;
    }

    // ------------------------------------------------------------ 附录 C 四条

    @Test
    void appendixC_oneHiddenProvince_alsoHidesTheSmallestVisibleProvince() {
        // “不分段：地区方向”：全国可见，有货的省里只有天津不可见。全国减其余各省正好是天津
        Map<String, RollupNode> trees = nationOf(fourProvinces());
        RegionHierarchy hierarchy = nationOver(TIANJIN, HEBEI, JIANGSU, SHANDONG);

        // 不做地区方向的检查时，江苏的这个格子自己满足门槛，是单独显示的
        assertThat(TreeRollup.resolve(trees.get(JIANGSU), params()).isStandalone(CELL)).isTrue();

        RegionalResult result = RegionalRollup.resolve(hierarchy, trees, params());
        assertThat(result.isStandalone(NATION, CELL)).isTrue();
        assertThat(result.isStandalone(TIANJIN, CELL)).isFalse();
        // 可见的三个省里江苏的数最小（240 < 540 < 600），也改为不单独显示
        assertThat(result.isStandalone(JIANGSU, CELL)).isFalse();
        assertThat(result.isStandalone(SHANDONG, CELL)).isTrue();
        assertThat(result.isStandalone(HEBEI, CELL)).isTrue();
        // 全国减去其余各可见省，得到的是天津和江苏两个省的合计，它满足披露条件
        CellContributions difference = parentMinusVisible(result, NATION, CELL, TIANJIN, HEBEI, JIANGSU, SHANDONG);
        assertThat(total(difference)).isEqualByComparingTo("300");
        assertThat(passes(difference)).isTrue();
        RollupInvariants.assertRegionsAreSafe(hierarchy, result, params());
    }

    @Test
    void additionallyHiddenCell_isHandledAsInsufficientInItsOwnRegion() {
        // 第 1.7 节：被追加隐藏的下级地区，在自己的范围内把这个格子当作样本不足，照第 3 节合并
        Map<String, RollupNode> trees = nationOf(fourProvinces());
        RegionalResult result = RegionalRollup.resolve(nationOver(TIANJIN, HEBEI, JIANGSU, SHANDONG), trees,
                params());
        ResolvedTree jiangsu = result.tree(JIANGSU).orElseThrow();
        assertThat(jiangsu.node(CELL).orElseThrow().state()).isEqualTo(NodeState.MERGED);
        // 江苏 DN50 这一行：3.5 自己满足门槛，但只有它一个并入“其他”时，规格合计减其余壁厚就是它，
        // 所以再并一个最小的可见壁厚（4.0）
        assertThat(jiangsu.node(WALL_40).orElseThrow().state()).isEqualTo(NodeState.MERGED);
        assertThat(jiangsu.isStandalone(WALL_275)).isTrue();
        CellContributions other = jiangsu.node(NodePath.of("DN50")).orElseThrow().other().orElseThrow();
        assertThat(total(other)).isEqualByComparingTo("540");
        // 江苏的 4.0 因此也不单独显示；全国的 4.0 减去可见的省，得到天津和江苏两省的合计
        assertThat(result.isStandalone(NATION, WALL_40)).isTrue();
        assertThat(passes(parentMinusVisible(result, NATION, WALL_40, TIANJIN, HEBEI, JIANGSU, SHANDONG))).isTrue();
        // 别的规格不受影响
        assertThat(jiangsu.isStandalone(NodePath.of("DN40", "3.5"))).isTrue();
    }

    @Test
    void appendixC_twoHiddenProvincesWithOneEnterpriseEach_keepHiding() {
        // “不可见的不止一个省”：天津、山西各只有 1 家企业，两省合计 2 家仍不满足 k
        Map<String, RollupNode> provinces = new LinkedHashMap<>();
        provinces.put(HEBEI, hebei());
        provinces.put(SHANDONG, shandong());
        provinces.put(JIANGSU, jiangsu());
        provinces.put(TIANJIN, region(400, 1, "30"));
        provinces.put(SHANXI, region(500, 1, "30"));
        Map<String, RollupNode> trees = nationOf(provinces);
        RegionHierarchy hierarchy = nationOver(TIANJIN, HEBEI, SHANXI, JIANGSU, SHANDONG);

        RegionalResult result = RegionalRollup.resolve(hierarchy, trees, params());
        assertThat(result.isStandalone(NATION, CELL)).isTrue();
        assertThat(result.isStandalone(JIANGSU, CELL)).isFalse();
        assertThat(result.isStandalone(SHANDONG, CELL)).isTrue();
        assertThat(result.isStandalone(HEBEI, CELL)).isTrue();
        CellContributions difference = parentMinusVisible(result, NATION, CELL, TIANJIN, HEBEI, SHANXI, JIANGSU,
                SHANDONG);
        assertThat(total(difference)).isEqualByComparingTo("300");
        assertThat(passes(difference)).isTrue();
        RollupInvariants.assertRegionsAreSafe(hierarchy, result, params());
    }

    @Test
    void stillFailingByDominance_hidesTheNextSmallestProvince() {
        // 天津只有 1 家、400 吨。加上江苏（240）以后这一家占 62.5%，超过优势度，再隐藏山东（540）才满足
        Map<String, RollupNode> provinces = fourProvinces();
        provinces.put(TIANJIN, region(Measure.salesTonnage(), 400, 1, "400", "500"));
        Map<String, RollupNode> trees = nationOf(provinces);
        RegionHierarchy hierarchy = nationOver(TIANJIN, HEBEI, JIANGSU, SHANDONG);

        RegionalResult result = RegionalRollup.resolve(hierarchy, trees, params());
        assertThat(result.isStandalone(NATION, CELL)).isTrue();
        assertThat(result.isStandalone(JIANGSU, CELL)).isFalse();
        assertThat(result.isStandalone(SHANDONG, CELL)).isFalse();
        assertThat(result.isStandalone(HEBEI, CELL)).isTrue();
        assertThat(total(parentMinusVisible(result, NATION, CELL, TIANJIN, HEBEI, JIANGSU, SHANDONG)))
                .isEqualByComparingTo("1180");
        RollupInvariants.assertRegionsAreSafe(hierarchy, result, params());
    }

    @Test
    void appendixC_drillDownToCities_ofAnAdditionallyHiddenProvince() {
        // “下钻到市”：江苏被追加隐藏，它下面各市的同一个格子都不单独显示，各市相加得不到江苏的数
        RollupNode nanjing = region(300, 6, "40");
        RollupNode suzhou = region(310, 6, "40");
        Map<String, RollupNode> provinces = fourProvinces();
        provinces.put(JIANGSU, RollupNode.combine(List.of(nanjing, suzhou)));
        Map<String, RollupNode> trees = nationOf(provinces);
        trees.put(NANJING, nanjing);
        trees.put(SUZHOU, suzhou);
        RegionHierarchy hierarchy = RegionHierarchy.of(Map.of(
                NATION, List.of(TIANJIN, HEBEI, JIANGSU, SHANDONG),
                JIANGSU, List.of(NANJING, SUZHOU)));

        // 只看江苏和它的两个市时，两个市的这个格子都满足门槛
        assertThat(TreeRollup.resolve(nanjing, params()).isStandalone(CELL)).isTrue();
        assertThat(TreeRollup.resolve(suzhou, params()).isStandalone(CELL)).isTrue();

        RegionalResult result = RegionalRollup.resolve(hierarchy, trees, params());
        // 江苏 480 < 山东 540 < 河北 600，被追加隐藏
        assertThat(result.isStandalone(JIANGSU, CELL)).isFalse();
        assertThat(result.isStandalone(NANJING, CELL)).isFalse();
        assertThat(result.isStandalone(SUZHOU, CELL)).isFalse();
        assertThat(result.tree(NANJING).orElseThrow().present(CELL)).isSameAs(CellDisclosure.MASKED);
        RollupInvariants.assertRegionsAreSafe(hierarchy, result, params());
    }

    @Test
    void appendixC_everyOutletSeesTheSameCells_andTheMarkerDoesNotTellTheReason() {
        // “出口一致”：页面、导出、定时发送、拉取接口都调同一个函数；入参相同（不论地区按什么顺序给）结果相同
        Map<String, RollupNode> trees = nationOf(fourProvinces());
        Map<String, RollupNode> reversed = new LinkedHashMap<>();
        List<String> codes = new ArrayList<>(trees.keySet());
        java.util.Collections.reverse(codes);
        for (String code : codes) {
            reversed.put(code, trees.get(code));
        }
        RegionHierarchy hierarchy = nationOver(TIANJIN, HEBEI, JIANGSU, SHANDONG);
        RegionHierarchy sameHierarchy = nationOver(SHANDONG, JIANGSU, HEBEI, TIANJIN);
        RegionalResult first = RegionalRollup.resolve(hierarchy, trees, params());
        RegionalResult second = RegionalRollup.resolve(sameHierarchy, new HashMap<>(reversed), params());
        for (String region : first.regions()) {
            assertThat(second.tree(region).orElseThrow().hiddenPaths()).as(region)
                    .isEqualTo(first.tree(region).orElseThrow().hiddenPaths());
        }

        // 天津是样本不足，江苏是追加隐藏：给上游的标识是同一个，节点上记的状态也相同
        ResolvedTree tianjin = first.tree(TIANJIN).orElseThrow();
        ResolvedTree jiangsu = first.tree(JIANGSU).orElseThrow();
        assertThat(jiangsu.present(CELL)).isSameAs(tianjin.present(CELL)).isSameAs(CellDisclosure.MASKED);
        assertThat(jiangsu.node(CELL).orElseThrow().state()).isEqualTo(tianjin.node(CELL).orElseThrow().state());
        assertThat(jiangsu.node(CELL).orElseThrow().toString()).doesNotContain("追加");

        // 条件取数：选 2.75 和 3.5 两个壁厚，被隐藏的 3.5 不计入，提示 1 项未计入
        ResolvedTree.PickResult picked = jiangsu.pick(List.of(WALL_275, CELL));
        assertThat(picked.excludedCount()).isEqualTo(1);
        assertThat(total(picked.included())).isEqualByComparingTo("600");
    }

    // ------------------------------------------------------------ 规则的各个分支

    @Test
    void equalValues_hideTheSmallerRegionCode() {
        // 江苏、山东的数相同（都是 240），取行政区划代码小的江苏
        Map<String, RollupNode> provinces = fourProvinces();
        provinces.put(SHANDONG, region(200, 6, "40"));
        Map<String, RollupNode> trees = nationOf(provinces);
        RegionalResult result = RegionalRollup.resolve(nationOver(TIANJIN, HEBEI, JIANGSU, SHANDONG), trees,
                params());
        assertThat(result.isStandalone(JIANGSU, CELL)).isFalse();
        assertThat(result.isStandalone(SHANDONG, CELL)).isTrue();
    }

    @Test
    void nothingHidden_orHiddenChildrenAlreadySufficient_changesNothing() {
        // 各省都可见：不动
        Map<String, RollupNode> provinces = fourProvinces();
        provinces.put(TIANJIN, region(400, 6, "30"));
        Map<String, RollupNode> allVisible = nationOf(provinces);
        RegionHierarchy hierarchy = nationOver(TIANJIN, HEBEI, JIANGSU, SHANDONG);
        RegionalResult untouched = RegionalRollup.resolve(hierarchy, allVisible, params());
        for (String region : untouched.regions()) {
            assertThat(untouched.tree(region).orElseThrow().hiddenPaths()).as(region).isEmpty();
        }

        // 天津 3 家、山西 3 家都不可见，但两省合起来 6 家、满足优势度：不再隐藏别的省
        provinces.put(TIANJIN, region(400, 3, "30"));
        provinces.put(SHANXI, region(500, 3, "30"));
        Map<String, RollupNode> trees = nationOf(provinces);
        RegionHierarchy five = nationOver(TIANJIN, HEBEI, SHANXI, JIANGSU, SHANDONG);
        RegionalResult result = RegionalRollup.resolve(five, trees, params());
        assertThat(result.isStandalone(TIANJIN, CELL)).isFalse();
        assertThat(result.isStandalone(SHANXI, CELL)).isFalse();
        assertThat(result.isStandalone(JIANGSU, CELL)).isTrue();
        assertThat(result.isStandalone(SHANDONG, CELL)).isTrue();
        assertThat(result.isStandalone(HEBEI, CELL)).isTrue();
        RollupInvariants.assertRegionsAreSafe(five, result, params());
    }

    @Test
    void singleHiddenChild_isProtectedEvenWhenItPassesTheThresholdsItself() {
        // 〔自行决定：从严〕江苏的 4.0 自己满足门槛，但它在江苏那一行里是陪 3.5 并进“其他”的。
        // 如果全国减其余各省能得到江苏的 4.0，江苏的规格合计减各可见壁厚再减它，就得到江苏的 3.5。
        // 所以被隐藏的有数据的下级正好只有一个时，不论它自己满不满足门槛，都再隐藏一个
        Map<String, RollupNode> provinces = fourProvinces();
        provinces.put(TIANJIN, region(400, 6, "30"));
        Map<String, RollupNode> trees = nationOf(provinces);
        RegionHierarchy hierarchy = nationOver(TIANJIN, HEBEI, JIANGSU, SHANDONG);
        RegionalResult result = RegionalRollup.resolve(hierarchy, trees,
                Map.of(JIANGSU, Set.of(WALL_40)), params());
        long hidden = List.of(TIANJIN, HEBEI, JIANGSU, SHANDONG).stream()
                .filter(region -> !result.isStandalone(region, WALL_40)).count();
        assertThat(hidden).isEqualTo(2);
        // 4.0 各省都是 300，数值相同取编码小的天津
        assertThat(result.isStandalone(TIANJIN, WALL_40)).isFalse();
        RollupInvariants.assertRegionsAreSafe(hierarchy, result, params());
    }

    @Test
    void parentCellNotShown_hidesTheSameCellInEveryChild() {
        // 〔自行决定：从严〕上级的格子不单独显示（这里是全国被指定隐藏），各省的同一个格子都不单独显示，
        // 不然把各省加起来就是全国的数
        Map<String, RollupNode> provinces = fourProvinces();
        provinces.put(TIANJIN, region(400, 6, "30"));
        Map<String, RollupNode> trees = nationOf(provinces);
        RegionHierarchy hierarchy = nationOver(TIANJIN, HEBEI, JIANGSU, SHANDONG);
        RegionalResult result = RegionalRollup.resolve(hierarchy, trees, Map.of(NATION, Set.of(CELL)), params());
        for (String province : List.of(TIANJIN, HEBEI, JIANGSU, SHANDONG)) {
            assertThat(result.isStandalone(province, CELL)).as(province).isFalse();
        }
        RollupInvariants.assertRegionsAreSafe(hierarchy, result, params());
    }

    @Test
    void provinceAndItsCities_areAPairToo() {
        // 省与地级市：江苏可见，南京不可见（2 家），再隐藏数值最小的可见市苏州（240 < 无锡 360）
        RollupNode nanjing = region(300, 2, "30");
        RollupNode suzhou = region(310, 6, "40");
        RollupNode wuxi = region(320, 6, "60");
        Map<String, RollupNode> trees = new LinkedHashMap<>();
        trees.put(JIANGSU, RollupNode.combine(List.of(nanjing, suzhou, wuxi)));
        trees.put(NANJING, nanjing);
        trees.put(SUZHOU, suzhou);
        trees.put(WUXI, wuxi);
        RegionHierarchy hierarchy = RegionHierarchy.of(Map.of(JIANGSU, List.of(NANJING, WUXI, SUZHOU)));
        RegionalResult result = RegionalRollup.resolve(hierarchy, trees, params());
        assertThat(result.isStandalone(JIANGSU, CELL)).isTrue();
        assertThat(result.isStandalone(SUZHOU, CELL)).isFalse();
        assertThat(result.isStandalone(WUXI, CELL)).isTrue();
        RollupInvariants.assertRegionsAreSafe(hierarchy, result, params());
    }

    @Test
    void parentCellEqualToItsOnlyHiddenChild_isHiddenToo() {
        // 〔自行决定：从严，PRD 没有写这种情形〕南京的 3.5 只有 2 家，4.0 是陪它并进“其他”的；苏州没有 4.0 的货。
        // 江苏的 4.0 就是南京的 4.0：江苏照常显示的话，南京的规格合计减各可见壁厚再减它，就是南京的 3.5。
        // 下级已经没有可以再隐藏的，所以江苏的 4.0 也不单独显示
        RollupNode nanjing = region(300, 2, "30");
        RollupNode suzhou = RollupNode.branch("焊管", 1, List.of(
                RollupNode.branch("DN40", 40, List.of(
                        RollupNode.leaf("3.0", 20, even(310, 6, "70")),
                        RollupNode.leaf("3.5", 30, even(310, 6, "90")))),
                RollupNode.branch("DN50", 50, List.of(
                        RollupNode.leaf("2.75", 10, even(310, 6, "100")),
                        RollupNode.leaf("3.0", 20, even(310, 6, "80")),
                        RollupNode.leaf("3.5", 30, even(310, 6, "40"))))));
        Map<String, RollupNode> trees = new LinkedHashMap<>();
        trees.put(JIANGSU, RollupNode.combine(List.of(nanjing, suzhou)));
        trees.put(NANJING, nanjing);
        trees.put(SUZHOU, suzhou);
        RegionHierarchy hierarchy = RegionHierarchy.of(Map.of(JIANGSU, List.of(NANJING, SUZHOU)));

        // 单看江苏，4.0 满足门槛、是单独显示的；单看南京，4.0 并进了“其他”
        assertThat(TreeRollup.resolve(trees.get(JIANGSU), params()).isStandalone(WALL_40)).isTrue();
        assertThat(TreeRollup.resolve(nanjing, params()).isStandalone(WALL_40)).isFalse();

        RegionalResult result = RegionalRollup.resolve(hierarchy, trees, params());
        assertThat(result.isStandalone(NANJING, WALL_40)).isFalse();
        assertThat(result.isStandalone(JIANGSU, WALL_40)).isFalse();
        assertThat(result.tree(JIANGSU).orElseThrow().present(WALL_40)).isSameAs(CellDisclosure.MASKED);
        RollupInvariants.assertRegionsAreSafe(hierarchy, result, params());
    }

    @Test
    void salesRegionMadeOfWholeProvinces_listedAsATree_isSafeAcrossBothLevels() {
        // 自定义销售大区（华东 = 江苏 + 山东）列成一棵树：全国 → 华东、河北、天津；华东 → 江苏、山东
        Map<String, RollupNode> provinces = fourProvinces();
        Map<String, RollupNode> trees = nationOf(provinces);
        trees.put(EAST, RollupNode.combine(List.of(provinces.get(JIANGSU), provinces.get(SHANDONG))));
        RegionHierarchy hierarchy = RegionHierarchy.of(Map.of(
                NATION, List.of(EAST, HEBEI, TIANJIN),
                EAST, List.of(JIANGSU, SHANDONG)));
        assertThat(hierarchy.isTree()).isTrue();

        RegionalResult result = RegionalRollup.resolve(hierarchy, trees, params());
        // 全国 − 华东 − 河北 = 天津，所以把数值小的河北（600 < 华东 780）也隐藏
        assertThat(result.isStandalone(EAST, CELL)).isTrue();
        assertThat(result.isStandalone(HEBEI, CELL)).isFalse();
        // 华东以下两个省都可见，华东减它们是零
        assertThat(result.isStandalone(JIANGSU, CELL)).isTrue();
        assertThat(result.isStandalone(SHANDONG, CELL)).isTrue();
        // 拿全国、大区、省三级的数一起减：全国 − 江苏 − 山东 和 全国 − 华东 一样，是天津与河北的合计
        CellContributions acrossLevels = parentMinusVisible(result, NATION, CELL, JIANGSU, SHANDONG, HEBEI,
                TIANJIN);
        assertThat(total(acrossLevels)).isEqualByComparingTo("660");
        assertThat(passes(acrossLevels)).isTrue();
        RollupInvariants.assertRegionsAreSafe(hierarchy, result, params());
    }

    @Test
    void regionWithTwoParents_isCheckedAgainstEachOfThem() {
        // 一个省既在全国之下、又在销售大区之下（逐对检查，PRD 第 1.7 节列的三种上下级）
        Map<String, RollupNode> provinces = fourProvinces();
        Map<String, RollupNode> trees = nationOf(provinces);
        trees.put(EAST, RollupNode.combine(List.of(provinces.get(JIANGSU), provinces.get(SHANDONG))));
        RegionHierarchy hierarchy = RegionHierarchy.of(Map.of(
                NATION, List.of(TIANJIN, HEBEI, JIANGSU, SHANDONG),
                EAST, List.of(JIANGSU, SHANDONG)));
        assertThat(hierarchy.isTree()).isFalse();
        RegionalResult result = RegionalRollup.resolve(hierarchy, trees, params());
        // 全国与省：江苏被追加隐藏。华东与省：华东 − 山东 = 江苏，山东也隐藏
        assertThat(result.isStandalone(JIANGSU, CELL)).isFalse();
        assertThat(result.isStandalone(SHANDONG, CELL)).isFalse();
        assertThat(result.isStandalone(EAST, CELL)).isTrue();
        RollupInvariants.assertRegionsAreSafe(hierarchy, result, params());
    }

    @Test
    void parentDataNotLocatedInAnyChild_countsAsHidden() {
        // 全国有 4 家企业的货不在任何一个省的树里（下级没有传全，或者仓库没有归到省）：
        // 全国减各省得到这 4 家的数，不满足 k，照样追加隐藏
        Map<String, RollupNode> provinces = new LinkedHashMap<>();
        provinces.put(HEBEI, hebei());
        provinces.put(SHANDONG, shandong());
        provinces.put(JIANGSU, jiangsu());
        Map<String, RollupNode> trees = new LinkedHashMap<>(provinces);
        List<RollupNode> all = new ArrayList<>(provinces.values());
        all.add(region(600, 4, "30"));
        trees.put(NATION, RollupNode.combine(all));
        RegionHierarchy hierarchy = nationOver(TIANJIN, HEBEI, JIANGSU, SHANDONG);
        RegionalResult result = RegionalRollup.resolve(hierarchy, trees, params());
        assertThat(result.tree(TIANJIN)).isEmpty();
        assertThat(result.isStandalone(NATION, CELL)).isTrue();
        assertThat(result.isStandalone(JIANGSU, CELL)).isFalse();
        RollupInvariants.assertRegionsAreSafe(hierarchy, result, params());
    }

    @Test
    void salesAndInventory_areResolvedSeparately() {
        // PV-05：销量和库存分别处理。销量上天津不可见，库存上各省都可见，两次调用互不影响
        Map<String, RollupNode> sales = nationOf(fourProvinces());
        Map<String, RollupNode> inventoryProvinces = new LinkedHashMap<>();
        int first = 100;
        for (String province : List.of(HEBEI, SHANDONG, JIANGSU, TIANJIN)) {
            inventoryProvinces.put(province, region(Measure.inventoryTonnage(), first, 6, "40", "50"));
            first += 100;
        }
        Map<String, RollupNode> inventory = nationOf(inventoryProvinces);
        RegionHierarchy hierarchy = nationOver(TIANJIN, HEBEI, JIANGSU, SHANDONG);
        assertThat(RegionalRollup.resolve(hierarchy, sales, params()).isStandalone(JIANGSU, CELL)).isFalse();
        assertThat(RegionalRollup.resolve(hierarchy, inventory, params()).isStandalone(JIANGSU, CELL)).isTrue();

        // 销量的树和库存的树不能放在一次调用里
        Map<String, RollupNode> mixed = new LinkedHashMap<>(sales);
        mixed.put(JIANGSU, inventory.get(JIANGSU));
        assertThatThrownBy(() -> RegionalRollup.resolve(hierarchy, mixed, params()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("同一个度量");
    }

    @Test
    void productLevel_isNotTouched() {
        // 第 1.7 节：适用于品名以下的全部层级，品名一级不变。天津的品名被屏蔽（只有 2 家），
        // 全国和其余各省的品名照常显示
        Map<String, RollupNode> provinces = new LinkedHashMap<>();
        provinces.put(HEBEI, hebei());
        provinces.put(SHANDONG, shandong());
        provinces.put(JIANGSU, jiangsu());
        provinces.put(TIANJIN, RollupNode.branch("焊管", 1, List.of(RollupNode.branch("DN50", 50, List.of(
                RollupNode.leaf("3.5", 30, sales(400, "30", "30")))))));
        Map<String, RollupNode> trees = nationOf(provinces);
        RegionalResult result = RegionalRollup.resolve(nationOver(TIANJIN, HEBEI, JIANGSU, SHANDONG), trees,
                params());
        assertThat(result.tree(TIANJIN).orElseThrow().node(NodePath.root()).orElseThrow().state())
                .isEqualTo(NodeState.MASKED);
        for (String region : List.of(NATION, HEBEI, JIANGSU, SHANDONG)) {
            assertThat(result.isStandalone(region, NodePath.root())).as(region).isTrue();
        }
        // 品名以下照常检查：天津的 DN50 × 3.5 不可见，江苏的被追加隐藏
        assertThat(result.isStandalone(JIANGSU, CELL)).isFalse();
    }

    // ------------------------------------------------------------ 已知的缺口

    @Test
    void knownGap_rowAndRegionEquationsSolvedTogether_revealASumBelowTheThreshold() {
        // 这一条记的是 PRD 的规则（逐行合并 + 逐对地区追加屏蔽）挡不住的一种减法，不是想要的结果。
        // 每一行、每一对上下级单独看都满足要求（下面先断言这一点），但把两个方向的等式联立：
        //   河北 X + 河北 Y = (全国 X − 各可见省 X) + (全国 Y − 各可见省 Y) − 山西这一行的“其他”
        // 得到河北 X、Y 两个壁厚的合计，它只有 3 家企业。补上这个缺口要对“地区 × 壁厚”整张表做联立检查，
        // PRD 没有这一步（见汇报“没解决的问题”和待确认问题）。哪天补上了，这一条的最后几行断言要反过来
        Map<String, RollupNode> provinces = new LinkedHashMap<>();
        provinces.put(HEBEI, walls(100, some(100, 3, "10"), some(100, 3, "10"), some(100, 6, "20"), some(100, 6, "50")));
        provinces.put(SHANXI, walls(200, some(200, 3, "10"), some(200, 6, "20"), some(200, 6, "50"), some(200, 6, "50")));
        provinces.put(JIANGSU, walls(300, some(300, 6, "50"), some(300, 6, "50"), some(300, 3, "10"), some(300, 6, "20")));
        provinces.put(SHANDONG, walls(400, some(400, 6, "50"), some(400, 6, "50"), some(400, 6, "20"), some(400, 3, "10")));
        Map<String, RollupNode> trees = nationOf(provinces);
        RegionHierarchy hierarchy = nationOver(HEBEI, SHANXI, JIANGSU, SHANDONG);
        RegionalResult result = RegionalRollup.resolve(hierarchy, trees, params());

        // 逐行、逐对的要求都满足
        RollupInvariants.assertRegionsAreSafe(hierarchy, result, params());
        NodePath row = NodePath.of("DN50");
        NodePath x = row.child("X");
        NodePath y = row.child("Y");
        assertThat(result.isStandalone(HEBEI, x)).isFalse();
        assertThat(result.isStandalone(HEBEI, y)).isFalse();
        assertThat(result.isStandalone(NATION, x)).isTrue();
        assertThat(result.isStandalone(NATION, y)).isTrue();

        // 只用发布出来的数做减法
        BigDecimal derived = published(result, NATION, x).add(published(result, NATION, y));
        for (String province : List.of(SHANXI, JIANGSU, SHANDONG)) {
            for (NodePath cellPath : List.of(x, y)) {
                if (result.isStandalone(province, cellPath)) {
                    derived = derived.subtract(published(result, province, cellPath));
                }
            }
        }
        CellDisclosure otherOfShanxi = result.tree(SHANXI).orElseThrow().presentOther(row).orElseThrow();
        derived = derived.subtract(((CellDisclosure.Shown) otherOfShanxi).value());

        CellContributions hebeiXAndY = CellContributions.combine(List.of(
                provinces.get(HEBEI).children().get(0).children().get(2).contributions(),
                provinces.get(HEBEI).children().get(0).children().get(3).contributions()));
        assertThat(derived).isEqualByComparingTo(total(hebeiXAndY)).isEqualByComparingTo("60");
        assertThat(passes(hebeiXAndY)).isFalse();
    }

    @Test
    void knownGap_regionWithTwoParents_nationMinusSalesRegionMinusVisibleProvince_revealsAHiddenProvince() {
        // 这一条记的是逐对检查挡不住的另一种减法（OQ-298），不是想要的结果。
        // 江苏、山东既直属全国、又属于华东。每一对上下级单独看都满足要求（下面先断言这一点），
        // 但 全国 − 华东 − 河北 正好是天津，它只有 2 家企业。
        // 把关系列成一棵树（全国 → 华东、河北、天津；华东 → 江苏、山东）就挡得住，
        // 见 salesRegionMadeOfWholeProvinces_listedAsATree_isSafeAcrossBothLevels。哪天两个上级的列法也补上了，
        // 这一条的最后几行断言要反过来
        Map<String, RollupNode> provinces = fourProvinces();
        Map<String, RollupNode> trees = nationOf(provinces);
        trees.put(EAST, RollupNode.combine(List.of(provinces.get(JIANGSU), provinces.get(SHANDONG))));
        RegionHierarchy hierarchy = RegionHierarchy.of(Map.of(
                NATION, List.of(TIANJIN, HEBEI, JIANGSU, SHANDONG),
                EAST, List.of(JIANGSU, SHANDONG)));
        assertThat(hierarchy.isTree()).isFalse();
        RegionalResult result = RegionalRollup.resolve(hierarchy, trees, params());

        RollupInvariants.assertRegionsAreSafe(hierarchy, result, params());
        assertThat(result.isStandalone(TIANJIN, CELL)).isFalse();

        // 只用发布出来的数做减法
        BigDecimal derived = published(result, NATION, CELL)
                .subtract(published(result, EAST, CELL))
                .subtract(published(result, HEBEI, CELL));
        CellContributions tianjinCell = provinces.get(TIANJIN).children().get(1).children().get(2).contributions();
        assertThat(derived).isEqualByComparingTo(total(tianjinCell)).isEqualByComparingTo("60");
        assertThat(passes(tianjinCell)).isFalse();
    }

    @Test
    void knownGap_sameProvincesUnderTwoListings_hideDifferentProvinces_andTheDifferenceRevealsAHiddenOne() {
        // 这一条记的是“把销售大区列成树”带来的另一种减法（OQ-298），不是想要的结果。
        // 同一批数据，没有大区时（全国 → 四个省）陪着天津隐藏的是江苏；有了华东（全国 → 华东、河北、天津）
        // 陪着隐藏的是河北。两种列法各自都满足要求，但一家厂家改一次大区的划分（或者两家划分不同的厂家
        // 把数凑在一起），拿第一种列法里的河北、第二种列法里的江苏和山东去减全国，正好是天津
        Map<String, RollupNode> provinces = fourProvinces();
        Map<String, RollupNode> flatTrees = nationOf(provinces);
        RegionHierarchy flat = nationOver(TIANJIN, HEBEI, JIANGSU, SHANDONG);
        RegionalResult withoutSalesRegion = RegionalRollup.resolve(flat, flatTrees, params());
        RollupInvariants.assertRegionsAreSafe(flat, withoutSalesRegion, params());

        Map<String, RollupNode> treeTrees = nationOf(provinces);
        treeTrees.put(EAST, RollupNode.combine(List.of(provinces.get(JIANGSU), provinces.get(SHANDONG))));
        RegionHierarchy tree = RegionHierarchy.of(Map.of(
                NATION, List.of(EAST, HEBEI, TIANJIN),
                EAST, List.of(JIANGSU, SHANDONG)));
        RegionalResult withSalesRegion = RegionalRollup.resolve(tree, treeTrees, params());
        RollupInvariants.assertRegionsAreSafe(tree, withSalesRegion, params());

        assertThat(withoutSalesRegion.isStandalone(TIANJIN, CELL)).isFalse();
        assertThat(withSalesRegion.isStandalone(TIANJIN, CELL)).isFalse();

        // 只用两种列法下发布出来的数做减法
        BigDecimal derived = published(withoutSalesRegion, NATION, CELL)
                .subtract(published(withoutSalesRegion, HEBEI, CELL))
                .subtract(published(withSalesRegion, JIANGSU, CELL))
                .subtract(published(withSalesRegion, SHANDONG, CELL));
        CellContributions tianjinCell = provinces.get(TIANJIN).children().get(1).children().get(2).contributions();
        assertThat(derived).isEqualByComparingTo(total(tianjinCell)).isEqualByComparingTo("60");
        assertThat(passes(tianjinCell)).isFalse();
    }

    /** 一个规格 DN50，六个壁厚：V1、V2 各省都明显满足门槛，X、Y、Z、W 由入参给。 */
    private static RollupNode walls(int firstEnterprise, CellContributions x, CellContributions y,
                                    CellContributions z, CellContributions w) {
        return RollupNode.branch("焊管", 1, List.of(RollupNode.branch("DN50", 50, List.of(
                RollupNode.leaf("V1", 1, some(firstEnterprise, 6, "500")),
                RollupNode.leaf("V2", 2, some(firstEnterprise, 6, "400")),
                RollupNode.leaf("X", 3, x),
                RollupNode.leaf("Y", 4, y),
                RollupNode.leaf("Z", 5, z),
                RollupNode.leaf("W", 6, w)))));
    }

    private static CellContributions some(int firstEnterprise, int count, String amount) {
        return some(Measure.salesTonnage(), firstEnterprise, count, amount);
    }

    private static BigDecimal published(RegionalResult result, String region, NodePath path) {
        CellDisclosure disclosure = result.tree(region).orElseThrow().present(path);
        assertThat(disclosure).isInstanceOf(CellDisclosure.Shown.class);
        return ((CellDisclosure.Shown) disclosure).value();
    }

    // ------------------------------------------------------------ 入参

    @Test
    void childTreeWithoutParentTree_isRejected() {
        Map<String, RollupNode> trees = new LinkedHashMap<>(fourProvinces());
        assertThatThrownBy(() -> RegionalRollup.resolve(nationOver(TIANJIN, HEBEI, JIANGSU, SHANDONG), trees,
                params())).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("上级地区也要传");
    }

    @Test
    void differentProductsInOneCall_areRejected() {
        Map<String, RollupNode> trees = nationOf(fourProvinces());
        trees.put(JIANGSU, RollupNode.branch("无缝管", 2, List.of(RollupNode.leaf("DN50", 50, even(300, 6, "40")))));
        assertThatThrownBy(() -> RegionalRollup.resolve(nationOver(TIANJIN, HEBEI, JIANGSU, SHANDONG), trees,
                params())).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("同一个品名");
    }

    @Test
    void hierarchyWithACycle_isRejected() {
        assertThatThrownBy(() -> RegionHierarchy.of(Map.of("A", List.of("B"), "B", List.of("A"))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("环");
        assertThatThrownBy(() -> RegionHierarchy.of(Map.of("A", List.of(" "))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void hierarchy_ordersParentsTopDown() {
        RegionHierarchy hierarchy = RegionHierarchy.of(Map.of(
                JIANGSU, List.of(SUZHOU, NANJING),
                NATION, List.of(JIANGSU, HEBEI),
                EAST, List.of(JIANGSU)));
        assertThat(hierarchy.parentsTopDown()).containsExactly(NATION, EAST, JIANGSU);
        assertThat(hierarchy.children(JIANGSU)).containsExactly(NANJING, SUZHOU);
        assertThat(hierarchy.children(NANJING)).isEmpty();
        assertThat(RegionHierarchy.none().parentsTopDown()).isEmpty();
    }

    @Test
    void noHierarchy_isJustTheTreeRollupOfEachRegion() {
        Map<String, RollupNode> trees = nationOf(fourProvinces());
        RegionalResult result = RegionalRollup.resolve(RegionHierarchy.none(), trees, params());
        for (String region : result.regions()) {
            assertThat(result.tree(region).orElseThrow().hiddenPaths()).as(region)
                    .isEqualTo(TreeRollup.resolve(trees.get(region), params()).hiddenPaths());
        }
        assertThat(result.toString()).doesNotContain("240");
    }
}
