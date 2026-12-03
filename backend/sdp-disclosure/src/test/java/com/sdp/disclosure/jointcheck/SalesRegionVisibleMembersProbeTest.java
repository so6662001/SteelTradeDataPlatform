package com.sdp.disclosure.jointcheck;

import static com.sdp.disclosure.jointcheck.JointFixtures.disclosure;
import static com.sdp.disclosure.jointcheck.JointFixtures.passes;
import static com.sdp.disclosure.jointcheck.JointFixtures.some;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.disclosure.CellContributions;
import com.sdp.disclosure.DisclosureKernel;
import com.sdp.disclosure.EnterpriseContribution;
import com.sdp.disclosure.rollup.GroupMember;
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
 * 探查用例：销售大区在品名一级“只能由可见的省、市组成”这一种做法下，大区的数是不是恒等于已经发布的数之和，
 * 因而不带出任何新信息（协调者 2026-12-03 14:50 UTC 要回答的）。
 *
 * <p>“不带出新信息”在这里的严格说法：大区这一格对应的那组未知数，本来就能由别的发布的数加减出来
 * （{@link LinearAudit.Analysis#isDeterminable}）。这样的等式加进等式组，能加减出来的合计一个不多。
 *
 * <p>省、全国的数先按业务方 2026-12-03 14:50 UTC 定的办法出：整张表联立检查（{@link CrossTable#repair}），从严口径。
 * 表是“省 × 品名”，一个整周期。数据都是构造的；销售大区的出数还没有开发，这是对规则的探查。
 */
@Timeout(value = 300, unit = TimeUnit.SECONDS)
class SalesRegionVisibleMembersProbeTest {

    private static final long CAP = 200_000;

    /** 大区这一格出不出数的几种判法。 */
    private enum Rule {
        /** 这一格（同一个品名、同一个周期）上每个成员都单独显示。 */
        EVERY_MEMBER_SHOWN_IN_THIS_CELL,
        /** 同上，但没有数据的成员不算（至少有一个成员单独显示）。 */
        EVERY_MEMBER_SHOWN_OR_EMPTY,
        /** “可见”读成“够门槛”：成员这一格自己满足门槛就算，不管它是不是因为陪别的格子、因为联立检查而没有单独显示。 */
        EVERY_MEMBER_PASSES_THE_THRESHOLD_ITSELF,
        /** 现在的写法：按分组整体判定（PV-23 的前半句），不看成员。 */
        GROUP_AS_A_WHOLE,
        /** 按分组整体判定，再加逐格的两两差集检查（PV-23 的后半句，后建的让先建的）。 */
        GROUP_AS_A_WHOLE_WITH_PAIRWISE_DIFFERENCE,
        /** “可见”按省的合计（不分品名）判：成员省的合计都可见，大区整体够门槛。 */
        MEMBER_TOTALS_SHOWN,
        /** “可见”按划分时判：成员在建大区的那个周期的这一格都单独显示，大区在这个周期整体够门槛。 */
        MEMBERS_SHOWN_WHEN_THE_REGION_WAS_CREATED
    }

    // ------------------------------------------------------------ 随机表

    @Test
    void randomTables_regionsMadeOfMembersShownInTheSameCell_addNothing_otherReadingsDo() throws IOException {
        StringBuilder out = new StringBuilder("数据\t判定口径\t大区这一格出不出数的判法\t表数\t出数的“大区 × 品名”格子数（每张表 3 个大区 × 4 个品名）"
                + "\t其中不能由已发布的数算出的格子数\t加进大区的数以后能算出不够门槛的合计的表数"
                + "\t出数的大区大类合计数（只对前两种判法加，每张表 3 个）\n");
        Map<String, int[]> results = new LinkedHashMap<>();
        for (boolean dense : new boolean[] {false, true}) {
            for (boolean strict : new boolean[] {true, false}) {
                Map<Rule, int[]> counts = new LinkedHashMap<>();
                for (Rule rule : Rule.values()) {
                    counts.put(rule, new int[4]);
                }
                Random random = new Random(1_450_000L + (dense ? 7 : 0));
                int tables = 0;
                int skipped = 0;
                int fellBack = 0;
                for (int t = 0; t < 300; t++) {
                    CellContributions[][] now = randomTable(random, 6, 4, dense);
                    CellContributions[][] earlier = randomTable(random, 6, 4, dense);
                    List<Set<Integer>> regions = randomRegions(random, 6, 3);
                    CrossTable.Repair base = CrossTable.repair(now, disclosure(), strict, CAP);
                    CrossTable.Repair before = CrossTable.repair(earlier, disclosure(), strict, CAP);
                    if (!base.clean()) {
                        // 只凭两个方向的合计就能算出的表（OQ-452，还没有设计怎么办）：省、全国的数自己就不干净，不在这里比
                        skipped++;
                        continue;
                    }
                    tables++;
                    fellBack += base.fellBack() ? 1 : 0;
                    LinearAudit.Analysis published = LinearAudit.analyze(base.table().unknowns(),
                            base.table().equations(strict));
                    for (Rule rule : Rule.values()) {
                        List<int[]> extra = regionEquations(base.table(), before.table(), regions, rule, strict);
                        int[] count = counts.get(rule);
                        count[0] += extra.size();
                        for (int[] equation : extra) {
                            count[1] += published.isDeterminable(equation) ? 0 : 1;
                        }
                        List<int[]> all = new ArrayList<>(base.table().equations(strict));
                        all.addAll(extra);
                        if (rule == Rule.EVERY_MEMBER_SHOWN_IN_THIS_CELL || rule == Rule.EVERY_MEMBER_SHOWN_OR_EMPTY) {
                            // 大区的大类合计（各品名加起来）同样的判法：每个成员省的合计都可见
                            List<int[]> totals = regionTotals(base.table(), regions,
                                    rule == Rule.EVERY_MEMBER_SHOWN_OR_EMPTY, strict);
                            count[3] += totals.size();
                            for (int[] equation : totals) {
                                count[1] += published.isDeterminable(equation) ? 0 : 1;
                            }
                            all.addAll(totals);
                        }
                        LinearAudit.Report report = LinearAudit.analyze(base.table().unknowns(), all)
                                .enumerate(disclosure(), List.of(), CAP, false);
                        assertThat(report.has(LinearAudit.Kind.NOT_FINISHED)).isFalse();
                        count[2] += report.clean() ? 0 : 1;
                    }
                }
                for (Rule rule : Rule.values()) {
                    int[] count = counts.get(rule);
                    String key = (dense ? "企业多一些" : "企业少") + " " + (strict ? "从严" : "只凭发布的数") + " " + rule;
                    results.put(key, count);
                    out.append(dense ? "企业多一些" : "企业少").append('\t').append(strict ? "从严" : "只凭发布的数")
                            .append('\t').append(rule).append('\t').append(tables).append('\t').append(count[0])
                            .append('\t').append(count[1]).append('\t').append(count[2]).append('\t')
                            .append(rule.ordinal() < 2 ? String.valueOf(count[3]) : "").append('\n');
                }
                out.append(dense ? "企业多一些" : "企业少").append('\t').append(strict ? "从严" : "只凭发布的数")
                        .append("\t（省、全国的数自己就查得出问题、没有比的表）\t").append(skipped).append("\t\t\t\t\n");
                out.append(dense ? "企业多一些" : "企业少").append('\t').append(strict ? "从严" : "只凭发布的数")
                        .append("\t（联立检查以后省 × 品名的格子全部不显示的表，已含在表数里）\t").append(fellBack)
                        .append("\t\t\t\t\n");
            }
        }
        Path file = Path.of("target", "jointcheck", "sales-region-visible-members.tsv");
        Files.createDirectories(file.getParent());
        Files.writeString(file, out.toString(), StandardCharsets.UTF_8);

        for (Map.Entry<String, int[]> entry : results.entrySet()) {
            String key = entry.getKey();
            int[] count = entry.getValue();
            if (key.endsWith(" " + Rule.EVERY_MEMBER_SHOWN_IN_THIS_CELL)) {
                // 两种口径下都成立：每一格都是已发布的数之和，一张表也查不出新的问题
                assertThat(count[0]).as(key).isPositive();
                assertThat(count[1]).as(key).isZero();
                assertThat(count[2]).as(key).isZero();
            }
            if (key.endsWith("从严 " + Rule.EVERY_MEMBER_SHOWN_OR_EMPTY)) {
                // 从严口径下没有数据的成员是已知的零，放不放进大区都一样
                assertThat(count[1]).as(key).isZero();
                assertThat(count[2]).as(key).isZero();
            }
        }
        // 不从严的口径下，没有数据的成员不能算“可见”：大区出了数，厂家就知道那个成员是没有数据而不是被隐藏
        assertThat(results.get("企业少 只凭发布的数 " + Rule.EVERY_MEMBER_SHOWN_OR_EMPTY)[2]).isPositive();
        // 对照：别的几种判法在同样的表上都带出了新的数，并且有表能算出不够门槛的合计
        assertThat(results.get("企业少 从严 " + Rule.EVERY_MEMBER_PASSES_THE_THRESHOLD_ITSELF)[2]).isPositive();
        assertThat(results.get("企业少 从严 " + Rule.GROUP_AS_A_WHOLE)[2]).isPositive();
        assertThat(results.get("企业少 从严 " + Rule.GROUP_AS_A_WHOLE_WITH_PAIRWISE_DIFFERENCE)[2]).isPositive();
        assertThat(results.get("企业少 从严 " + Rule.MEMBER_TOTALS_SHOWN)[2]).isPositive();
        assertThat(results.get("企业少 从严 " + Rule.MEMBERS_SHOWN_WHEN_THE_REGION_WAS_CREATED)[2]).isPositive();
    }

    @Test
    void randomTables_underTheRule_thePairwiseDifferenceCheckNeverFiresOnACellWhereBothRegionsArePublished() {
        // PV-23 的差集检查逐格做时：差集不够门槛 ⇒ 差集里有一个成员在这一格不单独显示 ⇒ 含它的那个大区这一格本来就不出数。
        // 所以在两个大区都出数的格子上，差集检查从来不触发；它触发的格子上，至少有一个大区按这条规则已经不出数了
        Random random = new Random(1_450_100L);
        int bothPublished = 0;
        int fires = 0;
        for (int t = 0; t < 300; t++) {
            CellContributions[][] cells = randomTable(random, 6, 4, t % 2 == 0);
            List<Set<Integer>> regions = randomRegions(random, 6, 3);
            CrossTable.Repair base = CrossTable.repair(cells, disclosure(), true, CAP);
            if (!base.clean()) {
                continue;
            }
            for (int product = 0; product < 4; product++) {
                for (int a = 0; a < regions.size(); a++) {
                    for (int b = a + 1; b < regions.size(); b++) {
                        boolean one = publishes(base.table(), null, regions.get(a), product,
                                Rule.EVERY_MEMBER_SHOWN_OR_EMPTY);
                        boolean other = publishes(base.table(), null, regions.get(b), product,
                                Rule.EVERY_MEMBER_SHOWN_OR_EMPTY);
                        boolean differenceIsFine = differenceIsFine(base.table(), regions.get(a), regions.get(b),
                                product);
                        if (one && other) {
                            bothPublished++;
                            assertThat(differenceIsFine).isTrue();
                        }
                        if (!differenceIsFine) {
                            fires++;
                            assertThat(one && other).isFalse();
                        }
                    }
                }
            }
        }
        assertThat(bothPublished).isPositive();
        assertThat(fires).isPositive();
    }

    // ------------------------------------------------------------ 构造的最小例子

    @Test
    void visibleMeansThisCell_aProvinceWhoseTotalIsShownButWhoseCellIsHidden_isRevealedByTheRegion() {
        // “可见”如果按省的合计判：H 省的合计可见（三个品名合起来 15 家），但（H，品名 1）只有 3 家，不单独显示。
        // 大区 G = {H, V}：两个省的合计都可见，G 在品名 1 上整体 9 家。G −（V，品名 1）=（H，品名 1）。
        CellContributions[][] cells = {
            {some(1, 3, "10"), some(10, 6, "40"), some(20, 6, "45")},
            {some(30, 6, "50"), some(40, 6, "60"), some(50, 6, "70")},
            {some(60, 6, "80"), some(70, 6, "85"), some(80, 6, "95")},
            {some(90, 6, "100"), some(100, 6, "110"), some(110, 6, "120")},
            {some(120, 6, "130"), some(130, 6, "140"), some(140, 6, "150")}};
        CrossTable.Repair base = CrossTable.repair(cells, disclosure(), true, CAP);
        assertThat(base.clean()).isTrue();
        CrossTable table = base.table();
        assertThat(table.isShown(0, 0)).isFalse();
        assertThat(table.rowTotalShown(0)).as("H 省的合计可见").isTrue();
        // 找一个在品名 1 上单独显示的省当 V
        int v = -1;
        for (int i = 1; i < 5 && v < 0; i++) {
            v = table.isShown(i, 0) ? i : -1;
        }
        assertThat(v).isPositive();
        Set<Integer> region = Set.of(0, v);
        assertThat(publishes(table, null, region, 0, Rule.MEMBER_TOTALS_SHOWN)).isTrue();
        assertThat(publishes(table, null, region, 0, Rule.EVERY_MEMBER_SHOWN_IN_THIS_CELL)).isFalse();

        LinearAudit.Analysis published = LinearAudit.analyze(table.unknowns(), table.equations(true));
        int[] regionCell = {table.unknown(0, 0), table.unknown(v, 0)};
        assertThat(published.isDeterminable(regionCell)).as("这个数不能由已发布的数算出，是新的").isFalse();
        List<int[]> all = new ArrayList<>(table.equations(true));
        all.add(regionCell);
        assertThat(LinearAudit.analyze(table.unknowns(), all).enumerate(disclosure(), List.of(), CAP, false)
                .findings()).anySatisfy(finding -> {
                    assertThat(finding.kind()).isEqualTo(LinearAudit.Kind.BELOW_THRESHOLD);
                    assertThat(finding.unknowns()).containsExactly(table.unknown(0, 0));
                });
    }

    @Test
    void visibleJudgedWhenTheRegionWasCreated_aMemberHiddenInALaterPeriod_isRevealedByTheRegion() {
        // 一个品名。建大区的那个周期：H 省 6 家，单独显示。后来的一个周期：H 省只剩 3 家，不单独显示。
        // 大区 G = {H, V} 建的时候两个成员都可见。成员资格按划分时判，G 在后来的周期照出：G − V = H。
        Map<String, CellContributions> whenCreated = line(some(1, 6, "10"));
        Map<String, CellContributions> later = line(some(1, 3, "10"));
        Set<String> shownWhenCreated = shown(whenCreated);
        Set<String> shownLater = shown(later);
        assertThat(shownWhenCreated).contains("H", "V");
        assertThat(shownLater).contains("V").doesNotContain("H");

        List<String> names = new ArrayList<>(later.keySet());
        List<int[]> equations = lineEquations(names, shownLater);
        LinearAudit.Analysis published = LinearAudit.analyze(new ArrayList<>(later.values()), equations);
        assertThat(published.enumerate(disclosure(), List.of(), CAP, false).clean()).isTrue();
        int[] region = {names.indexOf("H"), names.indexOf("V")};
        assertThat(published.isDeterminable(region)).isFalse();
        equations.add(region);
        assertThat(LinearAudit.analyze(new ArrayList<>(later.values()), equations)
                .enumerate(disclosure(), List.of(), CAP, false).findings()).anySatisfy(finding -> {
                    assertThat(finding.kind()).isEqualTo(LinearAudit.Kind.BELOW_THRESHOLD);
                    assertThat(finding.unknowns()).containsExactly(names.indexOf("H"));
                });
        // 按出数时、按这一格判：H 在后来的周期不可见，G 在这个周期不出数，没有这条等式
    }

    @Test
    void provincesAndCitiesMixed_whatCountsIsWhetherTheRegionIsASumOfPublishedNumbers() {
        // 一个品名、一个周期。A 省三个市 a1（3 家，不够门槛）、a2、a3；B 省三个市 b1、b2、b3；C 省。
        // A 省的各市这条线上：a1 和最小的可见市 a2 合并成“其他（合并披露）”，单独显示的只有 a3。别的都单独显示。
        List<CellContributions> unknowns = List.of(some(1, 3, "10"), some(10, 6, "20"), some(20, 6, "50"),
                some(30, 6, "30"), some(40, 6, "40"), some(50, 6, "60"), some(60, 6, "70"));
        List<GroupMember> citiesOfA = List.of(new GroupMember("a1", 0, unknowns.get(0)),
                new GroupMember("a2", 1, unknowns.get(1)), new GroupMember("a3", 2, unknowns.get(2)));
        assertThat(SiblingGroup.resolveSupplementary(citiesOfA, null, Set.of(), disclosure()).standalone())
                .containsExactly("a3");
        List<int[]> equations = new ArrayList<>(List.of(new int[] {0, 1, 2, 3, 4, 5, 6}, new int[] {0, 1, 2},
                new int[] {3, 4, 5}, new int[] {6}, new int[] {2}, new int[] {3}, new int[] {4}, new int[] {5}));
        LinearAudit.Analysis published = LinearAudit.analyze(unknowns, equations);
        assertThat(published.enumerate(disclosure(), List.of(), CAP, false).clean()).isTrue();

        // 整省加别省的一个市，成员都单独显示：是已发布的数之和
        assertThat(published.isDeterminable(new int[] {0, 1, 2, 3})).isTrue();
        // 两个市，都单独显示：同上
        assertThat(published.isDeterminable(new int[] {2, 3})).isTrue();
        // 把 A 省的三个市一个一个列出来：a1、a2 不单独显示，但这个大区就是 A 省，A 省的数已经发布
        assertThat(published.isDeterminable(new int[] {0, 1, 2})).isTrue();
        // 省和它下面的市都列了（A 和 a1）：大区的范围就是 A 省，同上；把两个成员的数直接相加会把 a1 算两遍
        // a1 + a2：正好是页面上那一行“其他（合并披露）”
        assertThat(published.isDeterminable(new int[] {0, 1})).isTrue();

        // 含一个不单独显示的市：不是已发布的数之和。照分组整体判定出了数，就能算出 a1
        for (int[] region : new int[][] {{0, 3}, {1, 3}}) {
            assertThat(published.isDeterminable(region)).isFalse();
            assertThat(passes(CellContributions.combine(List.of(unknowns.get(region[0]), unknowns.get(region[1])))))
                    .as("大区整体够门槛").isTrue();
            List<int[]> all = new ArrayList<>(equations);
            all.add(region);
            // {1, 3} 里的 a2 自己够门槛，是陪同隐藏的；大区 − b1 = a2，A 省 − a3 − a2 = a1
            assertThat(LinearAudit.analyze(unknowns, all).enumerate(disclosure(), List.of(), CAP, false)
                    .findings()).anySatisfy(finding -> {
                        assertThat(finding.kind()).isEqualTo(LinearAudit.Kind.BELOW_THRESHOLD);
                        assertThat(finding.unknowns()).containsExactly(0);
                    });
        }
    }

    @Test
    void threeOverlappingRegionsThatPassThePairwiseDifferenceCheck_underTheRuleNoneIsPublished() {
        // OQ-347 那组“两两过得了差集检查、三个一起加减出 3 家企业”的大区：每个都含不单独显示的省，按这条规则都不出数
        Map<String, CellContributions> ten = new LinkedHashMap<>();
        ten.put("P1", some(1, 3, "10"));
        ten.put("P7", some(1, 3, "10"));
        ten.put("P2", some(10, 3, "10"));
        ten.put("P3", some(20, 3, "10"));
        ten.put("P4", some(30, 3, "10"));
        ten.put("P5", some(40, 3, "10"));
        ten.put("V", some(100, 6, "100"));
        ten.put("W", some(110, 6, "120"));
        ten.put("X", some(120, 6, "140"));
        ten.put("Y", some(130, 6, "160"));
        Set<String> shown = shown(ten);
        assertThat(shown).containsExactlyInAnyOrder("V", "W", "X", "Y");
        for (Set<String> region : List.of(Set.of("P1", "P7", "P2", "P3", "V"), Set.of("P1", "P7", "P4", "P5", "W"),
                Set.of("P2", "P3", "P4", "P5"))) {
            assertThat(shown.containsAll(region)).isFalse();
        }
        // 只由 V、W、X、Y 组成的大区随便怎么重叠、怎么改，都是已发布的数之和
        List<String> names = new ArrayList<>(ten.keySet());
        LinearAudit.Analysis published = LinearAudit.analyze(new ArrayList<>(ten.values()),
                lineEquations(names, shown));
        for (Set<String> region : List.of(Set.of("V", "W"), Set.of("V", "W", "X"), Set.of("W", "X", "Y"),
                Set.of("V", "Y"))) {
            assertThat(published.isDeterminable(region.stream().mapToInt(names::indexOf).sorted().toArray()))
                    .isTrue();
        }
    }

    @Test
    void theContributorBandOfARegion_isNotAFunctionOfThePublishedNumbersOfItsMembers() {
        // 例外：贡献企业数区间（UP-51）。两种情形里 A 省、B 省这一格发布的数完全一样（各 60 吨，企业数都在 5–9 这一档），
        // 大区 A + B 的吨位也一样（120 吨）；但企业数一种是 6 家（同样的 6 家企业在两个省都有货），一种是 12 家。
        // 区间表是 5、10、20、50：前一种显示 5–9，后一种显示 10–19。大区的企业数区间多说了“两个省的企业重不重叠”
        CellContributions a = some(1, 6, "10");
        CellContributions sameEnterprises = some(1, 6, "10");
        CellContributions otherEnterprises = some(7, 6, "10");
        assertThat(count(sameEnterprises)).isEqualTo(count(otherEnterprises)).isEqualTo(6);
        assertThat(JointFixtures.total(sameEnterprises)).isEqualByComparingTo(JointFixtures.total(otherEnterprises));
        CellContributions overlapping = CellContributions.combine(List.of(a, sameEnterprises));
        CellContributions disjoint = CellContributions.combine(List.of(a, otherEnterprises));
        assertThat(JointFixtures.total(overlapping)).isEqualByComparingTo(JointFixtures.total(disjoint));
        assertThat(count(overlapping)).isEqualTo(6);
        assertThat(count(disjoint)).isEqualTo(12);
        assertThat(disclosure().contributorBands()).contains(10);
    }

    // ------------------------------------------------------------ 辅助

    private static int count(CellContributions cell) {
        return DisclosureKernel.aggregate(cell).contributorCount();
    }

    /** 按一种判法，各个大区在各个品名上出数的格子（每个是一组未知数的下标）。从严口径下没有数据的格子不算未知数。 */
    private static List<int[]> regionEquations(CrossTable table, CrossTable earlier, List<Set<Integer>> regions,
                                               Rule rule, boolean strict) {
        List<int[]> equations = new ArrayList<>();
        for (int product = 0; product < 4; product++) {
            List<Set<Integer>> admitted = new ArrayList<>();
            for (Set<Integer> region : regions) {
                if (!publishes(table, earlier, region, product, rule)) {
                    continue;
                }
                if (rule == Rule.GROUP_AS_A_WHOLE_WITH_PAIRWISE_DIFFERENCE) {
                    boolean blocked = false;
                    for (Set<Integer> before : admitted) {
                        blocked |= !differenceIsFine(table, before, region, product);
                    }
                    if (blocked) {
                        continue;
                    }
                }
                admitted.add(region);
                List<Integer> own = new ArrayList<>();
                for (int province : new TreeSet<>(region)) {
                    if (!strict || !table.cell(province, product).hasNoData()) {
                        own.add(table.unknown(province, product));
                    }
                }
                if (!own.isEmpty()) {
                    equations.add(CrossTable.toArray(own));
                }
            }
        }
        return equations;
    }

    /** 大区的大类合计：每个成员省的合计都可见（allowEmpty 时整行没有数据的省不算），就出。 */
    private static List<int[]> regionTotals(CrossTable table, List<Set<Integer>> regions, boolean allowEmpty,
                                            boolean strict) {
        List<int[]> equations = new ArrayList<>();
        for (Set<Integer> region : regions) {
            boolean every = true;
            boolean any = false;
            List<Integer> own = new ArrayList<>();
            for (int province : new TreeSet<>(region)) {
                boolean shown = table.rowTotalShown(province);
                every &= shown || (allowEmpty && table.rowTotal(province).hasNoData());
                any |= shown;
                for (int product = 0; product < 4; product++) {
                    if (!strict || !table.cell(province, product).hasNoData()) {
                        own.add(table.unknown(province, product));
                    }
                }
            }
            if (every && any && !own.isEmpty()) {
                equations.add(CrossTable.toArray(own));
            }
        }
        return equations;
    }

    private static boolean publishes(CrossTable table, CrossTable earlier, Set<Integer> region, int product,
                                     Rule rule) {
        List<CellContributions> members = new ArrayList<>();
        boolean everyShown = true;
        boolean everyShownOrEmpty = true;
        boolean anyShown = false;
        boolean everyTotalShown = true;
        boolean everyShownEarlier = true;
        boolean everyPasses = true;
        for (int province : region) {
            everyPasses &= passes(table.cell(province, product));
            members.add(table.cell(province, product));
            everyShown &= table.isShown(province, product);
            everyShownOrEmpty &= table.isShown(province, product) || table.cell(province, product).hasNoData();
            anyShown |= table.isShown(province, product);
            everyTotalShown &= table.rowTotalShown(province);
            everyShownEarlier &= earlier == null || earlier.isShown(province, product);
        }
        boolean wholePasses = passes(JointFixtures.sum(members));
        return switch (rule) {
            case EVERY_MEMBER_SHOWN_IN_THIS_CELL -> everyShown;
            case EVERY_MEMBER_SHOWN_OR_EMPTY -> everyShownOrEmpty && anyShown;
            case EVERY_MEMBER_PASSES_THE_THRESHOLD_ITSELF -> everyPasses;
            case GROUP_AS_A_WHOLE, GROUP_AS_A_WHOLE_WITH_PAIRWISE_DIFFERENCE -> wholePasses;
            case MEMBER_TOTALS_SHOWN -> everyTotalShown && wholePasses;
            case MEMBERS_SHOWN_WHEN_THE_REGION_WAS_CREATED -> everyShownEarlier && wholePasses;
        };
    }

    /** PV-23 的差集检查在这一格上：两边各自多出来的成员合起来，要么没有数据，要么够门槛。 */
    private static boolean differenceIsFine(CrossTable table, Set<Integer> one, Set<Integer> other, int product) {
        return oneSideIsFine(table, one, other, product) && oneSideIsFine(table, other, one, product);
    }

    private static boolean oneSideIsFine(CrossTable table, Set<Integer> one, Set<Integer> other, int product) {
        List<CellContributions> difference = new ArrayList<>();
        for (int province : one) {
            if (!other.contains(province)) {
                difference.add(table.cell(province, product));
            }
        }
        return difference.isEmpty()
                || !LinearAudit.belowThreshold(CellContributions.combine(difference), disclosure());
    }

    private static CellContributions[][] randomTable(Random random, int rows, int cols, boolean dense) {
        CellContributions[][] cells = new CellContributions[rows][cols];
        for (int i = 0; i < rows; i++) {
            for (int j = 0; j < cols; j++) {
                cells[i][j] = randomCell(random, dense);
            }
        }
        return cells;
    }

    /**
     * 随机的一个格子。企业少：两成没有数据，其余是 1 到 9 家（从 14 家里取），和 {@code ProductLevelProbeTest} 一样。
     * 企业多一些：一成没有数据，其余是 3 到 12 家（从 20 家里取）。每家 1 到 200。
     */
    private static CellContributions randomCell(Random random, boolean dense) {
        if (random.nextInt(dense ? 10 : 5) == 0) {
            return JointFixtures.none();
        }
        int count = dense ? 3 + random.nextInt(10) : 1 + random.nextInt(9);
        Set<Integer> ids = new TreeSet<>();
        while (ids.size() < count) {
            ids.add(1 + random.nextInt(dense ? 20 : 14));
        }
        List<EnterpriseContribution> rows = new ArrayList<>();
        for (int id : ids) {
            rows.add(new EnterpriseContribution(id, new BigDecimal(1 + random.nextInt(200))));
        }
        return Ledger.sales(rows);
    }

    /** count 个大区，每个随机取 2 到 4 个省，可以重叠。 */
    private static List<Set<Integer>> randomRegions(Random random, int provinces, int count) {
        List<Set<Integer>> regions = new ArrayList<>();
        while (regions.size() < count) {
            Set<Integer> region = new TreeSet<>();
            int size = 2 + random.nextInt(3);
            while (region.size() < size) {
                region.add(random.nextInt(provinces));
            }
            if (!regions.contains(region)) {
                regions.add(region);
            }
        }
        return regions;
    }

    /** 一个品名上五个省的一条线；H 省的数由调用方给。 */
    private static Map<String, CellContributions> line(CellContributions h) {
        Map<String, CellContributions> provinces = new LinkedHashMap<>();
        provinces.put("H", h);
        provinces.put("C", some(10, 6, "10"));
        provinces.put("V", some(20, 6, "20"));
        provinces.put("W", some(30, 6, "50"));
        provinces.put("Z", some(40, 6, "90"));
        return provinces;
    }

    /** 全国下面各省这条线照第 9 步做以后，单独显示的省。 */
    private static Set<String> shown(Map<String, CellContributions> provinces) {
        List<GroupMember> members = new ArrayList<>();
        int at = 0;
        for (Map.Entry<String, CellContributions> entry : provinces.entrySet()) {
            members.add(new GroupMember(entry.getKey(), at++, entry.getValue()));
        }
        assertThat(passes(CellContributions.combine(provinces.values()))).isTrue();
        return new HashSet<>(SiblingGroup.resolveSupplementary(members, null, Set.of(), disclosure()).standalone());
    }

    private static List<int[]> lineEquations(List<String> names, Set<String> shown) {
        List<int[]> equations = new ArrayList<>();
        int[] all = new int[names.size()];
        for (int i = 0; i < names.size(); i++) {
            all[i] = i;
            if (shown.contains(names.get(i))) {
                equations.add(new int[] {i});
            }
        }
        equations.add(all);
        return equations;
    }
}
