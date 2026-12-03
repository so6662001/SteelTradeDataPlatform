package com.sdp.disclosure.jointcheck;

import static com.sdp.disclosure.jointcheck.JointFixtures.params;
import static com.sdp.disclosure.jointcheck.JointFixtures.passes;
import static com.sdp.disclosure.jointcheck.JointFixtures.some;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.disclosure.CellContributions;
import com.sdp.disclosure.rollup.NodePath;
import com.sdp.disclosure.rollup.RegionHierarchy;
import com.sdp.disclosure.rollup.RegionalResult;
import com.sdp.disclosure.rollup.RegionalRollup;
import com.sdp.disclosure.rollup.ResolvedNode;
import com.sdp.disclosure.rollup.ResolvedTree;
import com.sdp.disclosure.rollup.RollupNode;
import com.sdp.disclosure.rollup.TreeRollup;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * 整张表联立检查原型的用例：逐对追加屏蔽的复刻和原版一致；原版挡不住的那个例子在联立检查下算不出来；
 * 随机的小表上联立检查以后查不出不够门槛的合计；查不完或者修不动的表退到做法 A；跨周期的范围不带来新的等式。
 */
@Timeout(value = 300, unit = TimeUnit.SECONDS)
class JointCheckTest {

    private static final String NATION = "CN";
    private static final long CAP = 200_000;

    @Test
    void replica_givesTheSameResultAsRegionalRollup() {
        int cells = 0;
        int hiddenByRegionCheck = 0;
        for (int seed = 1; seed <= 40; seed++) {
            Scenarios.Scenario scenario = seed % 4 == 0
                    ? Scenarios.random("市", seed, 3, 3, 3, 4, 60, 2.5)
                    : Scenarios.random("省", seed, 6, 0, 4, 4, 50, 2.0);
            RegionalResult original = RegionalRollup.resolve(scenario.hierarchy(), scenario.trees(), params());
            Map<String, ResolvedTree> replica = PairwiseReplica.resolve(scenario.hierarchy(), scenario.trees(),
                    new HashMap<>(), params(), null);
            assertThat(replica.keySet()).isEqualTo(original.regions());
            for (String region : original.regions()) {
                ResolvedTree expected = original.tree(region).orElseThrow();
                ResolvedTree alone = TreeRollup.resolve(scenario.trees().get(region), params());
                for (ResolvedNode node : expected.nodes()) {
                    assertThat(replica.get(region).node(node.path()).orElseThrow().state())
                            .as("种子 %d，地区 %s，格子 %s", seed, region, node.path()).isEqualTo(node.state());
                    cells++;
                    hiddenByRegionCheck += alone.isStandalone(node.path()) && !node.state().standalone() ? 1 : 0;
                }
            }
        }
        // 防止空转：确实有因为地区方向的检查而被追加隐藏的格子
        assertThat(cells).isGreaterThan(5000);
        assertThat(hiddenByRegionCheck).isGreaterThan(50);
    }

