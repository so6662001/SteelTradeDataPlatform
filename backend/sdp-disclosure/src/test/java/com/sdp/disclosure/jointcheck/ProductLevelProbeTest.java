package com.sdp.disclosure.jointcheck;

import static com.sdp.disclosure.jointcheck.JointFixtures.disclosure;
import static com.sdp.disclosure.jointcheck.JointFixtures.passes;
import static com.sdp.disclosure.jointcheck.JointFixtures.some;
import static com.sdp.disclosure.jointcheck.JointFixtures.total;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.disclosure.CellContributions;
import com.sdp.disclosure.EnterpriseContribution;
import com.sdp.disclosure.Measure;
import com.sdp.disclosure.rollup.GroupMember;
import com.sdp.disclosure.rollup.GroupOutcome;
import com.sdp.disclosure.rollup.SiblingGroup;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * 探查用例，回答 OQ-303、OQ-320 第（1）问、OQ-347：品名这一级（现在已经确认可以分省、分市、分销售大区出数的一级）
 * 把发布的数放在一起加减，能不能得到不够门槛的数。
 *
 * <p>这里的每一条“能算出来”都是照 PRD 现在写的规则（第 7 步逐格判定、第 9 步逐条线补充屏蔽、PV-23）出数以后的结果，
 * 记的是规则挡不住的减法，不是想要的结果。数据都是构造的。品名一级的出数路径（T-M4-07）还没有开发，
 * 所以这里是对规则的探查，不是对已上线功能的测试。
 */
@Timeout(value = 300, unit = TimeUnit.SECONDS)
class ProductLevelProbeTest {

    private static final long CAP = 200_000;

    // ------------------------------------------------------------ OQ-303：省 × 品名

    @Test
    void oq303_perView_companionShownInTheOtherDirection_revealsTheProtectedCell() {
        // 3 个省 × 3 个品名。只有（省 1，品名 1）不够门槛（3 家）。
        // 按行看：省 1 这一行把它和最小的可见格子（省 1，品名 2）合并成“其他”。
        // 按列看：品名 2 这一列没有不够门槛的格子，（省 1，品名 2）照常单独显示。
        // 两种看法的数放在一起：省 1 的合计 − （省 1，品名 2）− （省 1，品名 3）就是被保护的格子
        CellContributions[][] cells = {
            {some(1, 3, "10"), some(10, 6, "20"), some(20, 6, "90")},
            {some(30, 6, "50"), some(40, 6, "60"), some(50, 6, "70")},
            {some(60, 6, "80"), some(70, 6, "85"), some(80, 6, "95")}};
        CrossTable table = CrossTable.resolve(cells, disclosure(), CrossTable.Mode.PER_VIEW);
        assertThat(table.isShown(0, 0)).isFalse();
        assertThat(table.isShown(0, 1)).as("陪同的格子在按列看时单独显示").isTrue();
        assertThat(table.rowTotalShown(0)).isTrue();

        BigDecimal derived = total(table.rowTotal(0)).subtract(total(cells[0][1])).subtract(total(cells[0][2]));
        assertThat(derived).isEqualByComparingTo(total(cells[0][0])).isEqualByComparingTo("30");
        assertThat(passes(cells[0][0])).isFalse();

        LinearAudit.Report report = table.audit(CAP, true);
        assertThat(report.findings()).anySatisfy(finding -> {
            assertThat(finding.kind()).isEqualTo(LinearAudit.Kind.BELOW_THRESHOLD);
            assertThat(finding.unknowns()).containsExactly(table.unknown(0, 0));
        });
    }

