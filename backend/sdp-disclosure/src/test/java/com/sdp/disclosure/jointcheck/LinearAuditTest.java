package com.sdp.disclosure.jointcheck;

import static com.sdp.disclosure.jointcheck.JointFixtures.disclosure;
import static com.sdp.disclosure.jointcheck.JointFixtures.sales;
import static com.sdp.disclosure.jointcheck.JointFixtures.some;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.disclosure.CellContributions;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * 联立检查原型的核对：手算得出的小例子，加上和“把全部子集挨个试一遍”的笨办法逐个比。
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class LinearAuditTest {

    private static final long CAP = 200_000;

    @Test
    void frac_keepsExactValuesAndRefusesToOverflow() {
        assertThat(Frac.of(6, -4)).isEqualTo(new Frac(-3, 2));
        assertThat(Frac.of(1, 2).plus(Frac.of(1, 3))).isEqualTo(new Frac(5, 6));
        assertThat(Frac.of(1, 2).minus(Frac.of(1, 2)).isZero()).isTrue();
        assertThat(Frac.of(2, 3).times(Frac.of(3, 2)).isOne()).isTrue();
        assertThat(Frac.of(2, 3).dividedBy(Frac.of(-4, 9))).isEqualTo(new Frac(-3, 2));
        assertThatThrownBy(() -> Frac.of(Long.MAX_VALUE, 1).times(Frac.of(Long.MAX_VALUE, 3)))
                .isInstanceOf(ArithmeticException.class);
    }

    @Test
    void oneEquationOverTwoUnknowns_onlyTheirSumIsDeterminable() {
        LinearAudit.Analysis analysis = LinearAudit.analyze(
                List.of(some(1, 3, "10"), some(4, 3, "10")), List.of(new int[] {0, 1}));
        assertThat(analysis.isDeterminable(new int[] {0, 1})).isTrue();
        assertThat(analysis.isDeterminable(new int[] {0})).isFalse();
        assertThat(analysis.isDeterminable(new int[] {1})).isFalse();
        // 合计 6 家、每家 10，够门槛
        assertThat(analysis.enumerate(disclosure(), List.of(), CAP, false).clean()).isTrue();
    }

    @Test
    void equationWithOneUnknownLeft_solvesItAndThenTheRest() {
        // a + b、b：先解出 b，再解出 a；a 只有 3 家企业
        LinearAudit.Analysis analysis = LinearAudit.analyze(
                List.of(some(1, 3, "10"), some(4, 6, "10")), List.of(new int[] {0, 1}, new int[] {1}));
        assertThat(analysis.isDeterminable(new int[] {0})).isTrue();
        LinearAudit.Report report = analysis.enumerate(disclosure(), List.of(), CAP, false);
        assertThat(report.findings()).hasSize(1);
        assertThat(report.findings().get(0).kind()).isEqualTo(LinearAudit.Kind.BELOW_THRESHOLD);
        assertThat(report.findings().get(0).unknowns()).containsExactly(0);
    }

    @Test
    void halfCoefficients_areFound() {
        // a + b、b + c、a + c：a = (第一条 + 第三条 − 第二条) ÷ 2，系数不是整数也要算得出来
        List<CellContributions> unknowns = List.of(some(1, 6, "10"), some(1, 6, "10"), some(1, 6, "10"));
        LinearAudit.Analysis analysis = LinearAudit.analyze(unknowns,
                List.of(new int[] {0, 1}, new int[] {1, 2}, new int[] {0, 2}));
        for (int i = 0; i < 3; i++) {
            assertThat(analysis.isDeterminable(new int[] {i})).as("第 %d 个", i).isTrue();
        }
    }

    @Test
    void sixUnknownsInARing_twoOppositeOnesAreDeterminableTogetherButNotAlone() {
        // 一圈六个未知数，相邻两个在同一条等式里。第 0 个和第 3 个不在同一条等式里，但
        // (0+1) + (3+4) − ... 这样加减可以得到 0 + 3；它们各自算不出来
        List<CellContributions> unknowns = new ArrayList<>();
        List<int[]> rows = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            unknowns.add(i % 3 == 0 ? some(1, 2, "10") : some(10 + 10 * i, 6, "50"));
            rows.add(new int[] {i, (i + 1) % 6});
        }
        LinearAudit.Analysis analysis = LinearAudit.analyze(unknowns, rows);
        assertThat(analysis.isDeterminable(new int[] {0, 3})).isTrue();
        assertThat(analysis.isDeterminable(new int[] {0})).isFalse();
        assertThat(analysis.isDeterminable(new int[] {0, 2})).isFalse();
        LinearAudit.Report report = analysis.enumerate(disclosure(), List.of(new int[] {0}), CAP, false);
        // 0 + 3 只有 2 家企业
        assertThat(report.findings()).hasSize(1);
        assertThat(report.findings().get(0).kind()).isEqualTo(LinearAudit.Kind.BELOW_THRESHOLD);
        assertThat(report.findings().get(0).unknowns()).containsExactly(0, 3);
    }

    @Test
    void protectedCellThatCanBeComputed_isReportedEvenWhenItPassesTheThresholds() {
        // a + b、a + b + c：c 够门槛，但它是要保护的格子，能被唯一算出来也要报
        List<CellContributions> unknowns = List.of(some(1, 6, "10"), some(1, 6, "10"), some(1, 6, "10"));
        LinearAudit.Report report = LinearAudit.analyze(unknowns, List.of(new int[] {0, 1}, new int[] {0, 1, 2}))
                .enumerate(disclosure(), List.of(new int[] {2}, new int[] {0}), CAP, false);
        assertThat(report.findings()).hasSize(1);
        assertThat(report.findings().get(0).kind()).isEqualTo(LinearAudit.Kind.CELL_COMPUTABLE);
        assertThat(report.findings().get(0).unknowns()).containsExactly(2);
    }

    @Test
    void sumWithoutData_isNotAProblem() {
        LinearAudit.Report report = LinearAudit
                .analyze(List.of(JointFixtures.none(), some(1, 6, "10")), List.of(new int[] {0}, new int[] {0, 1}))
                .enumerate(disclosure(), List.of(), CAP, false);
        assertThat(report.clean()).isTrue();
    }

    @Test
    void searchOverTheNodeCap_isReportedAsNotFinished() {
        int n = 12;
        List<CellContributions> unknowns = new ArrayList<>();
        List<int[]> rows = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            unknowns.add(some(1, 6, "10"));
            rows.add(new int[] {i, (i + 1) % n});
        }
        LinearAudit.Analysis analysis = LinearAudit.analyze(unknowns, rows);
        assertThat(analysis.enumerate(disclosure(), List.of(), 3, false).has(LinearAudit.Kind.NOT_FINISHED)).isTrue();
        assertThat(analysis.enumerate(disclosure(), List.of(), CAP, false).clean()).isTrue();
    }

    @Test
    void randomSmallSystems_agreeWithTryingEverySubset() {
        Random random = new Random(20261201L);
        int withFindings = 0;
        int determinableSets = 0;
        int failingMinimal = 0;
        int rounds = 1500;
        for (int round = 0; round < rounds; round++) {
            int n = 2 + random.nextInt(9);
            int m = 1 + random.nextInt(7);
            List<CellContributions> unknowns = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                unknowns.add(randomCell(random));
            }
            List<int[]> rows = new ArrayList<>();
            for (int r = 0; r < m; r++) {
                Set<Integer> picked = new TreeSet<>();
                int size = 1 + random.nextInt(Math.min(n, 5));
                while (picked.size() < size) {
                    picked.add(random.nextInt(n));
                }
                rows.add(picked.stream().mapToInt(Integer::intValue).toArray());
            }
            LinearAudit.Analysis analysis = LinearAudit.analyze(unknowns, rows);
            LinearAudit.Report report = analysis.enumerate(disclosure(), List.of(), CAP, true);
            assertThat(report.has(LinearAudit.Kind.NOT_FINISHED)).isFalse();

            int baseRank = rank(rows, n, null);
            List<Integer> determinable = new ArrayList<>();
            boolean anyBad = false;
            for (int mask = 1; mask < (1 << n); mask++) {
                boolean expected = rank(rows, n, mask) == baseRank;
                assertThat(analysis.isDeterminable(members(mask, n)))
                        .as("第 %d 轮，子集 %s，等式 %s", round, Integer.toBinaryString(mask), describe(rows))
                        .isEqualTo(expected);
                if (expected) {
                    determinable.add(mask);
                    anyBad |= LinearAudit.belowThreshold(analysis.sumOf(members(mask, n)), disclosure());
                }
            }
            Set<Integer> found = new TreeSet<>();
            for (int[] leaf : report.leaves()) {
                int mask = 0;
                for (int unknown : leaf) {
                    mask |= 1 << unknown;
                }
                assertThat(determinable).as("第 %d 轮搜到的集合都要真的能算出来", round).contains(mask);
                found.add(mask);
            }
            // 最小的能算出来的集合，一个都不能漏
            for (int mask : determinable) {
                boolean minimal = true;
                for (int other : determinable) {
                    if (other != mask && (other & mask) == other) {
                        minimal = false;
                        break;
                    }
                }
                if (minimal) {
                    assertThat(found).as("第 %d 轮，最小集合 %s，等式 %s", round, Integer.toBinaryString(mask),
                            describe(rows)).contains(mask);
                }
            }
            assertThat(report.has(LinearAudit.Kind.BELOW_THRESHOLD))
                    .as("第 %d 轮：有没有不够门槛的合计，两种办法结论要一样", round).isEqualTo(anyBad);
            // 只找不够门槛的集合的那种搜法：报出来的都是真的能算出来而且不够门槛的；最小的不够门槛的集合一个不漏
            LinearAudit.Report failing = analysis.findFailing(disclosure(), List.of(), CAP);
            assertThat(failing.has(LinearAudit.Kind.NOT_FINISHED)).isFalse();
            Set<Integer> reported = new TreeSet<>();
            for (LinearAudit.Finding finding : failing.findings()) {
                int mask = 0;
                for (int unknown : finding.unknowns()) {
                    mask |= 1 << unknown;
                }
                assertThat(determinable).as("第 %d 轮", round).contains(mask);
                assertThat(LinearAudit.belowThreshold(analysis.sumOf(members(mask, n)), disclosure())).isTrue();
                reported.add(mask);
            }
            for (int mask : determinable) {
                if (!LinearAudit.belowThreshold(analysis.sumOf(members(mask, n)), disclosure())) {
                    continue;
                }
                boolean minimal = true;
                for (int other : determinable) {
                    if (other != mask && (other & mask) == other) {
                        minimal = false;
                        break;
                    }
                }
                if (minimal) {
                    assertThat(reported).as("第 %d 轮，不够门槛的最小集合 %s，等式 %s", round,
                            Integer.toBinaryString(mask), describe(rows)).contains(mask);
                    failingMinimal++;
                }
            }
            withFindings += anyBad ? 1 : 0;
            determinableSets += determinable.size();
        }
        // 防止这条用例空转：确实比过有问题的和没问题的两种
        assertThat(withFindings).isBetween(100, rounds - 100);
        assertThat(determinableSets).isGreaterThan(3000);
        assertThat(failingMinimal).isGreaterThan(200);
    }

    private static CellContributions randomCell(Random random) {
        int kind = random.nextInt(4);
        if (kind == 0) {
            return some(1 + random.nextInt(3), 6, "10");
        }
        if (kind == 1) {
            return some(1 + random.nextInt(8), 1 + random.nextInt(3), "10");
        }
        if (kind == 2) {
            return sales(1 + random.nextInt(4), "100", "5", "5", "5", "5", "5");
        }
        return some(1, 8, "20");
    }

    private static int[] members(int mask, int n) {
        int[] members = new int[Integer.bitCount(mask)];
        int at = 0;
        for (int i = 0; i < n; i++) {
            if ((mask & (1 << i)) != 0) {
                members[at++] = i;
            }
        }
        return members;
    }

    private static String describe(List<int[]> rows) {
        StringBuilder text = new StringBuilder();
        for (int[] row : rows) {
            text.append(Arrays.toString(row));
        }
        return text.toString();
    }

    /** 等式（可以再加上一个子集的指示向量）的秩。另写的一份消元，不用被测代码里的那一份。 */
    private static int rank(List<int[]> rows, int n, Integer extraMask) {
        List<Frac[]> matrix = new ArrayList<>();
        for (int[] row : rows) {
            Frac[] line = new Frac[n];
            Arrays.fill(line, Frac.ZERO);
            for (int unknown : row) {
                line[unknown] = Frac.ONE;
            }
            matrix.add(line);
        }
        if (extraMask != null) {
            Frac[] line = new Frac[n];
            for (int i = 0; i < n; i++) {
                line[i] = (extraMask & (1 << i)) != 0 ? Frac.ONE : Frac.ZERO;
            }
            matrix.add(line);
        }
        int rank = 0;
        for (int col = 0; col < n; col++) {
            int pivot = -1;
            for (int r = rank; r < matrix.size(); r++) {
                if (!matrix.get(r)[col].isZero()) {
                    pivot = r;
                    break;
                }
            }
            if (pivot < 0) {
                continue;
            }
            Frac[] pivotRow = matrix.get(pivot);
            matrix.set(pivot, matrix.get(rank));
            matrix.set(rank, pivotRow);
            for (int r = rank + 1; r < matrix.size(); r++) {
                Frac[] row = matrix.get(r);
                if (row[col].isZero()) {
                    continue;
                }
                Frac factor = row[col].dividedBy(pivotRow[col]);
                for (int c = col; c < n; c++) {
                    row[c] = row[c].minus(factor.times(pivotRow[c]));
                }
            }
            rank++;
        }
        return rank;
    }
}