    @Test
    void knownGap_pairwiseLeavesASumBelowTheThreshold_jointCheckRemovesIt() {
        // 和 RegionalRollupTest.knownGap_rowAndRegionEquationsSolvedTogether_revealASumBelowTheThreshold 同样的数据
        Map<String, RollupNode> provinces = new LinkedHashMap<>();
        provinces.put("130000", walls(100, some(100, 3, "10"), some(100, 3, "10"), some(100, 6, "20"), some(100, 6, "50")));
        provinces.put("140000", walls(200, some(200, 3, "10"), some(200, 6, "20"), some(200, 6, "50"), some(200, 6, "50")));
        provinces.put("320000", walls(300, some(300, 6, "50"), some(300, 6, "50"), some(300, 3, "10"), some(300, 6, "20")));
        provinces.put("370000", walls(400, some(400, 6, "50"), some(400, 6, "50"), some(400, 6, "20"), some(400, 3, "10")));
        Map<String, RollupNode> trees = new TreeMap<>(provinces);
        trees.put(NATION, RollupNode.combine(new ArrayList<>(provinces.values())));
        RegionHierarchy hierarchy = RegionHierarchy.of(Map.of(NATION, provinces.keySet()));
        RegionTable table = RegionTable.of(hierarchy, NATION, trees);

        // 只做逐对追加屏蔽：能算出河北 X + Y，只有 3 家企业
        Map<String, ResolvedTree> pairwise = asMap(RegionalRollup.resolve(hierarchy, trees, params()));
        LinearAudit.Report before = table.analyze(pairwise, true, false)
                .enumerate(params().disclosure(), List.of(), CAP, false);
        int hebei = 0;
        NodePath row = NodePath.of("DN50");
        int[] xAndY = table.atomsOf("130000", new int[] {table.leavesUnder(row.child("X"))[0],
            table.leavesUnder(row.child("Y"))[0]}, true);
        assertThat(table.leafRegionOfAtom(xAndY[0])).isEqualTo(hebei);
        assertThat(before.findings()).anySatisfy(finding -> {
            assertThat(finding.kind()).isEqualTo(LinearAudit.Kind.BELOW_THRESHOLD);
            assertThat(finding.unknowns()).containsExactly(xAndY);
        });

        // 联立检查以后查不出来；全国的结果和单独判定全国时一样；再跑一次结果相同
        JointCheck.Outcome outcome = JointCheck.run(hierarchy, NATION, trees, params(), JointCheck.Options.strict());
        assertThat(outcome.firstRoundIssues()).isPositive();
        assertThat(outcome.hides()).isPositive();
        assertThat(outcome.fellBack()).isFalse();
        assertThat(outcome.inherent()).isEmpty();
        LinearAudit.Report after = table.analyze(outcome.resolved(), true, false)
                .enumerate(params().disclosure(), List.of(), CAP, false);
        assertThat(after.findings()).isEmpty();
        assertSameStates(outcome.resolved().get(NATION), TreeRollup.resolve(trees.get(NATION), params()));
        JointCheck.Outcome again = JointCheck.run(hierarchy, NATION, trees, params(), JointCheck.Options.strict());
        for (String region : trees.keySet()) {
            assertSameStates(again.resolved().get(region), outcome.resolved().get(region));
        }
        // 没有退到“下级全部隐藏”：各省还有单独显示的壁厚
        int shown = 0;
        for (String province : provinces.keySet()) {
            for (NodePath path : outcome.resolved().get(province).cellPaths()) {
                shown += path.depth() == 2 && outcome.resolved().get(province).isStandalone(path) ? 1 : 0;
            }
        }
        assertThat(shown).isGreaterThanOrEqualTo(8);
    }

    @Test
    void randomTables_afterTheJointCheck_nothingBelowTheThresholdIsDerivable_andTheNationIsUntouched() {
        int tablesWithIssues = 0;
        int shownBelowNation = 0;
        for (int seed = 1; seed <= 30; seed++) {
            Scenarios.Scenario scenario = seed % 5 == 0
                    ? Scenarios.random("市", 1000 + seed, 3, 3, 1, 6, 300, 3.0)
                    : Scenarios.random("省", 1000 + seed, 6, 0, seed % 2 == 0 ? 1 : 5, 6, 100 + 10 * seed, 2.5);
            for (boolean zerosKnown : new boolean[] {true, false}) {
                JointCheck.Options options = new JointCheck.Options(zerosKnown, false, CAP, 2000, 0);
                JointCheck.Outcome outcome = JointCheck.run(scenario.hierarchy(), Scenarios.TOP, scenario.trees(),
                        params(), options);
                RegionTable table = RegionTable.of(scenario.hierarchy(), Scenarios.TOP, scenario.trees());
                Map<String, ResolvedTree> alone = JointCheck.approachA(scenario.trees(), JointCheck.productLevel(
                        scenario.hierarchy(), Scenarios.TOP, scenario.trees(), params()), params());
                LinearAudit.Analysis approachA = table.analyze(alone, zerosKnown, true);
                LinearAudit.Report report = table.analyze(outcome.resolved(), zerosKnown, false)
                        .enumerate(params().disclosure(), List.of(), CAP, false);
                for (LinearAudit.Finding finding : report.findings()) {
                    assertThat(finding.kind()).isEqualTo(LinearAudit.Kind.BELOW_THRESHOLD);
                    assertThat(approachA.isDeterminable(finding.unknowns()))
                            .as("种子 %d：剩下的只能是做法 A 本身就能算出来的", seed).isTrue();
                }
                assertSameStates(outcome.resolved().get(Scenarios.TOP), alone.get(Scenarios.TOP));
                // 单独显示的格子自己都够门槛
                for (Map.Entry<String, ResolvedTree> entry : outcome.resolved().entrySet()) {
                    for (ResolvedNode node : entry.getValue().nodes()) {
                        if (node.state().standalone()) {
                            assertThat(passes(node.source().contributions())).isTrue();
                            shownBelowNation += !node.path().isRoot() && !entry.getKey().equals(Scenarios.TOP) ? 1 : 0;
                        }
                    }
                }
                tablesWithIssues += zerosKnown && outcome.firstRoundIssues() > 0 ? 1 : 0;
            }
        }
        // 防止空转：有的表逐对追加屏蔽以后确实还有问题；联立检查以后下级地区确实还有单独显示的格子
        assertThat(tablesWithIssues).isGreaterThanOrEqualTo(3);
        assertThat(shownBelowNation).isGreaterThan(200);
    }

