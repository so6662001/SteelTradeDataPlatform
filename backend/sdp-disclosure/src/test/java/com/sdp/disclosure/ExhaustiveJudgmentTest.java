package com.sdp.disclosure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * 穷举：小规模的输入把全部组合都判一遍，和这里另写的一份最直白的参考实现逐个比。
 *
 * <p>参考实现不用内核的任何代码：数值用整数的最小单位（long），先排序再取前两个，照 PRD 的句子一句一句判。
 * 内核用的是 BigDecimal、一遍扫描。两边算法和数据类型都不同，只有结论应当相同。
 */
class ExhaustiveJudgmentTest {

    /** 一组门槛。 */
    private record Thresholds(int k, int dominance1, int dominance2, CellThresholds forKernel) {

        Thresholds(int k, int dominance1, int dominance2) {
            this(k, dominance1, dominance2, new CellThresholds(k, dominance1, dominance2));
        }

        @Override
        public String toString() {
            return "k=" + k + "，优势度 1=" + dominance1 + "%，优势度 2=" + dominance2 + "%";
        }
    }

    private static final List<Thresholds> THRESHOLDS = thresholds();

    private static List<Thresholds> thresholds() {
        List<Thresholds> all = new ArrayList<>();
        for (int k : new int[] {2, 3, 4, 5, 6}) {
            for (int dominance1 : new int[] {25, 40, 50, 60}) {
                for (int dominance2 : new int[] {50, 67, 80, 100}) {
                    if (dominance1 <= dominance2) {
                        all.add(new Thresholds(k, dominance1, dominance2));
                    }
                }
            }
        }
        return all;
    }

    // ------------------------------------------------------------ 参考实现

    /**
     * PRD 的原文（没有负数时）：
     * PV-02 单元格贡献企业数 &lt; k 时屏蔽；
     * PV-03 单元格内最大一家占比 &gt; 优势度 1，或前两家合计占比 &gt; 优势度 2 时屏蔽。
     * 贡献企业数是有非零数据的企业数（附录 A）。只对没有负数的输入有意义。
     */
    private static boolean prdSaysDisclosable(long[] amounts, Thresholds t) {
        List<Long> nonZero = new ArrayList<>();
        long total = 0;
        for (long amount : amounts) {
            if (amount < 0) {
                throw new IllegalArgumentException("这份参考实现只管没有负数的输入");
            }
            if (amount != 0) {
                nonZero.add(amount);
                total += amount;
            }
        }
        if (nonZero.size() < t.k()) {
            return false;
        }
        nonZero.sort(Collections.reverseOrder());
        long largest = nonZero.get(0);
        long topTwo = largest + (nonZero.size() > 1 ? nonZero.get(1) : 0);
        if (largest * 100 > (long) t.dominance1() * total) {
            return false;
        }
        if (topTwo * 100 > (long) t.dominance2() * total) {
            return false;
        }
        return true;
    }

    /**
     * 有负数时的口径（PRD 没写，从严）：合计不是正数的屏蔽；最大一家、前两家按绝对值取；分母是合计。
     */
    private static boolean strictSaysDisclosable(long[] amounts, Thresholds t) {
        List<Long> magnitudes = new ArrayList<>();
        long total = 0;
        for (long amount : amounts) {
            if (amount != 0) {
                magnitudes.add(Math.abs(amount));
                total += amount;
            }
        }
        if (magnitudes.size() < t.k()) {
            return false;
        }
        if (total <= 0) {
            return false;
        }
        magnitudes.sort(Collections.reverseOrder());
        long largest = magnitudes.get(0);
        long topTwo = largest + (magnitudes.size() > 1 ? magnitudes.get(1) : 0);
        return largest * 100 <= (long) t.dominance1() * total && topTwo * 100 <= (long) t.dominance2() * total;
    }

    /** 另一种可能的读法：分子分母都带符号，最大一家是数值最大的一家。合计不是正数时占比没有意义，算不过。 */
    private static boolean signedReadingPasses(long[] amounts, Thresholds t) {
        List<Long> nonZero = new ArrayList<>();
        long total = 0;
        for (long amount : amounts) {
            if (amount != 0) {
                nonZero.add(amount);
                total += amount;
            }
        }
        if (nonZero.size() < t.k() || total <= 0) {
            return false;
        }
        nonZero.sort(Collections.reverseOrder());
        long largest = nonZero.get(0);
        long topTwo = largest + (nonZero.size() > 1 ? nonZero.get(1) : 0);
        return largest * 100 <= (long) t.dominance1() * total && topTwo * 100 <= (long) t.dominance2() * total;
    }

