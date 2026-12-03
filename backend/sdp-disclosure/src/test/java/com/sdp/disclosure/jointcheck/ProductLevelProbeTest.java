package com.sdp.disclosure.jointcheck;

import static com.sdp.disclosure.jointcheck.JointFixtures.disclosure;
import static com.sdp.disclosure.jointcheck.JointFixtures.passes;
import static com.sdp.disclosure.jointcheck.JointFixtures.some;
import static com.sdp.disclosure.jointcheck.JointFixtures.total;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.disclosure.CellContributions;
import com.sdp.disclosure.EnterpriseContribution;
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
        StringBuilder repairs = new StringBuilder("行数\t列数\t厂家知不知道哪些格子没有数据\t表数\t有数据的格子合计"
                + "\t逐条线之后可见的格子合计\t再做联立检查之后可见的格子合计\t联立检查之后格子全部不显示的表数"
                + "\t只出两个方向的合计仍能算出不够门槛的合计的表数\t只出列合计(不出行合计)时能算出不够门槛的合计的表数"
                + "\t只出列合计时可见的格子合计\n");
        Map<String, Integer> oneDirection = new LinkedHashMap<>();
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
                    if (mode == CrossTable.Mode.CONSISTENT) {
                        repairLine(repairs, oneDirection, shape, zerosKnown, tables);
                    }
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
        Files.writeString(file.resolveSibling("product-level-repair.tsv"), repairs.toString(), StandardCharsets.UTF_8);
        // 只出一个方向的合计、只凭发布的数：每个隐藏的格子只在一条线上，第 9 步管得住，一张也不应该有
        for (int[] shape : shapes) {
            assertThat(oneDirection.get(shape[0] + "x" + shape[1] + " 不知道")).isZero();
        }
        // 三个以上成员的维度：两种读法都有表能算出不够门槛的合计
        // 随机数的种子是固定的，所以表数是确定的；钉住，免得模型或者审计改了而没有人发现
        assertThat(leaks).containsExactlyInAnyOrderEntriesOf(Map.ofEntries(
                Map.entry("3x3 PER_VIEW 知道", 1801),
                Map.entry("3x3 PER_VIEW 不知道", 1708),
                Map.entry("3x3 CONSISTENT 知道", 268),
                Map.entry("3x3 CONSISTENT 不知道", 96),
                Map.entry("4x4 PER_VIEW 知道", 1948),
                Map.entry("4x4 PER_VIEW 不知道", 1899),
                Map.entry("4x4 CONSISTENT 知道", 224),
                Map.entry("4x4 CONSISTENT 不知道", 69),
                Map.entry("6x5 PER_VIEW 知道", 1980),
                Map.entry("6x5 PER_VIEW 不知道", 1968),
                Map.entry("6x5 CONSISTENT 知道", 165),
                Map.entry("6x5 CONSISTENT 不知道", 17),
                Map.entry("4x2 PER_VIEW 知道", 1708),
                Map.entry("4x2 PER_VIEW 不知道", 1651),
                Map.entry("4x2 CONSISTENT 知道", 172),
                Map.entry("4x2 CONSISTENT 不知道", 0),
                Map.entry("8x2 PER_VIEW 知道", 1924),
                Map.entry("8x2 PER_VIEW 不知道", 1908),
                Map.entry("8x2 CONSISTENT 知道", 101),
                Map.entry("8x2 CONSISTENT 不知道", 0)));
    }

    /** 处处一致的读法之上：再做联立检查会多隐藏多少；只出一个方向的合计时还有没有问题。用和上面同样的随机表。 */
    private static void repairLine(StringBuilder out, Map<String, Integer> oneDirection, int[] shape,
                                   boolean zerosKnown, int tables) {
        Random random = new Random(303_000L + shape[0] * 10L + shape[1]);
        int withData = 0;
        int shownByLines = 0;
        int shownAfterJoint = 0;
        int allHidden = 0;
        int marginsStillLeak = 0;
        int columnsOnlyLeak = 0;
        int columnsOnlyShown = 0;
        for (int t = 0; t < tables; t++) {
            CellContributions[][] cells = new CellContributions[shape[0]][shape[1]];
            for (int i = 0; i < shape[0]; i++) {
                for (int j = 0; j < shape[1]; j++) {
                    cells[i][j] = randomCell(random);
                    withData += cells[i][j].hasNoData() ? 0 : 1;
                }
            }
            CrossTable.Repair repair = CrossTable.repair(cells, disclosure(), zerosKnown, CAP);
            assertThat(repair.clean() || repair.fellBack()).isTrue();
            shownByLines += repair.shownBefore();
            shownAfterJoint += repair.table().shownCount();
            allHidden += repair.fellBack() ? 1 : 0;
            marginsStillLeak += repair.clean() ? 0 : 1;
            CrossTable columnsOnly = CrossTable.resolveWithColumnTotalsOnly(cells, disclosure());
            columnsOnlyLeak += columnsOnly.audit(CAP, zerosKnown).clean() ? 0 : 1;
            columnsOnlyShown += columnsOnly.shownCount();
        }
        String known = zerosKnown ? "知道" : "不知道";
        oneDirection.put(shape[0] + "x" + shape[1] + " " + known, columnsOnlyLeak);
        out.append(shape[0]).append('\t').append(shape[1]).append('\t').append(known).append('\t').append(tables)
                .append('\t').append(withData).append('\t').append(shownByLines).append('\t').append(shownAfterJoint)
                .append('\t').append(allHidden).append('\t').append(marginsStillLeak).append('\t')
                .append(columnsOnlyLeak).append('\t').append(columnsOnlyShown).append('\n');
    }

    // ------------------------------------------------------------ 别的两个方向都出合计的表

    @Test
    void theRingNeedsTotalsInBothDirections_withColumnTotalsOnlyNothingIsDerivable() {
        // 反例一只用到“两个方向都出合计”：行、列叫什么（省 × 品名、市 × 品名、品名 × 时间……）不影响。
        // 对照：同样的数据，只出列合计、不出行合计，每个隐藏的格子就只在一条线上，查不出问题
        CellContributions[][] cells = ring();
        assertThat(CrossTable.resolve(cells, disclosure(), CrossTable.Mode.CONSISTENT).audit(CAP, true)
                .has(LinearAudit.Kind.BELOW_THRESHOLD)).isTrue();
        CrossTable columnsOnly = CrossTable.resolveWithColumnTotalsOnly(cells, disclosure());
        assertThat(columnsOnly.shownCount()).isEqualTo(3);
        assertThat(columnsOnly.audit(CAP, true).clean()).isTrue();
        assertThat(columnsOnly.audit(CAP, false).clean()).isTrue();
    }

    @Test
    void theRing_afterTheJointCheckOnTheWholeTable_nothingBelowTheThresholdIsDerivable() {
        // 把联立检查用到“地区 × 品名”这张表上：反例一查不出问题了，代价是三个原来可见的格子里又隐藏了一些
        CrossTable.Repair repair = CrossTable.repair(ring(), disclosure(), true, CAP);
        assertThat(repair.shownBefore()).isEqualTo(3);
        assertThat(repair.clean()).isTrue();
        assertThat(repair.table().audit(CAP, false).clean()).isTrue();
        assertThat(repair.table().shownCount()).isLessThan(3);
    }

    // ------------------------------------------------------------ 全国的 品名 × 时间（不涉及地区）

    @Test
    void nationwideProductByDay_queriedOneDayAtATime_theRingRevealsASumOfTwoBelowTheThreshold() {
        // 全国、一个大类下的 3 个品名 × 3 天。数据就是反例一的那一圈，行读成品名、列读成天：
        //            第 1 天       第 2 天       第 3 天
        //   品名 1  1-3 号 ×      可见          4-6 号 ×
        //   品名 2  4-6 号 ×      7-9 号 ×      可见
        //   品名 3  可见          1-3 号 ×      7-9 号 ×
        // 厂家怎么拿到两个方向的合计：一天一天分开查“按品类展开”（每次只有一个时间点，PV-86 无事可做），
        // 得到当天各品名的格子和当天大类的数；再查一次整个范围的“按品类展开”，得到各品名三天的合计。
        CellContributions[][] cells = ring();
        boolean[][] shown = new boolean[3][3];
        for (int day = 0; day < 3; day++) {
            List<GroupMember> products = new ArrayList<>();
            for (int product = 0; product < 3; product++) {
                products.add(new GroupMember("p" + product, product, cells[product][day]));
            }
            // 当天各品名这一条线照第 9 步做：被隐藏的两个合起来 6 家，不用再拉可见的
            Set<String> standalone = new HashSet<>(
                    SiblingGroup.resolveSupplementary(products, null, Set.of(), disclosure()).standalone());
            assertThat(standalone).hasSize(1);
            for (int product = 0; product < 3; product++) {
                shown[product][day] = standalone.contains("p" + product);
            }
            assertThat(passes(CellContributions.combine(List.of(cells[0][day], cells[1][day], cells[2][day]))))
                    .as("当天大类的数可见").isTrue();
        }
        for (int product = 0; product < 3; product++) {
            assertThat(passes(CellContributions.combine(List.of(cells[product]))))
                    .as("这个品名三天合计可见").isTrue();
        }

        // （品名 1 三天合计 − 第 2 天）+（品名 3 三天合计 − 第 1 天）−（第 3 天大类 − 品名 2 第 3 天）
        BigDecimal derived = total(CellContributions.combine(List.of(cells[0]))).subtract(total(cells[0][1]))
                .add(total(CellContributions.combine(List.of(cells[2])))).subtract(total(cells[2][0]))
                .subtract(total(CellContributions.combine(List.of(cells[0][2], cells[1][2], cells[2][2])))
                        .subtract(total(cells[1][2])));
        CellContributions two = CellContributions.combine(List.of(cells[0][0], cells[2][1]));
        assertThat(derived).isEqualByComparingTo(total(two)).isEqualByComparingTo("60");
        assertThat(passes(two)).as("（品名 1，第 1 天）+（品名 3，第 2 天）只有 3 家企业").isFalse();
        assertThat(published(cells, shown).findings()).anySatisfy(finding -> {
            assertThat(finding.kind()).isEqualTo(LinearAudit.Kind.BELOW_THRESHOLD);
            assertThat(finding.unknowns()).containsExactly(0, 7);
        });

        // 就算时间方向也照第 9 步补上（OQ-303 第二部分如果按“一条线一条线补”来解决），这张表一格也不变：
        // 每个品名被隐藏的两天合起来也是 6 家。所以这一圈不靠“时间方向没有补充屏蔽”
        CrossTable bothDirections = CrossTable.resolve(cells, disclosure(), CrossTable.Mode.CONSISTENT);
        for (int product = 0; product < 3; product++) {
            for (int day = 0; day < 3; day++) {
                assertThat(bothDirections.isShown(product, day)).isEqualTo(shown[product][day]);
            }
        }
    }

    @Test
    void nationwideProductByDay_inOneTimeSeriesQueryWhereAHiddenDayHidesTheWholeSeries_nothingIsDerivable() {
        // 对照：PV-86 按最严的读法（一条系列只要有一个时间点不可见，这次查询里整条系列都不显示）并且厂家只能这么查。
        // 三个品名各有两天不够门槛，三条系列都不显示；剩下的只有各品名三天的合计、各天大类的数、总计。
        // 只凭这些合计，这张表上算不出不够门槛的数。PV-86 只管一次查询之内；上一条用例是分开查。
        CellContributions[][] cells = ring();
        boolean[][] nothingShown = new boolean[3][3];
        assertThat(published(cells, nothingShown).clean()).isTrue();
    }

    @Test
    void oneProductOverTime_rangeMinusTheOtherDays_isTheHiddenDay_theEasierRouteThanTheRing() {
        // 时间方向已经登记的相减（OQ-303 第二部分，PV-24）：一个品名、全国、三天。第 2 天只有 3 家，不单独显示，
        // “只并入更长周期展示”；三天的范围可见。PRD 08 第 1.7 节写品名一级跨周期“不变”，时间方向没有补充屏蔽。
        List<CellContributions> days = List.of(some(1, 6, "50"), some(1, 3, "10"), some(7, 6, "70"));
        assertThat(passes(days.get(1))).isFalse();
        assertThat(passes(CellContributions.combine(days))).isTrue();

        // 范围 − 第 1 天 − 第 3 天 = 第 2 天。只要一个被隐藏的格子、一个方向的合计，不用排出一圈
        LinearAudit.Report asWritten = LinearAudit.analyze(days, List.of(new int[] {0}, new int[] {2},
                new int[] {0, 1, 2})).enumerate(disclosure(), List.of(), CAP, false);
        assertThat(asWritten.findings()).anySatisfy(finding -> {
            assertThat(finding.kind()).isEqualTo(LinearAudit.Kind.BELOW_THRESHOLD);
            assertThat(finding.unknowns()).containsExactly(1);
        });
        // PV-24 自己举的例子是同一回事：“第 1 至 2 天”减“第 1 天”
        LinearAudit.Report twoRanges = LinearAudit.analyze(days, List.of(new int[] {0}, new int[] {0, 1}))
                .enumerate(disclosure(), List.of(), CAP, false);
        assertThat(twoRanges.has(LinearAudit.Kind.BELOW_THRESHOLD)).isTrue();

        // 假如时间方向也照第 9 步做（把第 2 天和数值最小的可见的一天合并），这条线上就算不出来了；
        // 但上面那一圈在两个方向都做了第 9 步以后还在
        List<GroupMember> line = new ArrayList<>();
        for (int day = 0; day < 3; day++) {
            line.add(new GroupMember("d" + day, day, days.get(day)));
        }
        List<int[]> equations = new ArrayList<>();
        equations.add(new int[] {0, 1, 2});
        for (String key : SiblingGroup.resolveSupplementary(line, null, Set.of(), disclosure()).standalone()) {
            equations.add(new int[] {Integer.parseInt(key.substring(1))});
        }
        assertThat(equations).hasSize(2);
        assertThat(LinearAudit.analyze(days, equations).enumerate(disclosure(), List.of(), CAP, false).clean())
                .isTrue();
    }

    /** 发布的数是：shown 的格子、每行的合计、每列的合计、总计。未知数的下标是 行号 × 列数 + 列号。只凭发布的数。 */
    private static LinearAudit.Report published(CellContributions[][] cells, boolean[][] shown) {
        int rows = cells.length;
        int cols = cells[0].length;
        List<CellContributions> unknowns = new ArrayList<>();
        List<int[]> equations = new ArrayList<>();
        int[] everything = new int[rows * cols];
        for (int i = 0; i < rows; i++) {
            int[] row = new int[cols];
            for (int j = 0; j < cols; j++) {
                unknowns.add(cells[i][j]);
                row[j] = i * cols + j;
                everything[i * cols + j] = i * cols + j;
                if (shown[i][j]) {
                    equations.add(new int[] {i * cols + j});
                }
            }
            equations.add(row);
        }
        for (int j = 0; j < cols; j++) {
            int[] column = new int[rows];
            for (int i = 0; i < rows; i++) {
                column[i] = i * cols + j;
            }
            equations.add(column);
        }
        equations.add(everything);
        return LinearAudit.analyze(unknowns, equations).enumerate(disclosure(), List.of(), CAP, false);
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
        return Ledger.sales(rows);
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

    @Test
    void salesRegionsCheckedTogetherWithTheProvincesAndTheNation_aRegionIsPublishedOnlyIfTheWholeSetStaysClean() {
        // 可选的做法之一：大区的数和全国、各省的数放在一起查。按创建的先后一个一个加进来，加进来以后查得出问题的大区
        // 在这个品名、这个周期不出数；全国和各省的数不因为大区怎么划而变。下面三种情形是上面三条反例的数据。
        Map<String, CellContributions> provinces = provinces();
        Regions one = Regions.resolve(provinces, Map.of("G", Set.of("H", "V")));
        assertThat(one.admitOneByOne(List.of("G"))).isEmpty();
        assertThat(one.audit().clean()).isTrue();

        Map<String, Set<String>> groups = new LinkedHashMap<>();
        groups.put("G1", Set.of("V", "W"));
        groups.put("G2", Set.of("V", "W", "H"));
        // 不管先建哪一个（改划分前后也是这两种顺序），出数的都只有 G1：G2 自己减去可见的省就是 H
        assertThat(Regions.resolve(provinces, groups).admitOneByOne(List.of("G1", "G2"))).containsExactly("G1");
        assertThat(Regions.resolve(provinces, groups).admitOneByOne(List.of("G2", "G1"))).containsExactly("G1");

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
        Map<String, Set<String>> three = new LinkedHashMap<>();
        three.put("G1", Set.of("P1", "P7", "P2", "P3", "V"));
        three.put("G2", Set.of("P1", "P7", "P4", "P5", "W"));
        three.put("G3", Set.of("P2", "P3", "P4", "P5"));
        // 三个大区里只有一个能出数，是哪一个取决于建的先后 —— 代价和“先来后到”都摆在这里
        Regions first = Regions.resolve(ten, three);
        assertThat(first.admitOneByOne(List.of("G1", "G2", "G3"))).containsExactly("G1");
        assertThat(first.audit().clean()).isTrue();
        assertThat(first.shownProvinces).containsExactlyInAnyOrder("V", "W", "X", "Y");
        // 倒过来建：G3 自己就出不了（全国 − G3 − 各可见省 = P1 + P7），G2 可以，G1 不行
        assertThat(Regions.resolve(ten, three).admitOneByOne(List.of("G3", "G2", "G1"))).containsExactly("G2");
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

        /**
         * 大区和全国、各省放在一起查：先不出任何大区，再按创建的先后一个一个加进来，加进来以后查得出问题的不出数。
         *
         * @return 最后出数的大区，按加入的先后
         */
        List<String> admitOneByOne(List<String> creationOrder) {
            List<String> eligible = new ArrayList<>(shownGroups);
            shownGroups.clear();
            assertThat(audit().clean()).as("没有大区时全国和各省这条线本身查不出问题").isTrue();
            for (String group : creationOrder) {
                if (!eligible.contains(group)) {
                    continue;
                }
                shownGroups.add(group);
                if (!audit().clean()) {
                    shownGroups.remove(group);
                }
            }
            return new ArrayList<>(shownGroups);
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