    @Test
    void oq303_consistent_sixHiddenCellsInARing_revealASumOfTwoBelowTheThreshold() {
        // 3 个省 × 3 个品名，6 个格子各 3 家企业，都不够门槛，排成一圈：每一行、每一列正好有两个，
        // 这两个合起来是 6 家不同的企业，够门槛，所以第 9 步在每一条线上都不用再拉可见的格子。
        // （省 1，品名 1）和（省 3，品名 2）是同样的 3 家企业（1、2、3 号）。
        //            品名 1        品名 2        品名 3
        //   省 1    1-3 号 ×      可见          4-6 号 ×
        //   省 2    4-6 号 ×      7-9 号 ×      可见
        //   省 3    可见          1-3 号 ×      7-9 号 ×
        CellContributions[][] cells = ring();
        CrossTable table = CrossTable.resolve(cells, disclosure(), CrossTable.Mode.CONSISTENT);
        int[][] hidden = {{0, 0}, {0, 2}, {1, 0}, {1, 1}, {2, 1}, {2, 2}};
        for (int[] cell : hidden) {
            assertThat(table.isShown(cell[0], cell[1])).isFalse();
        }
        // 逐条线的要求都满足：三个大格子都还单独显示，每条线上被隐藏的两个合起来够门槛
        assertThat(table.shownCount()).isEqualTo(3);
        for (int i = 0; i < 3; i++) {
            assertThat(table.rowTotalShown(i)).isTrue();
            assertThat(table.colTotalShown(i)).isTrue();
        }
        assertThat(passes(CellContributions.combine(List.of(cells[0][0], cells[0][2])))).isTrue();
        assertThat(passes(CellContributions.combine(List.of(cells[2][1], cells[2][2])))).isTrue();
        assertThat(passes(CellContributions.combine(List.of(cells[0][2], cells[2][2])))).isTrue();

        // 只用发布的数：（省 1 合计 − 省 1 可见的）+（省 3 合计 − 省 3 可见的）−（品名 3 全国合计 − 品名 3 可见的）
        BigDecimal derived = total(table.rowTotal(0)).subtract(total(cells[0][1]))
                .add(total(table.rowTotal(2))).subtract(total(cells[2][0]))
                .subtract(total(table.colTotal(2)).subtract(total(cells[1][2])));
        CellContributions two = CellContributions.combine(List.of(cells[0][0], cells[2][1]));
        assertThat(derived).isEqualByComparingTo(total(two)).isEqualByComparingTo("60");
        assertThat(passes(two)).as("（省 1，品名 1）+（省 3，品名 2）只有 3 家企业").isFalse();

        LinearAudit.Report report = table.audit(CAP, true);
        assertThat(report.findings()).anySatisfy(finding -> {
            assertThat(finding.kind()).isEqualTo(LinearAudit.Kind.BELOW_THRESHOLD);
            assertThat(finding.unknowns()).containsExactly(table.unknown(0, 0), table.unknown(2, 1));
        });
    }

    @Test
    void oq303_consistent_hiddenCellsFormingAFullBlock_giveNothingBeyondTheLines() {
        // 对照：被隐藏的格子正好是“两个省 × 两个品名”的一整块时，能加减出来的只有各条线上的合计，都够门槛
        CellContributions[][] cells = {
            {some(1, 3, "10"), some(4, 3, "10"), some(100, 6, "90")},
            {some(7, 3, "10"), some(10, 3, "10"), some(110, 6, "70")},
            {some(120, 6, "80"), some(130, 6, "85"), some(140, 6, "95")}};
        CrossTable table = CrossTable.resolve(cells, disclosure(), CrossTable.Mode.CONSISTENT);
        assertThat(table.shownCount()).isEqualTo(5);
        assertThat(table.audit(CAP, true).clean()).isTrue();
    }