    @Test
    void whenTheSearchCannotFinishOrAProblemCannotBeRepaired_theTableFallsBackToApproachA() {
        // 两条退路各一张表（都是试算小表里的）：种子 7001 正常的上限下修得好，上限取 1,000 个节点时修了一格以后查不完；
        // 种子 7002 有一个问题试过的格子都没有用。两种情形都要退到做法 A：下级地区品名以下一格不剩，全国的不动
        Ledger.reset();
        Scenarios.Scenario repairable = Scenarios.random("退", 7_001L, 6, 0, 6, 6, 200, 2.5);
        JointCheck.Outcome repaired = JointCheck.run(repairable.hierarchy(), Scenarios.TOP, repairable.trees(), params(),
                JointCheck.Options.strict());
        assertThat(repaired.fellBack()).isFalse();
        assertThat(repaired.hides()).isPositive();
        assertThat(shownBelowTheProduct(repaired.resolved())).isGreaterThan(100);

        JointCheck.Outcome unfinished = JointCheck.run(repairable.hierarchy(), Scenarios.TOP, repairable.trees(),
                params(), new JointCheck.Options(true, false, 1_000, 2_000, 0));
        assertFellBackToApproachA(repairable, unfinished);

        Ledger.reset();
        Scenarios.Scenario stuck = Scenarios.random("退", 7_002L, 6, 0, 6, 6, 200, 2.5);
        JointCheck.Outcome unrepairable = JointCheck.run(stuck.hierarchy(), Scenarios.TOP, stuck.trees(), params(),
                JointCheck.Options.strict());
        assertThat(unrepairable.firstRoundIssues()).isPositive();
        assertFellBackToApproachA(stuck, unrepairable);
    }

    private static void assertFellBackToApproachA(Scenarios.Scenario scenario, JointCheck.Outcome outcome) {
        assertThat(outcome.fellBack()).isTrue();
        assertThat(shownBelowTheProduct(outcome.resolved())).isZero();
        Map<String, ResolvedTree> alone = JointCheck.approachA(scenario.trees(), JointCheck.productLevel(
                scenario.hierarchy(), Scenarios.TOP, scenario.trees(), params()), params());
        assertSameStates(outcome.resolved().get(Scenarios.TOP), alone.get(Scenarios.TOP));
        RegionTable table = RegionTable.of(scenario.hierarchy(), Scenarios.TOP, scenario.trees());
        LinearAudit.Analysis approachA = table.analyze(alone, true, true);
        LinearAudit.Report report = table.analyze(outcome.resolved(), true, false)
                .enumerate(params().disclosure(), List.of(), CAP, false);
        for (LinearAudit.Finding finding : report.findings()) {
            assertThat(finding.kind()).isEqualTo(LinearAudit.Kind.BELOW_THRESHOLD);
            assertThat(approachA.isDeterminable(finding.unknowns())).isTrue();
        }
    }

