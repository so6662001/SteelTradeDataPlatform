package com.sdp.disclosure.jointcheck;

import static com.sdp.disclosure.jointcheck.JointFixtures.passes;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.disclosure.CellContributions;
import com.sdp.disclosure.EnterpriseContribution;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * 探查用例：下游行业对标页（原型 {@code downstream/benchmark.html}，PRD 07 的 PG-D11，需求 DN-59）发布的数，
 * 放在一起能不能算出页面有意不给的东西。
 *
 * <p>照原型的口径：对标群体 = 同地区、同品类的其他上传企业，<b>不含看数的企业自己</b>；群体一侧只给比率和指数
 * （销量走势指数 = 近 7 日日均销量 ÷ 基期日均销量 × 100；库存可销天数 = 日末库存 ÷ 近 7 日日均销量），
 * 不给群体的销量、库存吨位。这里假定群体的比率是“合计 ÷ 合计”——原型、PRD 都没有写群体的数是合计之比、
 * 各企业的平均还是中位数，这是我取的读法；不是这种读法时下面的结论不适用。
 *
 * <p>对标的后端（T-M5-11）还没有开发，所以这里是对页面规格的探查，不是对已上线功能的测试。数据都是构造的。
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class BenchmarkProbeTest {

    /** 六家企业（甲、乙、丙、丁、戊、己）在一个市、一个品名上的近 7 日日均销量。第 0 列是基期，后面是两天。 */
    private static final long[][] SALES = {
        {200, 220, 180}, {260, 240, 300}, {300, 330, 270}, {60, 66, 54}, {60, 54, 72}, {60, 60, 60}};

    /** 同样六家的日末库存。 */
    private static final long[][] STOCK = {
        {3000, 3100, 2900}, {4000, 4200, 3900}, {6000, 6100, 5800}, {1200, 1180, 1210}, {1000, 1020, 990},
        {1100, 1100, 1120}};

    /** 一家企业在对标页上看到的群体一侧的数：各天的走势指数和可销天数（精确值，没有取整）。 */
    private record View(Frac[] index, Frac[] daysOfStock) {
    }

    @Test
    void twoMembersPoolingTheirViews_solveTheAbsoluteSalesAndStockOfTheRestOfTheGroup() {
        // 甲看到的群体是另外五家，乙看到的也是另外五家，两个群体各自满足门槛；它们只差在“有乙没有甲”和“有甲没有乙”
        for (int day = 0; day < 3; day++) {
            assertThat(passes(group(SALES, day, 0))).isTrue();
            assertThat(passes(group(SALES, day, 1))).isTrue();
            assertThat(passes(group(STOCK, day, 0))).isTrue();
            assertThat(passes(group(STOCK, day, 1))).isTrue();
        }
        View seenByA = view(SALES, STOCK, 0);
        View seenByB = view(SALES, STOCK, 1);

        // 甲、乙把各自看到的数和各自的销量、库存放在一起（两家互相知道对方的数）。
        // 未知数只有两个：甲的群体、乙的群体在基期的日均销量 z、w。每一天有一条等式：
        //   甲的群体当天销量 − 乙的销量 = 其余四家当天销量 = 乙的群体当天销量 − 甲的销量
        //   即  指数甲(t) / 100 × z − 乙(t) = 指数乙(t) / 100 × w − 甲(t)
        Frac hundred = Frac.of(100, 1);
        Frac a1 = seenByA.index()[0].dividedBy(hundred);
        Frac a2 = seenByA.index()[1].dividedBy(hundred);
        Frac b1 = seenByB.index()[0].dividedBy(hundred);
        Frac b2 = seenByB.index()[1].dividedBy(hundred);
        Frac c1 = Frac.of(SALES[1][1] - SALES[0][1], 1);
        Frac c2 = Frac.of(SALES[1][2] - SALES[0][2], 1);
        Frac determinant = a2.times(b1).minus(a1.times(b2));
        assertThat(determinant.isZero()).isFalse();
        Frac z = b1.times(c2).minus(b2.times(c1)).dividedBy(determinant);

        for (int day = 1; day <= 2; day++) {
            Frac groupSales = seenByA.index()[day - 1].dividedBy(hundred).times(z);
            Frac restSales = groupSales.minus(Frac.of(SALES[1][day], 1));
            Frac restStock = seenByA.daysOfStock()[day - 1].times(groupSales).minus(Frac.of(STOCK[1][day], 1));
            // 算出来的正是丙、丁、戊、己四家的销量合计、库存合计——页面不给吨位，四家也不够 k
            assertThat(restSales).isEqualTo(Frac.of(rest(SALES, day), 1));
            assertThat(restStock).isEqualTo(Frac.of(rest(STOCK, day), 1));
            CellContributions rest = contributions(SALES, day, 0, 1);
            assertThat(passes(rest)).as("其余四家不满足门槛").isFalse();
        }
    }

    @Test
    void oneMemberAlone_seesOnlyRatios_theScaleOfTheGroupStaysUnknown() {
        // 对照：一家企业（甲）自己看。把别的五家的销量、库存都翻一倍，它看到的指数和可销天数一模一样，
        // 所以单凭这一页的群体数它定不出群体的吨位；它自己的数不在群体里，把它自己的数改成 5 倍也不影响它看到的
        View seen = view(SALES, STOCK, 0);
        long[][] scaledSales = new long[6][];
        long[][] scaledStock = new long[6][];
        for (int enterprise = 0; enterprise < 6; enterprise++) {
            int factor = enterprise == 0 ? 5 : 2;
            scaledSales[enterprise] = Arrays.stream(SALES[enterprise]).map(value -> value * factor).toArray();
            scaledStock[enterprise] = Arrays.stream(STOCK[enterprise]).map(value -> value * factor).toArray();
        }
        View other = view(scaledSales, scaledStock, 0);
        assertThat(other.index()).containsExactly(seen.index());
        assertThat(other.daysOfStock()).containsExactly(seen.daysOfStock());
    }

    @Test
    void twoMembersPoolingTheirViews_withTheNumbersRoundedToOneDecimal_stillRecoverTheRestWithinAFewPercent()
            throws IOException {
        // 页面上指数、可销天数都显示到一位小数。取整以后两天解不准，用趋势图上的 23 天（原型：11-01 至 11-23）做最小二乘。
        // 四种群体各 200 组随机数（种子固定）：每家每天的销量在各自规模上下 25% 内浮动，库存是规模的 8 至 20 倍。
        String[] names = {"6 家，合作的两家各占两成", "6 家，合作的两家各占 2%", "12 家，合作的两家各占一成",
            "30 家，合作的两家各占 3%"};
        double[][] sizes = {{200, 200, 300, 100, 100, 100}, {20, 20, 300, 250, 250, 160}, new double[12],
            new double[30]};
        Arrays.fill(sizes[2], 80);
        sizes[2][0] = 100;
        sizes[2][1] = 100;
        Arrays.fill(sizes[3], 35);
        sizes[3][0] = 30;
        sizes[3][1] = 30;
        StringBuilder out = new StringBuilder("群体\t组数\t其余各家销量合计的相对误差：中位数\t九成的组不超过\t最大"
                + "\t其余各家库存合计的相对误差：中位数\t九成的组不超过\t最大\n");
        double[] medianOfSales = new double[names.length];
        for (int shape = 0; shape < names.length; shape++) {
            int runs = 200;
            double[] salesErrors = new double[runs];
            double[] stockErrors = new double[runs];
            for (int run = 0; run < runs; run++) {
                double[] errors = roundedRun(new Random(1_424_000L + shape * 1_000L + run), sizes[shape], 23);
                salesErrors[run] = errors[0];
                stockErrors[run] = errors[1];
            }
            Arrays.sort(salesErrors);
            Arrays.sort(stockErrors);
            medianOfSales[shape] = salesErrors[runs / 2];
            out.append(names[shape]).append('\t').append(runs);
            for (double[] errors : new double[][] {salesErrors, stockErrors}) {
                out.append('\t').append(percent(errors[runs / 2])).append('\t').append(percent(errors[runs * 9 / 10]))
                        .append('\t').append(percent(errors[runs - 1]));
            }
            out.append('\n');
        }
        Path file = Path.of("target", "jointcheck", "benchmark-two-viewers.tsv");
        Files.createDirectories(file.getParent());
        Files.writeString(file, out.toString(), StandardCharsets.UTF_8);
        // 只钉一个粗的界限：四种群体里，其余各家销量合计的中位误差都在 5% 以内。具体数字看上面的文件
        for (double median : medianOfSales) {
            assertThat(median).isLessThan(0.05);
        }
    }

    /** 一组随机数：算出取整以后两家合起来对“其余各家”最后一天销量、库存的估计，返回两个相对误差。 */
    private static double[] roundedRun(Random random, double[] sizes, int days) {
        int count = sizes.length;
        double[][] sales = new double[count][days + 1];
        double[][] stock = new double[count][days + 1];
        for (int enterprise = 0; enterprise < count; enterprise++) {
            for (int day = 0; day <= days; day++) {
                sales[enterprise][day] = sizes[enterprise] * (0.75 + 0.5 * random.nextDouble());
                stock[enterprise][day] = sizes[enterprise] * (8 + 12 * random.nextDouble());
            }
        }
        double[][] indexSeen = new double[2][days + 1];
        double[] daysSeenByFirst = new double[days + 1];
        for (int viewer = 0; viewer < 2; viewer++) {
            for (int day = 1; day <= days; day++) {
                double groupSales = 0;
                double groupBase = 0;
                double groupStock = 0;
                for (int enterprise = 0; enterprise < count; enterprise++) {
                    if (enterprise != viewer) {
                        groupSales += sales[enterprise][day];
                        groupBase += sales[enterprise][0];
                        groupStock += stock[enterprise][day];
                    }
                }
                indexSeen[viewer][day] = Math.round(1000.0 * groupSales / groupBase) / 10.0;
                if (viewer == 0) {
                    daysSeenByFirst[day] = Math.round(10.0 * groupStock / groupSales) / 10.0;
                }
            }
        }
        // 最小二乘：x(t) × z + y(t) × w = c(t)，x = 指数甲 / 100，y = −指数乙 / 100，c = 乙的销量 − 甲的销量
        double xx = 0;
        double xy = 0;
        double yy = 0;
        double xc = 0;
        double yc = 0;
        for (int day = 1; day <= days; day++) {
            double x = indexSeen[0][day] / 100;
            double y = -indexSeen[1][day] / 100;
            double c = sales[1][day] - sales[0][day];
            xx += x * x;
            xy += x * y;
            yy += y * y;
            xc += x * c;
            yc += y * c;
        }
        double z = (xc * yy - yc * xy) / (xx * yy - xy * xy);
        double groupSales = indexSeen[0][days] / 100 * z;
        double restSales = groupSales - sales[1][days];
        double restStock = daysSeenByFirst[days] * groupSales - stock[1][days];
        double trueSales = 0;
        double trueStock = 0;
        for (int enterprise = 2; enterprise < count; enterprise++) {
            trueSales += sales[enterprise][days];
            trueStock += stock[enterprise][days];
        }
        return new double[] {Math.abs(restSales / trueSales - 1), Math.abs(restStock / trueStock - 1)};
    }

    private static String percent(double value) {
        return String.format(Locale.ROOT, "%.1f%%", value * 100);
    }

    /** viewer 看到的群体（除它以外的各家）在各天的指数和可销天数。 */
    private static View view(long[][] sales, long[][] stock, int viewer) {
        Frac[] index = new Frac[2];
        Frac[] daysOfStock = new Frac[2];
        for (int day = 1; day <= 2; day++) {
            long groupSales = 0;
            long groupBase = 0;
            long groupStock = 0;
            for (int enterprise = 0; enterprise < sales.length; enterprise++) {
                if (enterprise != viewer) {
                    groupSales += sales[enterprise][day];
                    groupBase += sales[enterprise][0];
                    groupStock += stock[enterprise][day];
                }
            }
            index[day - 1] = Frac.of(100 * groupSales, groupBase);
            daysOfStock[day - 1] = Frac.of(groupStock, groupSales);
        }
        return new View(index, daysOfStock);
    }

    private static long rest(long[][] table, int day) {
        long sum = 0;
        for (int enterprise = 2; enterprise < table.length; enterprise++) {
            sum += table[enterprise][day];
        }
        return sum;
    }

    /** viewer 看到的群体在某一天的贡献（判定门槛用）。 */
    private static CellContributions group(long[][] table, int day, int viewer) {
        return contributions(table, day, viewer);
    }

    private static CellContributions contributions(long[][] table, int day, int... excluded) {
        List<EnterpriseContribution> rows = new ArrayList<>();
        for (int enterprise = 0; enterprise < table.length; enterprise++) {
            int current = enterprise;
            if (Arrays.stream(excluded).noneMatch(value -> value == current)) {
                rows.add(new EnterpriseContribution(enterprise + 1, new BigDecimal(table[enterprise][day])));
            }
        }
        return Ledger.sales(rows);
    }
}