    @Test
    void oq303_oq320_randomSmallTables_countHowOftenTheLineRulesLeaveADerivableSum() throws IOException {
        // 小规模随机枚举：品名、客户类型、流向地这类有三个以上成员的维度，和品牌（只有“本厂”“其他品牌”两个成员）
        int[][] shapes = {{3, 3}, {4, 4}, {6, 5}, {4, 2}, {8, 2}};
        StringBuilder out = new StringBuilder("行数\t列数\t第 9 步的读法\t厂家知不知道哪些格子没有数据\t表数"
                + "\t能算出不够门槛的合计的表数\t没查完的表数\n");
        StringBuilder examples = new StringBuilder("每种形状、每种读法下第一张能算出不够门槛的合计的表（构造的随机数据）\n");
        Map<String, Integer> leaks = new LinkedHashMap<>();
        for (int[] shape : shapes) {
            for (CrossTable.Mode mode : CrossTable.Mode.values()) {
                for (boolean zerosKnown : new boolean[] {true, false}) {
                    Random random = new Random(303_000L + shape[0] * 10L + shape[1]);
                    int tables = 2000;
                    int leaking = 0;
                    int unfinished = 0;
                    for (int t = 0; t < tables; t++) {
                        CellContributions[][] cells = new CellContributions[shape[0]][shape[1]];
                        for (int i = 0; i < shape[0]; i++) {
                            for (int j = 0; j < shape[1]; j++) {
                                cells[i][j] = randomCell(random);
                            }
                        }
                        CrossTable table = CrossTable.resolve(cells, disclosure(), mode);
                        LinearAudit.Report report = table.audit(CAP, zerosKnown);
                        if (leaking == 0 && report.has(LinearAudit.Kind.BELOW_THRESHOLD)) {
                            examples.append('\n').append(shape[0]).append(" 行 × ").append(shape[1]).append(" 列，")
                                    .append(mode).append(zerosKnown ? "，知道哪些格子没有数据" : "，只凭发布的数")
                                    .append("，第 ").append(t).append(" 张\n").append(table.describe(report));
                        }
                        leaking += report.has(LinearAudit.Kind.BELOW_THRESHOLD) ? 1 : 0;
                        unfinished += report.has(LinearAudit.Kind.NOT_FINISHED) ? 1 : 0;
                    }
                    String known = zerosKnown ? "知道" : "不知道";
                    leaks.put(shape[0] + "x" + shape[1] + " " + mode + " " + known, leaking);
                    out.append(shape[0]).append('\t').append(shape[1]).append('\t').append(mode).append('\t')
                            .append(known).append('\t').append(tables).append('\t').append(leaking).append('\t')
                            .append(unfinished).append('\n');
                    assertThat(unfinished).isZero();
                }
            }
        }
        Path file = Path.of("target", "jointcheck", "product-level-enumeration.tsv");
        Files.createDirectories(file.getParent());
        Files.writeString(file, out.toString(), StandardCharsets.UTF_8);
        Files.writeString(file.resolveSibling("product-level-first-leaks.txt"), examples.toString(),
                StandardCharsets.UTF_8);
        // 三个以上成员的维度：两种读法都有表能算出不够门槛的合计
        assertThat(leaks.get("3x3 PER_VIEW 不知道")).isPositive();
        assertThat(leaks.get("4x4 CONSISTENT 知道")).isPositive();
        assertThat(leaks.get("6x5 CONSISTENT 知道")).isPositive();
    }

    /** 随机的一个格子：两成没有数据，其余是 1 到 9 家企业（从 14 家里取），每家 1 到 200。 */
    private static CellContributions randomCell(Random random) {
        if (random.nextInt(5) == 0) {
            return JointFixtures.none();
        }
        int count = 1 + random.nextInt(9);
        Set<Integer> ids = new TreeSet<>();
        while (ids.size() < count) {
            ids.add(1 + random.nextInt(14));
        }
        List<EnterpriseContribution> rows = new ArrayList<>();
        for (int id : ids) {
            rows.add(new EnterpriseContribution(id, new BigDecimal(1 + random.nextInt(200))));
        }
        return CellContributions.of(Measure.salesTonnage(), rows);
    }

    private static CellContributions[][] ring() {
        return new CellContributions[][] {
            {some(1, 3, "10"), some(100, 6, "200"), some(4, 3, "10")},
            {some(4, 3, "10"), some(7, 3, "10"), some(110, 6, "300")},
            {some(120, 6, "400"), some(1, 3, "10"), some(7, 3, "10")}};
    }

    // ------------------------------------------------------------ OQ-347：销售大区，品名一级

    @Test
    void oq347_salesRegionMinusItsVisibleProvince_revealsTheHiddenProvince_andPv23DoesNotApply() {
        // 一个品名、一个周期。H 省 3 家企业，不够门槛；全国这条线上它和最小的可见省 C 合并成“其他”。
        // 厂家只划了一个大区 G = {H, V}，V 省可见。G 的合计 9 家，够门槛，按分组整体判定是可见的。
        // G − V 就是 H。PV-23 的差集检查说的是“两个自定义分组”，这里只有一个分组，没有可查的
        Map<String, CellContributions> provinces = provinces();
        Regions regions = Regions.resolve(provinces, Map.of("G", Set.of("H", "V")));
        assertThat(regions.shownProvinces).doesNotContain("H", "C").contains("V");
        assertThat(regions.shownGroups).containsExactly("G");

        BigDecimal derived = total(regions.groupTotal("G")).subtract(total(provinces.get("V")));
        assertThat(derived).isEqualByComparingTo(total(provinces.get("H"))).isEqualByComparingTo("30");
        assertThat(passes(provinces.get("H"))).isFalse();
        assertThat(regions.audit().findings()).anySatisfy(finding -> {
            assertThat(finding.kind()).isEqualTo(LinearAudit.Kind.BELOW_THRESHOLD);
            assertThat(finding.unknowns()).containsExactly(regions.unknown("H"));
        });
    }