    /** 全国以外各地区品名以下单独显示的格子数。 */
    private static int shownBelowTheProduct(Map<String, ResolvedTree> resolved) {
        int shown = 0;
        for (Map.Entry<String, ResolvedTree> entry : resolved.entrySet()) {
            for (ResolvedNode node : entry.getValue().nodes()) {
                shown += node.state().standalone() && !node.path().isRoot() && !entry.getKey().equals(Scenarios.TOP)
                        ? 1 : 0;
            }
        }
        return shown;
    }

    @Test
    void onMediumTables_theTargetedSearchMissesNoneOfTheFailingSetsTheFullEnumerationFinds() throws IOException {
        // 只找不够门槛的那种搜法（大表上用的）和“全部列一遍”的搜法，在逐对追加屏蔽之后的中等大小的表上逐张比对：
        // 全部列一遍报出的不够门槛的最小的组，只找不够门槛的那种一个不漏；它多报的（不是最小的，里面包着一个更小的）
        // 也都真的能加减出来、真的不够门槛。全部列一遍查不完的表不比，记下张数
        int compared = 0;
        int extra = 0;
        int unfinished = 0;
        int tablesWithFailingSets = 0;
        for (int enterprises : new int[] {80, 160}) {
            for (int seed = 1; seed <= 30; seed++) {
                Ledger.reset();
                Scenarios.Scenario scenario = Scenarios.random("扫", 90_000L + seed, 6, 0, 6, 6, enterprises, 2.5);
                RegionTable table = RegionTable.of(scenario.hierarchy(), Scenarios.TOP, scenario.trees());
                Map<String, ResolvedTree> pairwise = PairwiseReplica.resolve(scenario.hierarchy(), scenario.trees(),
                        JointCheck.productLevel(scenario.hierarchy(), Scenarios.TOP, scenario.trees(), params()),
                        params(), Scenarios.TOP);
                for (boolean zerosKnown : new boolean[] {true, false}) {
                    LinearAudit.Analysis analysis = table.analyze(pairwise, zerosKnown, false);
                    LinearAudit.Report full = analysis.enumerate(params().disclosure(), List.of(), 3_000_000, false);
                    if (full.has(LinearAudit.Kind.NOT_FINISHED)) {
                        unfinished++;
                        continue;
                    }
                    LinearAudit.Report targeted = analysis.findFailing(params().disclosure(), List.of(), 3_000_000);
                    assertThat(targeted.has(LinearAudit.Kind.NOT_FINISHED)).isFalse();
                    Set<List<Integer>> minimal = setsOf(full);
                    Set<List<Integer>> found = setsOf(targeted);
                    assertThat(found).as("%d 家，种子 %d，知道=%s", enterprises, seed, zerosKnown).containsAll(minimal);
                    for (List<Integer> set : found) {
                        if (minimal.contains(set)) {
                            continue;
                        }
                        extra++;
                        int[] atoms = new int[set.size()];
                        List<CellContributions> data = new ArrayList<>();
                        for (int i = 0; i < atoms.length; i++) {
                            atoms[i] = set.get(i);
                            data.add(table.atomData(atoms[i]));
                        }
                        assertThat(analysis.isDeterminable(atoms)).isTrue();
                        assertThat(LinearAudit.belowThreshold(CellContributions.combine(data), params().disclosure()))
                                .isTrue();
                        assertThat(minimal).as("多报的组里面包着一个最小的").anyMatch(set::containsAll);
                    }
                    compared++;
                    tablesWithFailingSets += full.clean() ? 0 : 1;
                }
            }
        }
        Path file = Path.of("target", "jointcheck", "audit-crosscheck.txt");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "6 省 x 36 格，80 家和 160 家各 30 张，两种口径，逐对追加屏蔽之后的表\n"
                + "比对了的表数（两种搜法都查完）\t" + compared + "\n全部列一遍在 300 万节点里查不完、没有比的表数\t" + unfinished
                + "\n其中查得出不够门槛的合计的表数\t" + tablesWithFailingSets
                + "\n只找不够门槛的那种搜法多报的组数（不是最小的，都核对过是真的）\t" + extra + "\n", StandardCharsets.UTF_8);
        assertThat(extra).as("多报的确实出现过，否则上面那一段是空转").isPositive();
        assertThat(compared).isGreaterThanOrEqualTo(100);
        assertThat(tablesWithFailingSets).isGreaterThanOrEqualTo(20);
        assertThat(unfinished).isLessThanOrEqualTo(20);
    }

    private static Set<List<Integer>> setsOf(LinearAudit.Report report) {
        Set<List<Integer>> sets = new TreeSet<>(Comparator.comparing(Object::toString));
        for (LinearAudit.Finding finding : report.findings()) {
            assertThat(finding.kind()).isEqualTo(LinearAudit.Kind.BELOW_THRESHOLD);
            List<Integer> sorted = new ArrayList<>();
            for (int unknown : finding.unknowns()) {
                sorted.add(unknown);
            }
            Collections.sort(sorted);
            sets.add(sorted);
        }
        return sets;
    }

    @Test
    void approachA_whenTheAttackerKnowsWhichCellsAreEmpty_aProvinceTotalMinusANationalCellCanFallBelowTheThreshold() {
        // 做法 A：规格的数只出全国的，各省只出品名合计。规格 X 只有甲省有货（6 家），甲省的规格 Y 只有 2 家。
        // 厂家如果知道 X 只在甲省卖：甲省的品名合计 − 全国的 X = 甲省的 Y，2 家企业。
        // 只凭发布的数不知道 X 在别的省有没有，就算不出来
        Map<String, RollupNode> provinces = new LinkedHashMap<>();
        provinces.put("A", specs(some(1, 6, "50"), some(10, 2, "10"), JointFixtures.none(), JointFixtures.none()));
        provinces.put("B", specs(JointFixtures.none(), some(20, 6, "30"), some(20, 6, "40"), some(20, 6, "60")));
        provinces.put("C", specs(JointFixtures.none(), some(30, 6, "35"), some(30, 6, "45"), some(30, 6, "65")));
        Map<String, RollupNode> trees = new TreeMap<>(provinces);
        trees.put(NATION, RollupNode.combine(new ArrayList<>(provinces.values())));
        RegionHierarchy hierarchy = RegionHierarchy.of(Map.of(NATION, provinces.keySet()));
        RegionTable table = RegionTable.of(hierarchy, NATION, trees);
        Map<String, ResolvedTree> alone = new TreeMap<>();
        for (String region : trees.keySet()) {
            alone.put(region, TreeRollup.resolve(trees.get(region), params()));
        }
        assertThat(alone.get(NATION).isStandalone(NodePath.of("X"))).isTrue();
        assertThat(alone.get("A").isStandalone(NodePath.root())).isTrue();

        LinearAudit.Report known = table.analyze(alone, true, true)
                .enumerate(params().disclosure(), List.of(), CAP, false);
        int[] yOfA = table.atomsOf("A", table.leavesUnder(NodePath.of("Y")), true);
        assertThat(known.findings()).hasSize(1);
        assertThat(known.findings().get(0).unknowns()).containsExactly(yOfA);
        LinearAudit.Report unknown = table.analyze(alone, false, true)
                .enumerate(params().disclosure(), List.of(), CAP, false);
        assertThat(unknown.findings()).isEmpty();

        // 联立检查不修这一种（它不是分地区的规格明细带来的），照实报出来，也不会转个不停
        JointCheck.Outcome outcome = JointCheck.run(hierarchy, NATION, trees, params(), JointCheck.Options.strict());
        assertThat(outcome.inherent()).hasSize(1);
        assertThat(outcome.inherent().get(0).unknowns()).containsExactly(yOfA);
    }

    @Test
    void rangeOverSeveralPeriods_addsNoEquationBeyondThoseOfTheSinglePeriods() {
        int rangeEquations = 0;
        for (int seed = 1; seed <= 12; seed++) {
            List<Map<String, RollupNode>> periods = new ArrayList<>();
            Scenarios.Scenario first = null;
            for (int t = 0; t < 3; t++) {
                Scenarios.Scenario period = Scenarios.random("旬", 5000 + seed * 10L + t, 5, 0, 2, 6, 150, 2.5);
                first = first == null ? period : first;
                periods.add(period.trees());
            }
            RegionalRollup.RangeResult result = RegionalRollup.resolveRange(first.hierarchy(), periods, params());
            Map<String, RollupNode> combined = new TreeMap<>();
            for (String region : first.trees().keySet()) {
                List<RollupNode> parts = new ArrayList<>();
                for (Map<String, RollupNode> period : periods) {
                    parts.add(period.get(region));
                }
                combined.put(region, RollupNode.combine(parts));
            }
            // 各周期的等式放在一起：第 t 个周期的数据块下标加上 t × 每个周期的数据块个数
            List<CellContributions> unknowns = new ArrayList<>();
            List<int[]> equations = new ArrayList<>();
            List<RegionTable> tables = new ArrayList<>();
            int perPeriod = first.leafRegions() * first.leaves();
            for (int t = 0; t < periods.size(); t++) {
                RegionTable table = RegionTable.of(first.hierarchy(), Scenarios.TOP, periods.get(t));
                tables.add(table);
                Map<String, ResolvedTree> resolved = asMap(result.periods().get(t));
                for (String region : resolved.keySet()) {
                    assertThat(resolved.get(region).isStandalone(NodePath.root()))
                            .as("这条用例只看品名合计在每个周期都可见的情形").isTrue();
                }
                for (int atom = 0; atom < perPeriod; atom++) {
                    unknowns.add(table.atomData(atom));
                }
                for (int[] equation : table.equations(resolved, true, false)) {
                    int[] shifted = equation.clone();
                    for (int i = 0; i < shifted.length; i++) {
                        shifted[i] += t * perPeriod;
                    }
                    equations.add(shifted);
                }
            }
            LinearAudit.Analysis analysis = LinearAudit.analyze(unknowns, equations);
            RegionTable rangeTable = RegionTable.of(first.hierarchy(), Scenarios.TOP, combined);
            for (int[] equation : rangeTable.equations(asMap(result.range()), false, false)) {
                List<Integer> expanded = new ArrayList<>();
                for (int atom : equation) {
                    for (int t = 0; t < periods.size(); t++) {
                        if (!tables.get(t).atomData(atom).hasNoData()) {
                            expanded.add(t * perPeriod + atom);
                        }
                    }
                }
                if (expanded.isEmpty()) {
                    continue;
                }
                assertThat(analysis.isDeterminable(CrossTable.toArray(expanded)))
                        .as("种子 %d：范围里发布的每个数都能由各周期发布的数加出来", seed).isTrue();
                rangeEquations++;
            }
        }
        assertThat(rangeEquations).isGreaterThan(500);
    }

    private static Map<String, ResolvedTree> asMap(RegionalResult result) {
        Map<String, ResolvedTree> resolved = new TreeMap<>();
        for (String region : result.regions()) {
            resolved.put(region, result.tree(region).orElseThrow());
        }
        return resolved;
    }

    private static void assertSameStates(ResolvedTree actual, ResolvedTree expected) {
        for (ResolvedNode node : expected.nodes()) {
            assertThat(actual.node(node.path()).orElseThrow().state()).as("格子 %s", node.path())
                    .isEqualTo(node.state());
        }
    }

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

    private static RollupNode specs(CellContributions x, CellContributions y, CellContributions z,
                                    CellContributions w) {
        return RollupNode.branch("焊管", 1, List.of(RollupNode.leaf("X", 1, x), RollupNode.leaf("Y", 2, y),
                RollupNode.leaf("Z", 3, z), RollupNode.leaf("W", 4, w)));
    }
}