    /** 又一种可能的读法：分子分母都按绝对值。 */
    private static boolean magnitudeReadingPasses(long[] amounts, Thresholds t) {
        List<Long> magnitudes = new ArrayList<>();
        long totalMagnitude = 0;
        for (long amount : amounts) {
            if (amount != 0) {
                magnitudes.add(Math.abs(amount));
                totalMagnitude += Math.abs(amount);
            }
        }
        if (magnitudes.size() < t.k()) {
            return false;
        }
        magnitudes.sort(Collections.reverseOrder());
        long largest = magnitudes.get(0);
        long topTwo = largest + (magnitudes.size() > 1 ? magnitudes.get(1) : 0);
        return largest * 100 <= (long) t.dominance1() * totalMagnitude
                && topTwo * 100 <= (long) t.dominance2() * totalMagnitude;
    }

    // ------------------------------------------------------------ 被测的内核

    /** 最小单位是 0.001，整数 n 就是 n 个最小单位。 */
    private static CellStats aggregate(long[] amounts) {
        List<EnterpriseContribution> rows = new ArrayList<>();
        for (int i = 0; i < amounts.length; i++) {
            rows.add(new EnterpriseContribution(Fixtures.FIRST_ENTERPRISE_ID + i, BigDecimal.valueOf(amounts[i], 3)));
        }
        return DisclosureKernel.aggregate(CellContributions.of(Measure.salesTonnage(), rows));
    }

    private static boolean kernelSaysDisclosable(CellStats stats, Thresholds t) {
        return DisclosureKernel.judgeAgainst(stats, t.forKernel()).disclosable();
    }

    /** 把 0 到 maxEnterprises 家企业、每家从 values 里取一个数的全部组合过一遍。 */
    private static void forEachCombination(long[] values, int maxEnterprises, Consumer<long[]> action) {
        for (int n = 0; n <= maxEnterprises; n++) {
            int[] index = new int[n];
            long[] amounts = new long[n];
            while (true) {
                for (int i = 0; i < n; i++) {
                    amounts[i] = values[index[i]];
                }
                action.accept(amounts);
                int position = n - 1;
                while (position >= 0 && index[position] == values.length - 1) {
                    index[position] = 0;
                    position--;
                }
                if (position < 0) {
                    break;
                }
                index[position]++;
            }
        }
    }

    // ------------------------------------------------------------ 测试

    @Test
    void nonNegativeInputsAgreeWithThePrdWording() {
        // 0 到 6 家企业，每家取 0、1、2、3、4、5、6、8 之一：8^0 + 8^1 + … + 8^6 = 299,593 种输入，每种判 75 组门槛
        long[] values = {0, 1, 2, 3, 4, 5, 6, 8};
        long[] counters = new long[5]; // 输入数、判定数、可披露数、正好压在优势度 1 上、正好压在优势度 2 上
        forEachCombination(values, 6, amounts -> {
            counters[0]++;
            CellStats stats = aggregate(amounts);
            for (Thresholds t : THRESHOLDS) {
                counters[1]++;
                boolean expected = prdSaysDisclosable(amounts, t);
                boolean actual = kernelSaysDisclosable(stats, t);
                if (expected != actual) {
                    fail("和 PRD 的写法不一致：贡献 " + Arrays.toString(amounts) + "，门槛 " + t
                            + "，PRD " + expected + "，内核 " + actual);
                }
                // 没有负数时，从严的口径和 PRD 的写法应当是一回事
                if (strictSaysDisclosable(amounts, t) != expected) {
                    fail("没有负数时两份参考实现应当一致：" + Arrays.toString(amounts) + "，门槛 " + t);
                }
                if (actual) {
                    counters[2]++;
                    long total = Arrays.stream(amounts).sum();
                    long[] sorted = amounts.clone();
                    Arrays.sort(sorted);
                    long largest = sorted[sorted.length - 1];
                    long topTwo = largest + sorted[sorted.length - 2];
                    if (largest * 100 == (long) t.dominance1() * total) {
                        counters[3]++;
                    }
                    if (topTwo * 100 == (long) t.dominance2() * total) {
                        counters[4]++;
                    }
                }
            }
        });
        assertThat(counters[0]).isEqualTo(299_593L);
        assertThat(counters[1]).isEqualTo(299_593L * THRESHOLDS.size());
        // 两种结论都大量出现，边界（占比正好等于门槛而通过）也确实被穷举到了
        assertThat(counters[2]).isGreaterThan(100_000L);
        assertThat(counters[1] - counters[2]).isGreaterThan(100_000L);
        assertThat(counters[3]).isGreaterThan(1_000L);
        assertThat(counters[4]).isGreaterThan(1_000L);
    }