    @Test
    void oq347_twoRegionsDifferingByOneProvince_areBlockedOnlyWhenPv23IsCheckedOnEveryCell() {
        // G1 = {V, W}，G2 = {V, W, H}：G2 − G1 = H。同一个大区改划分前后（改之前 G1、改之后 G2）是同一道减法
        Map<String, CellContributions> provinces = provinces();
        Map<String, Set<String>> groups = new LinkedHashMap<>();
        groups.put("G1", Set.of("V", "W"));
        groups.put("G2", Set.of("V", "W", "H"));
        Regions regions = Regions.resolve(provinces, groups);
        BigDecimal derived = total(regions.groupTotal("G2")).subtract(total(regions.groupTotal("G1")));
        assertThat(derived).isEqualByComparingTo("30");
        assertThat(regions.audit().has(LinearAudit.Kind.BELOW_THRESHOLD)).isTrue();

        // 读法一：差集在“这个品名、这个周期、这个度量”的格子上查 —— 挡得住，G2 不可用
        assertThat(Regions.pv23OnCell(provinces, groups.get("G1"), groups.get("G2"))).isFalse();
        // 读法二：差集只在建分组的时候按地区整体查一次（这里用 H 省全部品名的合计，12 家企业）—— 挡不住
        CellContributions wholeOfH = CellContributions.combine(List.of(provinces.get("H"), some(500, 9, "100")));
        assertThat(passes(wholeOfH)).as("H 省全部品名合起来够门槛").isTrue();
        // 读法三：逐格查，但只在建分组的那个周期查 —— 下一个周期 H 省这个品名只剩 3 家时挡不住
        Map<String, CellContributions> earlier = new LinkedHashMap<>(provinces);
        earlier.put("H", some(1, 6, "10"));
        assertThat(Regions.pv23OnCell(earlier, groups.get("G1"), groups.get("G2"))).as("建分组的那个周期够门槛").isTrue();
    }

    @Test
    void oq347_threeRegions_passPv23PairByPair_butTogetherRevealASumBelowTheThreshold() {
        // P1、P7 两个省是同样 3 家企业；P2 至 P5 各 3 家不同的企业；V、W、X、Y 是可见的省。
        // G1 = {P1, P7, P2, P3, V}，G2 = {P1, P7, P4, P5, W}，G3 = {P2, P3, P4, P5}。
        // 两两之间的差集（每一边）都够门槛，PV-23 逐格查也都放行；但 (G1 + G2 − G3 − V − W) ÷ 2 = P1 + P7，只有 3 家。
        // （这个例子里“全国 − G3 − 各可见省”也得到同一个数，那是大区和省、全国放在一起的减法，PV-23 同样不管）
        Map<String, CellContributions> provinces = new LinkedHashMap<>();
        provinces.put("P1", some(1, 3, "10"));
        provinces.put("P7", some(1, 3, "10"));
        provinces.put("P2", some(10, 3, "10"));
        provinces.put("P3", some(20, 3, "10"));
        provinces.put("P4", some(30, 3, "10"));
        provinces.put("P5", some(40, 3, "10"));
        provinces.put("V", some(100, 6, "100"));
        provinces.put("W", some(110, 6, "120"));
        provinces.put("X", some(120, 6, "140"));
        provinces.put("Y", some(130, 6, "160"));
        Map<String, Set<String>> groups = new LinkedHashMap<>();
        groups.put("G1", Set.of("P1", "P7", "P2", "P3", "V"));
        groups.put("G2", Set.of("P1", "P7", "P4", "P5", "W"));
        groups.put("G3", Set.of("P2", "P3", "P4", "P5"));
        Regions regions = Regions.resolve(provinces, groups);
        assertThat(regions.shownProvinces).containsExactlyInAnyOrder("V", "W", "X", "Y");
        assertThat(regions.shownGroups).containsExactly("G1", "G2", "G3");
        for (String a : groups.keySet()) {
            for (String b : groups.keySet()) {
                if (!a.equals(b)) {
                    assertThat(Regions.pv23OnCell(provinces, groups.get(a), groups.get(b))).as(a + "、" + b).isTrue();
                }
            }
        }
        BigDecimal twice = total(regions.groupTotal("G1")).add(total(regions.groupTotal("G2")))
                .subtract(total(regions.groupTotal("G3"))).subtract(total(provinces.get("V")))
                .subtract(total(provinces.get("W")));
        CellContributions two = CellContributions.combine(List.of(provinces.get("P1"), provinces.get("P7")));
        assertThat(twice).isEqualByComparingTo(total(two).multiply(new BigDecimal(2)));
        assertThat(passes(two)).isFalse();
        assertThat(regions.audit().findings()).anySatisfy(finding -> {
            assertThat(finding.kind()).isEqualTo(LinearAudit.Kind.BELOW_THRESHOLD);
            assertThat(finding.unknowns()).containsExactly(regions.unknown("P1"), regions.unknown("P7"));
        });
    }

