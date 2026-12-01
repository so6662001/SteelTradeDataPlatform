package com.sdp.disclosure.rollup;

import static com.sdp.disclosure.rollup.RollupFixtures.params;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.disclosure.CellContributions;
import com.sdp.disclosure.EnterpriseContribution;
import com.sdp.disclosure.Measure;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * 属性测试：随机造树、造地区关系、造几个周期，检查“厂家拿发布出来的数去减，得不到不该得到的东西”。
 * 随机数用固定的种子，失败时信息里带着第几组，可以重放。
 *
 * <p>检查都重新调内核算（{@link RollupInvariants}），不看被测代码记下的中间结果。每条属性另外数一下
 * “真的发生了要检查的情形”的次数，免得造出来的数据太规整、断言一次都没有真正起作用。
 */
@Timeout(value = 180, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class RollupPropertyTest {

    private static final int CASES = 400;
    private static final List<String> SPECS = List.of("S1", "S2", "S3", "S4");
    private static final List<String> WALLS = List.of("W1", "W2", "W3", "W4");

    // ------------------------------------------------------------ 造数据

    /** 一个格子：0 到 8 家企业；偶尔有一家特别大（优势度）；企业多数是本地区的，少数跨地区。 */
    private static CellContributions randomCell(Random random, int regionIndex) {
        int roll = random.nextInt(10);
        int count = roll == 0 ? 0 : roll < 5 ? 1 + random.nextInt(4) : 5 + random.nextInt(4);
        Set<Long> enterprises = new LinkedHashSet<>();
        while (enterprises.size() < count) {
            enterprises.add(random.nextInt(8) == 0 ? 1L + random.nextInt(3)
                    : regionIndex * 100L + 10 + random.nextInt(9));
        }
        List<EnterpriseContribution> rows = new ArrayList<>();
        boolean dominant = random.nextInt(10) == 0;
        for (Long enterprise : enterprises) {
            long amount = 1 + random.nextInt(100);
            if (dominant) {
                amount *= 30;
                dominant = false;
            }
            rows.add(new EnterpriseContribution(enterprise, BigDecimal.valueOf(amount)));
        }
        return CellContributions.of(Measure.salesTonnage(), rows);
    }

    /** 一个最下级地区的树：品名 → 1 至 4 个规格 → 每个规格 1 至 4 个壁厚。 */
    private static RollupNode randomTree(Random random, int regionIndex) {
        return randomTree(random, regionIndex, SPECS, WALLS);
    }

    private static RollupNode randomTree(Random random, int regionIndex, List<String> specKeys,
                                         List<String> wallKeys) {
        List<RollupNode> specs = new ArrayList<>();
        for (int s = 0; s < specKeys.size(); s++) {
            if (!specs.isEmpty() && random.nextInt(6) == 0) {
                continue;
            }
            List<RollupNode> walls = new ArrayList<>();
            for (int w = 0; w < wallKeys.size(); w++) {
                if (!walls.isEmpty() && random.nextInt(5) == 0) {
                    continue;
                }
                walls.add(RollupNode.leaf(wallKeys.get(w), w, randomCell(random, regionIndex)));
            }
            specs.add(RollupNode.branch(specKeys.get(s), s, walls));
        }
        return RollupNode.branch("P", 1, specs);
    }

    /** 随机的地区关系和各地区的树。上级的树是它各下级的树按企业相加；全国偶尔另有落不到任何省的数据。 */
    private record Regions(RegionHierarchy hierarchy, Map<String, RollupNode> trees) {
    }

    private static Regions randomRegions(Random random) {
        Map<String, List<String>> children = new LinkedHashMap<>();
        Map<String, RollupNode> trees = new LinkedHashMap<>();
        int provinceCount = 3 + random.nextInt(3);
        List<String> provinces = new ArrayList<>();
        int regionIndex = 1;
        for (int p = 0; p < provinceCount; p++) {
            String province = String.valueOf(11 + p);
            provinces.add(province);
            if (random.nextInt(3) == 0) {
                // 这个省下面有 2 至 3 个市
                List<String> cities = new ArrayList<>();
                List<RollupNode> cityTrees = new ArrayList<>();
                int cityCount = 2 + random.nextInt(2);
                for (int c = 0; c < cityCount; c++) {
                    String city = province + "0" + (c + 1);
                    cities.add(city);
                    RollupNode tree = randomTree(random, regionIndex++);
                    trees.put(city, tree);
                    cityTrees.add(tree);
                }
                children.put(province, cities);
                trees.put(province, RollupNode.combine(cityTrees));
            } else {
                trees.put(province, randomTree(random, regionIndex++));
            }
        }
        List<String> underNation = new ArrayList<>(provinces);
        if (random.nextInt(3) == 0) {
            // 前两个省组成一个销售大区，关系列成树：全国 → 大区 → 省
            List<String> inRegion = List.of(provinces.get(0), provinces.get(1));
            children.put("R1", inRegion);
            trees.put("R1", RollupNode.combine(List.of(trees.get(inRegion.get(0)), trees.get(inRegion.get(1)))));
            underNation.removeAll(inRegion);
            underNation.add("R1");
        }
        children.put("00", underNation);
        List<RollupNode> nationParts = new ArrayList<>();
        for (String child : underNation) {
            nationParts.add(trees.get(child));
        }
        if (random.nextInt(5) == 0) {
            nationParts.add(randomTree(random, regionIndex));
        }
        trees.put("00", RollupNode.combine(nationParts));
        return new Regions(RegionHierarchy.of(children), trees);
    }

    private static Set<NodePath> allCells(RegionalResult result) {
        Set<NodePath> cells = new LinkedHashSet<>();
        for (String region : result.regions()) {
            cells.addAll(result.tree(region).orElseThrow().cellPaths());
        }
        return cells;
    }

    // ------------------------------------------------------------ 属性

    /**
     * T-M4-05 清单点名要的断言（PV-132）：上级地区的格子减去各可见下级的同一格子，
     * 要么是零，要么满足 k 和优势度。
     */
    @Test
    void parentRegionCellMinusVisibleChildren_isZeroOrMeetsKAndDominance() {
        Random random = new Random(20261201L);
        int nonZeroDifferences = 0;
        int casesWithExtraHiding = 0;
        for (int index = 0; index < CASES; index++) {
            Regions regions = randomRegions(random);
            RegionalResult result = RegionalRollup.resolve(regions.hierarchy(), regions.trees(), params());
            boolean extra = false;
            for (String parent : regions.hierarchy().parentsTopDown()) {
                ResolvedTree parentTree = result.tree(parent).orElseThrow();
                for (NodePath cell : allCells(result)) {
                    if (!parentTree.isStandalone(cell)) {
                        continue;
                    }
                    CellContributions difference = parentTree.node(cell).orElseThrow().source().contributions();
                    for (String child : regions.hierarchy().children(parent)) {
                        Optional<ResolvedNode> node = result.tree(child).flatMap(tree -> tree.node(cell));
                        if (node.isPresent() && node.get().state().standalone()) {
                            difference = difference.minus(node.get().source().contributions());
                        }
                    }
                    if (difference.hasNoData()) {
                        continue;
                    }
                    nonZeroDifferences++;
                    assertThat(RollupInvariants.passes(difference, params()))
                            .as("第 %d 组：上级 %s 的格子 %s 减去各可见下级，差既不是零也不满足 k 和优势度", index, parent, cell)
                            .isTrue();
                }
            }
            // 更严的几条一起查：差出来的数不能只来自一个下级；上级不显示的格子下级也不显示；每棵树自己安全
            RollupInvariants.assertRegionsAreSafe(regions.hierarchy(), result, params());
            for (String region : result.regions()) {
                ResolvedTree alone = TreeRollup.resolve(regions.trees().get(region), params());
                extra |= !alone.hiddenPaths().containsAll(result.tree(region).orElseThrow().hiddenPaths());
            }
            if (extra) {
                casesWithExtraHiding++;
            }
        }
        assertThat(nonZeroDifferences).as("真的减出了非零的差的次数").isGreaterThan(500);
        assertThat(casesWithExtraHiding).as("地区方向的检查真的多隐藏了格子的组数").isGreaterThan(50);
    }

    @Test
    void provinceScale_thirtyOneProvincesAndAFewHundredCells_staysSafeAndFinishes() {
        // 规模接近真实的一次：全国 31 个省，一个品名 20 个规格 × 8 个壁厚。这里只看结果安全、能在超时以内算完；
        // 真实数据上的耗时要到预聚合（T-M4-06）里量
        Random random = new Random(31L);
        List<String> specs = new ArrayList<>();
        for (int s = 1; s <= 20; s++) {
            specs.add("S" + s);
        }
        List<String> walls = new ArrayList<>();
        for (int w = 1; w <= 8; w++) {
            walls.add("W" + w);
        }
        Map<String, RollupNode> trees = new LinkedHashMap<>();
        List<String> provinces = new ArrayList<>();
        for (int p = 0; p < 31; p++) {
            String province = String.valueOf(11 + p);
            provinces.add(province);
            trees.put(province, randomTree(random, p + 1, specs, walls));
        }
        trees.put("00", RollupNode.combine(new ArrayList<>(trees.values())));
        RegionHierarchy hierarchy = RegionHierarchy.of(Map.of("00", provinces));
        RegionalResult result = RegionalRollup.resolve(hierarchy, trees, params());
        RollupInvariants.assertRegionsAreSafe(hierarchy, result, params());
        assertThat(result.tree("00").orElseThrow().cellPaths().size()).isGreaterThan(150);
    }

    @Test
    void singleTree_isSafe_deterministic_andIndependentOfTheRequestedLevel() {
        Random random = new Random(7L);
        int merged = 0;
        int rolledUp = 0;
        for (int index = 0; index < CASES; index++) {
            RollupNode tree = randomTree(random, 1);
            ResolvedTree resolved = TreeRollup.resolve(tree, params());
            RollupInvariants.assertTreeIsSafe(resolved);

            // 成员换一个顺序给，结果相同（PV-87）
            List<RollupNode> shuffledSpecs = new ArrayList<>();
            for (RollupNode spec : tree.children()) {
                List<RollupNode> walls = new ArrayList<>(spec.children());
                Collections.shuffle(walls, random);
                shuffledSpecs.add(RollupNode.branch(spec.key(), spec.sortNo(), walls));
            }
            Collections.shuffle(shuffledSpecs, random);
            ResolvedTree again = TreeRollup.resolve(RollupNode.branch("P", 1, shuffledSpecs), params());
            assertThat(again.hiddenPaths()).as("第 %d 组", index).isEqualTo(resolved.hiddenPaths());

            // 只请求到规格一级：各规格的结果和请求到壁厚一级时相同
            List<RollupNode> specsOnly = new ArrayList<>();
            for (RollupNode spec : tree.children()) {
                specsOnly.add(RollupNode.leaf(spec.key(), spec.sortNo(), spec.contributions()));
            }
            ResolvedTree coarse = TreeRollup.resolve(RollupNode.branch("P", 1, specsOnly), params());
            for (RollupNode spec : tree.children()) {
                NodePath path = NodePath.of(spec.key());
                assertThat(coarse.node(path).orElseThrow().state()).as("第 %d 组 %s", index, path)
                        .isEqualTo(resolved.node(path).orElseThrow().state());
            }
            for (ResolvedNode node : resolved.nodes()) {
                merged += node.state() == NodeState.MERGED ? 1 : 0;
                rolledUp += node.childrenRolledUp() ? 1 : 0;
            }
        }
        assertThat(merged).as("并进“其他”的节点数").isGreaterThan(100);
        assertThat(rolledUp).as("上卷的行数").isGreaterThan(50);
    }

    @Test
    void forcedCells_neverShow_andTheTreeStaysSafe() {
        Random random = new Random(11L);
        for (int index = 0; index < CASES; index++) {
            RollupNode tree = randomTree(random, 1);
            List<NodePath> cells = TreeRollup.resolve(tree, params()).cellPaths();
            Set<NodePath> forced = new LinkedHashSet<>();
            for (NodePath cell : cells) {
                if (random.nextInt(4) == 0) {
                    forced.add(cell);
                }
            }
            ResolvedTree resolved = TreeRollup.resolve(tree, forced, params(1 + random.nextInt(3)));
            for (NodePath cell : forced) {
                assertThat(resolved.isStandalone(cell)).as("第 %d 组 %s", index, cell).isFalse();
            }
            RollupInvariants.assertTreeIsSafe(resolved);
        }
    }

    @Test
    void series_usesOneSetOfCellsAtEveryTimePoint_andHidesAtLeastWhatEachPointHides() {
        Random random = new Random(13L);
        int unified = 0;
        for (int index = 0; index < CASES; index++) {
            List<RollupNode> periods = new ArrayList<>();
            int count = 2 + random.nextInt(3);
            for (int p = 0; p < count; p++) {
                periods.add(randomTree(random, 1));
            }
            List<ResolvedTree> series = PeriodRollup.resolveSeries(periods, params());
            Set<NodePath> cells = new LinkedHashSet<>();
            series.forEach(tree -> cells.addAll(tree.cellPaths()));
            for (NodePath cell : cells) {
                boolean first = series.get(0).isStandalone(cell);
                for (ResolvedTree point : series) {
                    assertThat(point.isStandalone(cell)).as("第 %d 组 %s", index, cell).isEqualTo(first);
                }
            }
            for (int p = 0; p < count; p++) {
                RollupInvariants.assertTreeIsSafe(series.get(p));
                Set<NodePath> alone = TreeRollup.resolve(periods.get(p), params()).hiddenPaths();
                assertThat(series.get(p).hiddenPaths()).as("第 %d 组", index).containsAll(alone);
                unified += series.get(p).hiddenPaths().size() > alone.size() ? 1 : 0;
            }
        }
        assertThat(unified).as("因为别的时间点而多隐藏了格子的次数").isGreaterThan(100);
    }

    @Test
    void range_hidesWhateverAnyPeriodHides_andStaysSafeAcrossRegions() {
        Random random = new Random(17L);
        int hiddenBecauseOfAPeriod = 0;
        for (int index = 0; index < CASES / 2; index++) {
            // 各周期用同一套地区关系：先造一个周期，再照它的地区造另外几个周期
            Regions first = randomRegions(new Random(1000L + index));
            List<Map<String, RollupNode>> periods = new ArrayList<>();
            periods.add(first.trees());
            int count = 1 + random.nextInt(3);
            for (int p = 1; p <= count; p++) {
                Regions next = randomRegions(new Random(1000L + index));
                periods.add(reshuffled(next, random));
            }
            RegionalRollup.RangeResult result = RegionalRollup.resolveRange(first.hierarchy(), periods, params());
            RollupInvariants.assertRegionsAreSafe(first.hierarchy(), result.range(), params());
            for (int p = 0; p < periods.size(); p++) {
                RegionalResult period = result.periods().get(p);
                RollupInvariants.assertRegionsAreSafe(first.hierarchy(), period, params());
                for (String region : period.regions()) {
                    ResolvedTree inRange = result.range().tree(region).orElseThrow();
                    // 范围里单独显示的格子，在每个周期里都单独显示：两个范围相减只能得到本来就能查到的周期
                    assertThat(inRange.hiddenPaths()).as("第 %d 组 %s", index, region)
                            .containsAll(period.tree(region).orElseThrow().hiddenPaths());
                }
            }
            for (String region : result.range().regions()) {
                ResolvedTree inRange = result.range().tree(region).orElseThrow();
                ResolvedTree unforced = TreeRollup.resolve(inRange.source(), params());
                hiddenBecauseOfAPeriod += inRange.hiddenPaths().size() > unforced.hiddenPaths().size() ? 1 : 0;
            }
        }
        assertThat(hiddenBecauseOfAPeriod).isGreaterThan(100);
    }

    @Test
    void seriesWithRegions_keepsOneSetOfCellsPerRegion_andEveryPointIsSafe() {
        Random random = new Random(19L);
        for (int index = 0; index < CASES / 4; index++) {
            Regions first = randomRegions(new Random(5000L + index));
            List<Map<String, RollupNode>> periods = new ArrayList<>();
            periods.add(first.trees());
            int count = 1 + random.nextInt(2);
            for (int p = 1; p <= count; p++) {
                periods.add(reshuffled(randomRegions(new Random(5000L + index)), random));
            }
            List<RegionalResult> series = RegionalRollup.resolveSeries(first.hierarchy(), periods, params());
            for (RegionalResult point : series) {
                RollupInvariants.assertRegionsAreSafe(first.hierarchy(), point, params());
                for (String region : point.regions()) {
                    for (NodePath cell : allCells(point)) {
                        assertThat(point.isStandalone(region, cell)).as("第 %d 组 %s %s", index, region, cell)
                                .isEqualTo(series.get(0).isStandalone(region, cell));
                    }
                }
            }
        }
    }

    /**
     * 同一套地区关系下另一个周期的数据：最下级地区各自重新造一棵树，上级照样由下级相加。
     * 入参是用同一个种子造出来的那一份（地区的编码和上下级完全相同），这里只把数据换掉。
     */
    private static Map<String, RollupNode> reshuffled(Regions template, Random random) {
        RegionHierarchy hierarchy = template.hierarchy();
        Map<String, RollupNode> trees = new LinkedHashMap<>();
        int regionIndex = 1;
        for (String region : template.trees().keySet()) {
            if (hierarchy.children(region).isEmpty()) {
                trees.put(region, randomTree(random, regionIndex++));
            }
        }
        List<String> bottomUp = new ArrayList<>(hierarchy.parentsTopDown());
        Collections.reverse(bottomUp);
        for (String parent : bottomUp) {
            List<RollupNode> parts = new ArrayList<>();
            for (String child : hierarchy.children(parent)) {
                parts.add(trees.get(child));
            }
            trees.put(parent, RollupNode.combine(parts));
        }
        return trees;
    }
}