    @Test
    void inputsWithNegativesAgreeWithTheStrictReadingAndAreNeverLooserThanOtherReadings() {
        // 0 到 6 家企业，每家取 -3、-2、-1、0、1、2、3、5 之一：同样 299,593 种输入，每种判 75 组门槛
        long[] values = {-3, -2, -1, 0, 1, 2, 3, 5};
        long[] counters = new long[4]; // 判定数、可披露数、带符号读法过而内核屏蔽、绝对值读法过而内核屏蔽
        forEachCombination(values, 6, amounts -> {
            CellStats stats = aggregate(amounts);
            for (Thresholds t : THRESHOLDS) {
                counters[0]++;
                boolean expected = strictSaysDisclosable(amounts, t);
                boolean actual = kernelSaysDisclosable(stats, t);
                if (expected != actual) {
                    fail("和从严的口径不一致：贡献 " + Arrays.toString(amounts) + "，门槛 " + t
                            + "，参考 " + expected + "，内核 " + actual);
                }
                boolean signed = signedReadingPasses(amounts, t);
                boolean magnitude = magnitudeReadingPasses(amounts, t);
                if (actual) {
                    counters[1]++;
                    // 内核放行的，换哪一种读法都放行：内核不比任何一种读法宽
                    if (!signed || !magnitude) {
                        fail("内核比另一种读法宽：贡献 " + Arrays.toString(amounts) + "，门槛 " + t
                                + "，带符号读法 " + signed + "，绝对值读法 " + magnitude);
                    }
                } else {
                    if (signed) {
                        counters[2]++;
                    }
                    if (magnitude) {
                        counters[3]++;
                    }
                }
            }
        });
        assertThat(counters[0]).isEqualTo(299_593L * THRESHOLDS.size());
        assertThat(counters[1]).isGreaterThan(10_000L);
        // 确实有“别的读法会放行、内核屏蔽”的输入，说明从严不是空话
        assertThat(counters[2]).isGreaterThan(0L);
        assertThat(counters[3]).isGreaterThan(0L);
    }

    @Test
    void statsAgreeWithTheReferenceOnEveryInput() {
        // 四个量本身也逐个比：合计、贡献企业数、最大值、前两大之和
        long[] values = {-3, -1, 0, 1, 2, 5};
        long[] checked = new long[1];
        forEachCombination(values, 6, amounts -> {
            checked[0]++;
            CellStats stats = aggregate(amounts);
            List<Long> magnitudes = new ArrayList<>();
            long total = 0;
            for (long amount : amounts) {
                if (amount != 0) {
                    magnitudes.add(Math.abs(amount));
                    total += amount;
                }
            }
            magnitudes.sort(Collections.reverseOrder());
            long largest = magnitudes.isEmpty() ? 0 : magnitudes.get(0);
            long topTwo = largest + (magnitudes.size() > 1 ? magnitudes.get(1) : 0);
            if (stats.contributorCount() != magnitudes.size()
                    || stats.total().compareTo(BigDecimal.valueOf(total, 3)) != 0
                    || stats.top1().compareTo(BigDecimal.valueOf(largest, 3)) != 0
                    || stats.top2Sum().compareTo(BigDecimal.valueOf(topTwo, 3)) != 0) {
                fail("聚合结果和参考实现不一致：贡献 " + Arrays.toString(amounts));
            }
        });
        // 6^0 + 6^1 + … + 6^6
        assertThat(checked[0]).isEqualTo(55_987L);
    }

    @Test
    void theOrderOfEnterprisesNeverChangesTheResult() {
        // 同一组数的全部排列结论相同：穷举里每一种排列都出现过，这里对一组有代表性的数再明确断言一次
        long[] base = {50_001, 12_499, 12_500, 12_500, 12_500};
        Thresholds t = new Thresholds(5, 50, 80);
        boolean expected = prdSaysDisclosable(base, t);
        assertThat(expected).isFalse();
        permute(base, 0, permutation ->
                assertThat(kernelSaysDisclosable(aggregate(permutation), t)).isEqualTo(expected));
    }

    private static void permute(long[] values, int start, Consumer<long[]> action) {
        if (start == values.length) {
            action.accept(values.clone());
            return;
        }
        for (int i = start; i < values.length; i++) {
            swap(values, start, i);
            permute(values, start + 1, action);
            swap(values, start, i);
        }
    }

    private static void swap(long[] values, int a, int b) {
        long keep = values[a];
        values[a] = values[b];
        values[b] = keep;
    }
}