    @Test
    void oq347_control_regionsMadeOfVisibleProvincesOnly_revealNothing() {
        Map<String, CellContributions> provinces = provinces();
        Regions regions = Regions.resolve(provinces, Map.of("G", Set.of("V", "W")));
        assertThat(regions.audit().clean()).isTrue();
    }

    private static Map<String, CellContributions> provinces() {
        Map<String, CellContributions> provinces = new LinkedHashMap<>();
        provinces.put("H", some(1, 3, "10"));
        provinces.put("C", some(10, 6, "10"));
        provinces.put("V", some(20, 6, "20"));
        provinces.put("W", some(30, 6, "50"));
        provinces.put("Z", some(40, 6, "90"));
        return provinces;
    }

    /**
     * 品名一级、一个品名、一个整周期、一个度量下各地区发布的数：全国的合计；各省照第 9 步在“全国 → 省”这条线上
     * 做补充屏蔽以后单独显示的；每个销售大区的合计（按分组整体判定，够门槛就发布，PV-23 前半句）。
     */
    private static final class Regions {
        private final List<String> names;
        private final Map<String, CellContributions> provinces;
        private final Map<String, Set<String>> groups;
        private final Set<String> shownProvinces;
        private final List<String> shownGroups = new ArrayList<>();

        private Regions(Map<String, CellContributions> provinces, Map<String, Set<String>> groups) {
            this.provinces = provinces;
            this.groups = groups;
            this.names = new ArrayList<>(provinces.keySet());
            List<GroupMember> members = new ArrayList<>();
            for (int i = 0; i < names.size(); i++) {
                members.add(new GroupMember(names.get(i), i, provinces.get(names.get(i))));
            }
            assertThat(passes(CellContributions.combine(provinces.values()))).as("全国的合计要可见").isTrue();
            GroupOutcome outcome = SiblingGroup.resolveSupplementary(members, null, Set.of(), disclosure());
            this.shownProvinces = new HashSet<>(outcome.standalone());
            for (String group : new TreeSet<>(groups.keySet())) {
                if (passes(groupTotal(group))) {
                    shownGroups.add(group);
                }
            }
        }

        static Regions resolve(Map<String, CellContributions> provinces, Map<String, Set<String>> groups) {
            return new Regions(provinces, groups);
        }

        CellContributions groupTotal(String group) {
            return sumOf(provinces, groups.get(group));
        }

        int unknown(String province) {
            return names.indexOf(province);
        }

        LinearAudit.Report audit() {
            List<CellContributions> unknowns = new ArrayList<>();
            List<int[]> equations = new ArrayList<>();
            List<Integer> all = new ArrayList<>();
            for (int i = 0; i < names.size(); i++) {
                unknowns.add(provinces.get(names.get(i)));
                all.add(i);
                if (shownProvinces.contains(names.get(i))) {
                    equations.add(new int[] {i});
                }
            }
            equations.add(CrossTable.toArray(all));
            for (String group : shownGroups) {
                List<Integer> own = new ArrayList<>();
                for (String province : new TreeSet<>(groups.get(group))) {
                    own.add(unknown(province));
                }
                equations.add(CrossTable.toArray(own));
            }
            return LinearAudit.analyze(unknowns, equations).enumerate(disclosure(), List.of(), CAP, false);
        }

        /** PV-23 的差集检查，在这个格子上查：两边各自多出来的省合起来，要么没有数据，要么够门槛。 */
        static boolean pv23OnCell(Map<String, CellContributions> provinces, Set<String> one, Set<String> other) {
            return differenceIsSafe(provinces, one, other) && differenceIsSafe(provinces, other, one);
        }

        private static boolean differenceIsSafe(Map<String, CellContributions> provinces, Set<String> one,
                                                Set<String> other) {
            Set<String> difference = new TreeSet<>(one);
            difference.removeAll(other);
            if (difference.isEmpty()) {
                return true;
            }
            return !LinearAudit.belowThreshold(sumOf(provinces, difference), disclosure());
        }

        private static CellContributions sumOf(Map<String, CellContributions> provinces, Set<String> names) {
            List<CellContributions> cells = new ArrayList<>();
            for (String name : new TreeSet<>(names)) {
                cells.add(provinces.get(name));
            }
            return CellContributions.combine(cells);
        }
    }
}
