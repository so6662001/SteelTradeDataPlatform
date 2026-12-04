package com.sdp.disclosure.jointcheck;

import static com.sdp.disclosure.jointcheck.JointFixtures.params;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.disclosure.CellContributions;
import com.sdp.disclosure.rollup.ResolvedNode;
import com.sdp.disclosure.rollup.ResolvedTree;
import com.sdp.disclosure.rollup.RollupNode;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * T-M4-20 的第一步：在真实大小的表上量整张表联立检查要多久（只是试算，不接进任何出数路径）。
 *
 * <p>表的行、列个数取自仓库里的初始主数据（{@link SeedSizes}）；格子里的企业是造的（{@link TimingScenarios}），
 * 没有真实数据。都按一个整周期、从严口径（假定厂家知道哪些数据块没有数据）、叠在逐对追加屏蔽之上
 * （逐对追加屏蔽隐藏的格子保持隐藏）。
 *
 * <p>计时的几组要带 {@code -Djointcheck.timing=组名} 才跑，一次一组，结果写到 {@code target/jointcheck/timing-组名.tsv}，
 * 再抄进 {@code docs/dev/acceptance/T-M4-20/}。不带这个属性时只跑前两条小的用例，不让各线的整套变慢。
 * 一张表超过 10 分钟没有结果就中止这张表，记下来，不调大。
 */
@Timeout(value = 7200, unit = TimeUnit.SECONDS)
class TimingTrialTest {

    private static final long NODE_CAP = Long.getLong("jointcheck.nodeCap", 2_000_000L);
    private static final int MAX_ROUNDS = 5000;
    /** 一张表最多算多久。 */
    private static final long TABLE_MILLIS = Long.getLong("jointcheck.tableSeconds", 600L) * 1000;
    /** 一组最多跑多久；到点以后剩下的表不再开始，记“没轮到”。Maven 的锁是各线共用的，不长时间占着。 */
    private static final long GROUP_MILLIS = Long.getLong("jointcheck.groupSeconds", 480L) * 1000;
    /** 只跑名字里含这些文字之一的表（逗号分开；留空就是全部）。 */
    private static final List<String> ONLY = List.of(System.getProperty("jointcheck.only", "").split(","));
    /** 只跑这几种稠密程度（逗号分开，写 sparse、medium、dense 或者中文名；留空就是全部）。 */
    private static final List<String> ONLY_DENSITY = List.of(System.getProperty("jointcheck.density", "").split(","));
    /** 从第几个种子开始（接着上一次没轮到的种子跑时用）。 */
    private static final int FIRST_SEED = Integer.getInteger("jointcheck.firstSeed", 1);
    private static final int SEEDS = Integer.getInteger("jointcheck.seeds", 0);

    /**
     * 稠密程度：平均每个数据块（最下级地区 × 最细成员）有几家企业的贡献。企业数由它反推：
     * 企业数 = 平均数 × 最下级地区数 ÷（0.8 × reach × 一家企业选中一个最细成员的可能）。
     * 企业在地区上不是均匀的（越靠前的地区越容易被选中），所以同一张表里前面的地区稠、后面的地区稀。
     */
    record Density(String name, String alias, double perCell) {
    }

    static final List<Density> DENSITIES = List.of(new Density("稀疏", "sparse", 1.5),
            new Density("中等", "medium", 5), new Density("稠密", "dense", 15));

    private static boolean selected(Spec spec, Density density) {
        boolean name = false;
        for (String part : ONLY) {
            name |= spec.name().contains(part.trim());
        }
        boolean wanted = false;
        for (String part : ONLY_DENSITY) {
            String text = part.trim();
            wanted |= text.isEmpty() || text.equals(density.name()) || text.equals(density.alias());
        }
        return name && wanted;
    }

    private static final double P_TOP = 0.6;
    private static final double P_BELOW = 0.5;

    /**
     * 一张要量的表。
     *
     * @param kind   哪一类表（品名以下、品名一级……）
     * @param name   行是什么（品名或大类的名字）
     * @param cities 地区到地级（全国 → 省 → 市）；否则只到省
     * @param regions 各省的地级个数（只到省时只用它的长度）
     * @param axis   另一个方向是什么（写进结果里）
     */
    record Spec(String kind, String name, boolean cities, List<Integer> regions, SeedSizes.Shape shape,
                String axis) {

        Spec(String kind, String name, boolean cities, List<Integer> regions, SeedSizes.Shape shape) {
            this(kind, name, cities, regions, shape, cities ? "全国 → 省 → 市" : "全国 → 省");
        }

        double reach() {
            return cities ? 5.0 : 3.0;
        }

        int leafRegions() {
            return cities ? regions.stream().mapToInt(Integer::intValue).sum() : regions.size();
        }

        int enterprises(Density density) {
            double picked = P_TOP * Math.pow(P_BELOW, shape.depth() - 1);
            return (int) Math.max(8, Math.round(density.perCell() * leafRegions() / (0.8 * reach() * picked)));
        }
    }

    // ------------------------------------------------------------ 每次构建都跑的两条

    @Test
    void seedSizes_areReadFromTheMigrations() throws IOException {
        SeedSizes sizes = SeedSizes.load();
        assertThat(sizes.provinceLevelRows()).isEqualTo(34);
        assertThat(sizes.citiesPerProvince()).hasSize(31);
        assertThat(sizes.citiesPerProvince().stream().mapToInt(Integer::intValue).sum()).isEqualTo(342);
        assertThat(sizes.categories()).hasSize(9);
        SeedSizes.Shape pipe = sizes.below(sizes.product("方矩管"), 1);
        assertThat(pipe.levels()).isEqualTo("13/117");
        assertThat(sizes.below(sizes.product("方矩管"), 2).levels()).isEqualTo("26/468");
        assertThat(sizes.below(sizes.product("H 型钢"), 1).levels()).isEqualTo("3/17/68");
        assertThat(sizes.below(sizes.product("螺纹钢"), 1).levels()).isEqualTo("3/11");
        assertThat(sizes.categoriesOf("TONNAGE", true).levels()).isEqualTo("8/34");
        StringBuilder out = new StringBuilder("对象\t名称\t计量\t统计维度模板\t各级成员数（自上而下）\t最细成员数\t出处\n");
        out.append("地区\t省级\t\t\t").append(sizes.provinceLevelRows()).append("\t\tV46__md_region_seed.sql，level = 1\n");
        out.append("地区\t下面有地级的省级\t\t\t").append(sizes.citiesPerProvince().size())
                .append("\t\t同上（台湾、香港、澳门下面没有地级）\n");
        out.append("地区\t地级\t\t\t").append(sizes.citiesPerProvince().stream().mapToInt(Integer::intValue).sum())
                .append("\t\t同上，level = 2；各省的个数 ").append(sizes.citiesPerProvince()).append('\n');
        for (SeedSizes.Category category : sizes.categories()) {
            out.append("大类\t").append(category.name()).append('\t').append(category.measureType()).append("\t\t")
                    .append(sizes.productsOf(category.id()).size()).append('\t')
                    .append(sizes.productsOf(category.id()).size())
                    .append("\tV78__md_category_seed.sql 的 md_product（含“其他品名”）\n");
            for (SeedSizes.Product product : sizes.productsOf(category.id())) {
                SeedSizes.Shape shape = sizes.below(product, 1);
                out.append("品名\t").append(category.name()).append(" / ").append(product.name()).append('\t')
                        .append(category.measureType()).append('\t').append(product.templateId()).append('\t')
                        .append(shape == null ? "（品名以下没有成员）" : shape.levels()).append('\t')
                        .append(shape == null ? 0 : shape.leaves()).append("\tV118__md_dim_seed.sql\n");
            }
        }
        write("sizes", out);
    }

    /** 新加的开关：逐对追加屏蔽隐藏的格子保持隐藏，最后显示的格子是逐对追加屏蔽以后显示的格子的子集。 */
    @Test
    void keepPairwiseHidden_whatIsShownAtTheEndIsASubsetOfWhatPairwiseShowed() {
        int repaired = 0;
        int shownLess = 0;
        for (int seed = 1; seed <= 40; seed++) {
            Ledger.reset();
            Scenarios.Scenario scenario = Scenarios.random("子集", 20_000L + seed, 6, 0, 6, 6,
                    seed % 2 == 0 ? 80 : 160, 2.5);
            Map<String, ResolvedTree> pairwise = PairwiseReplica.resolve(scenario.hierarchy(), scenario.trees(),
                    JointCheck.productLevel(scenario.hierarchy(), Scenarios.TOP, scenario.trees(), params()), params(),
                    Scenarios.TOP);
            JointCheck.Outcome outcome = JointCheck.run(scenario.hierarchy(), Scenarios.TOP, scenario.trees(),
                    params(), JointCheck.Options.timing(NODE_CAP, MAX_ROUNDS, 0));
            int before = 0;
            int after = 0;
            for (Map.Entry<String, ResolvedTree> entry : outcome.resolved().entrySet()) {
                if (entry.getKey().equals(Scenarios.TOP)) {
                    // 全国的结果不动
                    for (ResolvedNode node : entry.getValue().nodes()) {
                        assertThat(pairwise.get(Scenarios.TOP).isStandalone(node.path()))
                                .isEqualTo(node.state().standalone());
                    }
                    continue;
                }
                for (ResolvedNode node : entry.getValue().nodes()) {
                    if (node.path().isRoot()) {
                        continue;
                    }
                    boolean shownBefore = pairwise.get(entry.getKey()).isStandalone(node.path());
                    before += shownBefore ? 1 : 0;
                    after += node.state().standalone() ? 1 : 0;
                    if (node.state().standalone()) {
                        assertThat(shownBefore).as("种子 %s，%s %s", seed, entry.getKey(), node.path()).isTrue();
                    }
                }
            }
            assertThat(outcome.shownFirstRound()).isEqualTo(before);
            assertThat(after).isLessThanOrEqualTo(before);
            repaired += outcome.hides() > 0 || outcome.fellBack() ? 1 : 0;
            shownLess += after < before ? 1 : 0;
            // 第一轮查出了问题的表，要么多隐藏了格子，要么走了退路
            assertThat(outcome.fellBack() || outcome.firstRoundIssues() == 0 || after < before).isTrue();
        }
        // 这 40 张里要真的有被联立检查改过的表，否则上面的比较是空的
        assertThat(repaired).isPositive();
        assertThat(shownLess).isPositive();
    }

    // ------------------------------------------------------------ 计时的几组

    /** 品名以下 × 31 个省：初始数据里品名以下有成员的每个品名各一张。 */
    @Test
    @EnabledIfSystemProperty(named = "jointcheck.timing", matches = "(.*,)?below-province(,.*)?")
    void belowProvince() throws IOException {
        SeedSizes sizes = SeedSizes.load();
        run("below-province", below(sizes, false, 1), SEEDS > 0 ? SEEDS : 5);
    }

    /** 品名以下 × 342 个地级（全国 → 省 → 市）。 */
    @Test
    @EnabledIfSystemProperty(named = "jointcheck.timing", matches = "(.*,)?below-city(,.*)?")
    void belowCity() throws IOException {
        SeedSizes sizes = SeedSizes.load();
        run("below-city", below(sizes, true, 1), SEEDS > 0 ? SEEDS : 2);
    }

    /**
     * 假定的更大的表：管材、板材各取最大的一个品名，两个维度的取值个数各乘 2、乘 3（最细成员是 4 倍、9 倍）。
     * 初始数据是照原型的示例整理的，实际取值会更多；多多少没有依据，这两档是假定。
     */
    @Test
    @EnabledIfSystemProperty(named = "jointcheck.timing", matches = "(.*,)?below-assumed(,.*)?")
    void belowAssumed() throws IOException {
        SeedSizes sizes = SeedSizes.load();
        List<Spec> specs = new ArrayList<>();
        for (boolean cities : new boolean[] {false, true}) {
            for (int factor : new int[] {2, 3}) {
                for (String name : new String[] {"方矩管", "热轧卷板"}) {
                    specs.add(new Spec("品名以下（取值个数各乘 " + factor + "，假定）", name, cities,
                            sizes.citiesPerProvince(), sizes.below(sizes.product(name), factor)));
                }
            }
        }
        run("below-assumed", specs, SEEDS > 0 ? SEEDS : 2);
    }

    /** 品名一级 × 31 个省：每个大类一张（大类 → 品名）；同一种计量类型的各大类放在一起的一张；“省 × 大类”一张。 */
    @Test
    @EnabledIfSystemProperty(named = "jointcheck.timing", matches = "(.*,)?product-province(,.*)?")
    void productProvince() throws IOException {
        SeedSizes sizes = SeedSizes.load();
        run("product-province", productLevel(sizes, false), SEEDS > 0 ? SEEDS : 10);
    }

    /** 品名一级 × 342 个地级。 */
    @Test
    @EnabledIfSystemProperty(named = "jointcheck.timing", matches = "(.*,)?product-city(,.*)?")
    void productCity() throws IOException {
        SeedSizes sizes = SeedSizes.load();
        run("product-city", productLevel(sizes, true), SEEDS > 0 ? SEEDS : 3);
    }

    /**
     * 全国的“品名 × 时间”“大类 × 时间”：把“省”换成“天”，同一套办法。只是耗时：这类表用哪种补法没有定（OQ-454），
     * 而且时间的表是一天一天发布的，已经发布的数收不回来，这里没有管这一点。
     */
    @Test
    @EnabledIfSystemProperty(named = "jointcheck.timing", matches = "(.*,)?time(,.*)?")
    void nationwideByTime() throws IOException {
        SeedSizes sizes = SeedSizes.load();
        List<Spec> specs = new ArrayList<>();
        for (int days : new int[] {10, 31}) {
            List<Integer> points = new ArrayList<>();
            for (int d = 0; d < days; d++) {
                points.add(1);
            }
            for (SeedSizes.Category category : sizes.categories()) {
                specs.add(new Spec("全国的品名 × " + days + " 天（只是耗时）", category.name(), false, points,
                        sizes.productsUnder(category), "整个范围 → 天"));
            }
            specs.add(new Spec("全国的大类 × " + days + " 天（只是耗时）", "吨位的各大类", false, points,
                    sizes.categoriesOf("TONNAGE", false), "整个范围 → 天"));
            specs.add(new Spec("全国的大类和品名 × " + days + " 天（只是耗时）", "吨位的各大类和品名", false, points,
                    sizes.categoriesOf("TONNAGE", true), "整个范围 → 天"));
        }
        run("time", specs, SEEDS > 0 ? SEEDS : 5);
    }

    /**
     * 品名一级的另一种算法：设计第 8.5 节的原型（{@link CrossTable#repair}，逐条线的规则两个方向做到不再变化，再做联立检查），
     * 只能做“省 × 成员”两级的平表。和上面 product-province 同样的数据，对照两种做法的耗时。
     */
    @Test
    @EnabledIfSystemProperty(named = "jointcheck.timing", matches = "(.*,)?product-flat(,.*)?")
    void productFlat() throws IOException {
        SeedSizes sizes = SeedSizes.load();
        List<Spec> specs = new ArrayList<>();
        for (SeedSizes.Category category : sizes.categories()) {
            specs.add(new Spec("品名一级（平表）", category.name(), false, sizes.citiesPerProvince(),
                    sizes.productsUnder(category)));
        }
        specs.add(new Spec("省 × 大类（平表）", "吨位的各大类", false, sizes.citiesPerProvince(),
                sizes.categoriesOf("TONNAGE", false)));
        StringBuilder out = new StringBuilder("表\t名称\t行数（省）\t列数\t稠密程度\t企业数\t种子\t有数据的格子数"
                + "\t逐条线之后可见的格子数\t联立检查之后可见的格子数\t格子全部不显示\t最后查不出问题\t耗时ms\t结果\n");
        long groupStarted = System.nanoTime();
        int seeds = SEEDS > 0 ? SEEDS : 10;
        for (int seed = FIRST_SEED; seed <= seeds; seed++) {
            for (Density density : DENSITIES) {
                for (Spec spec : specs) {
                    if (!selected(spec, density)) {
                        continue;
                    }
                    String head = spec.kind() + '\t' + spec.name() + '\t' + spec.leafRegions() + '\t'
                            + spec.shape().leaves() + '\t' + density.name() + '\t' + spec.enterprises(density) + '\t'
                            + seed;
                    if ((System.nanoTime() - groupStarted) / 1_000_000 > GROUP_MILLIS) {
                        out.append(head).append("\t\t\t\t\t\t\t没轮到（这一组的时间用完了）\n");
                        continue;
                    }
                    Ledger.reset();
                    TimingScenarios.Built built = build(spec, density, seed);
                    RegionTable table = RegionTable.of(built.hierarchy(), Scenarios.TOP, built.trees());
                    CellContributions[][] cells = new CellContributions[built.leafRegions()][built.leaves()];
                    int withData = 0;
                    for (int r = 0; r < built.leafRegions(); r++) {
                        for (int l = 0; l < built.leaves(); l++) {
                            cells[r][l] = table.atomData(table.atom(r, l));
                            withData += cells[r][l].hasNoData() ? 0 : 1;
                        }
                    }
                    long started = System.nanoTime();
                    String result = "算完";
                    CrossTable.Repair repair = null;
                    LinearAudit.deadlineNanos = started + TABLE_MILLIS * 1_000_000;
                    try {
                        repair = CrossTable.repair(cells, params().disclosure(), true, NODE_CAP, false);
                    } catch (JointCheck.OverBudget e) {
                        result = "超过 " + TABLE_MILLIS / 1000 + " 秒，中止";
                    } catch (LinearAudit.TooHard e) {
                        result = "等式组太大，原型做不了";
                    } finally {
                        LinearAudit.deadlineNanos = 0;
                    }
                    long millis = (System.nanoTime() - started) / 1_000_000;
                    out.append(head).append('\t').append(withData).append('\t')
                            .append(repair == null ? "" : repair.shownBefore()).append('\t')
                            .append(repair == null ? "" : repair.table().shownCount()).append('\t')
                            .append(repair == null ? "" : repair.fellBack()).append('\t')
                            .append(repair == null ? "" : repair.clean()).append('\t').append(millis).append('\t')
                            .append(result).append('\n');
                    write("product-flat", out);
                }
            }
        }
        write("product-flat", out);
    }

    // ------------------------------------------------------------ 表的清单

    private static List<Spec> below(SeedSizes sizes, boolean cities, int factor) {
        List<Spec> specs = new ArrayList<>();
        for (SeedSizes.Category category : sizes.categories()) {
            for (SeedSizes.Product product : sizes.productsOf(category.id())) {
                SeedSizes.Shape shape = sizes.below(product, factor);
                if (shape != null) {
                    specs.add(new Spec("品名以下", category.name() + " / " + product.name(), cities,
                            sizes.citiesPerProvince(), shape));
                }
            }
        }
        return specs;
    }

    private static List<Spec> productLevel(SeedSizes sizes, boolean cities) {
        List<Spec> specs = new ArrayList<>();
        for (SeedSizes.Category category : sizes.categories()) {
            specs.add(new Spec("品名一级", category.name(), cities, sizes.citiesPerProvince(),
                    sizes.productsUnder(category)));
        }
        specs.add(new Spec("省 × 大类", "吨位的各大类", cities, sizes.citiesPerProvince(),
                sizes.categoriesOf("TONNAGE", false)));
        specs.add(new Spec("大类和品名放在一张表里", "吨位的各大类和品名", cities, sizes.citiesPerProvince(),
                sizes.categoriesOf("TONNAGE", true)));
        return specs;
    }

    // ------------------------------------------------------------ 量一组

    static final String HEADER = "表\t名称\t地区\t各级成员数\t最下级地区数\t最细成员数\t数据块数\t稠密程度\t企业数\t种子"
            + "\t有数据的数据块数\t有数据的数据块里企业数的中位数\t企业数不到5的数据块占有数据的比例\t贡献条数"
            + "\t全国以下有数据的格子数\t逐对追加屏蔽之后全国以下可见的格子数\t联立检查之后全国以下可见的格子数"
            + "\t逐对之后还能算出的问题数\t联立指定隐藏的格子数\t轮数\t走退路\t走退路的原因\t做法A本身能算出的"
            + "\t最大一块的未知类数\t搜索节点数\t逐对ms\t列等式和行化简ms\t搜索ms\t挑格子ms"
            + "\t全国以下的地区数\t其中合计可见的地区数\t全国可见的格子数\t整张表耗时ms"
            + "\t造完数据以后的堆MB\t算这张表时堆的峰值MB\t结果\n";

    private static void run(String group, List<Spec> specs, int seeds) throws IOException {
        StringBuilder out = new StringBuilder(HEADER);
        long groupStarted = System.nanoTime();
        // 先把每张表的第一个种子跑一遍，再跑第二个：时间用完时每种大小至少都有结果
        for (int seed = FIRST_SEED; seed <= seeds; seed++) {
            for (Density density : DENSITIES) {
                for (Spec spec : specs) {
                    if (!selected(spec, density)) {
                        continue;
                    }
                    boolean late = (System.nanoTime() - groupStarted) / 1_000_000 > GROUP_MILLIS;
                    out.append(late ? skipped(spec, density, seed) : measure(spec, density, seed)).append('\n');
                    write(group, out);
                }
            }
        }
        write(group, out);
    }

    private static String head(Spec spec, Density density, int seed) {
        return spec.kind() + '\t' + spec.name() + '\t' + spec.axis() + '\t'
                + spec.shape().levels() + '\t' + spec.leafRegions() + '\t' + spec.shape().leaves() + '\t'
                + (long) spec.leafRegions() * spec.shape().leaves() + '\t' + density.name() + '\t'
                + spec.enterprises(density) + '\t' + seed;
    }

    private static String skipped(Spec spec, Density density, int seed) {
        return head(spec, density, seed) + "\t".repeat(26) + "没轮到（这一组的时间用完了）";
    }

    private static TimingScenarios.Built build(Spec spec, Density density, int seed) {
        return TimingScenarios.build(31_000L + seed, spec.regions(), spec.cities(), spec.shape(),
                spec.enterprises(density), spec.reach(), P_TOP, P_BELOW);
    }

    /** 量一张表，返回结果的一行。 */
    static String measure(Spec spec, Density density, int seed) {
        StringBuilder row = new StringBuilder(head(spec, density, seed));
        Ledger.reset();
        TimingScenarios.Built built;
        try {
            built = build(spec, density, seed);
        } catch (OutOfMemoryError e) {
            Ledger.reset();
            System.gc();
            return row + "\t".repeat(26) + "造数据时内存不够（堆 " + maxHeapMb() + " MB），没有算";
        }
        row.append('\t').append(built.cells()).append('\t').append(built.medianPerCell()).append('\t')
                .append(String.format("%.3f", built.cells() == 0 ? 0 : (double) built.fewCells() / built.cells()))
                .append('\t').append(built.contributions());
        System.gc();
        long baseline = heapUsed();
        for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
            pool.resetPeakUsage();
        }
        long started = System.nanoTime();
        JointCheck.Outcome outcome = null;
        String result = "算完";
        try {
            outcome = JointCheck.run(built.hierarchy(), Scenarios.TOP, built.trees(), params(),
                    JointCheck.Options.timing(NODE_CAP, MAX_ROUNDS, TABLE_MILLIS));
        } catch (JointCheck.OverBudget e) {
            result = "超过 " + TABLE_MILLIS / 1000 + " 秒，中止";
        } catch (JointCheck.FallbackUnchecked e) {
            outcome = e.outcome();
            result = "走了退路；退路以后的复查原型做不了";
        } catch (OutOfMemoryError e) {
            result = "内存不够（堆 " + maxHeapMb() + " MB），中止";
        }
        long millis = (System.nanoTime() - started) / 1_000_000;
        long peak = 0;
        for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
            if (pool.getType() == MemoryType.HEAP && pool.getPeakUsage() != null) {
                peak += pool.getPeakUsage().getUsed();
            }
        }
        int withData = 0;
        for (Map.Entry<String, RollupNode> entry : built.trees().entrySet()) {
            if (!entry.getKey().equals(Scenarios.TOP)) {
                withData += cellsWithData(entry.getValue(), true);
            }
        }
        row.append('\t').append(withData);
        if (outcome == null) {
            row.append("\t".repeat(17));
        } else {
            int shown = 0;
            int rootsShown = 0;
            int topShown = 0;
            for (Map.Entry<String, ResolvedTree> entry : outcome.resolved().entrySet()) {
                boolean top = entry.getKey().equals(Scenarios.TOP);
                for (ResolvedNode node : entry.getValue().nodes()) {
                    if (top) {
                        topShown += !node.path().isRoot() && node.state().standalone() ? 1 : 0;
                    } else if (node.path().isRoot()) {
                        rootsShown += node.state().standalone() ? 1 : 0;
                    } else {
                        shown += node.state().standalone() ? 1 : 0;
                    }
                }
            }
            if (shown > outcome.shownFirstRound()) {
                throw new IllegalStateException("联立检查以后显示的格子比逐对追加屏蔽以后还多：" + row);
            }
            row.append('\t').append(outcome.shownFirstRound()).append('\t').append(shown).append('\t')
                    .append(outcome.firstRoundIssues() == Integer.MAX_VALUE ? "等式组太大"
                            : String.valueOf(outcome.firstRoundIssues()))
                    .append('\t').append(outcome.hides()).append('\t').append(outcome.rounds()).append('\t')
                    .append(outcome.fellBack()).append('\t')
                    .append(outcome.fallbackReason() == null ? "" : outcome.fallbackReason()).append('\t')
                    .append(outcome.inherent().size()).append('\t').append(outcome.largestComponent()).append('\t')
                    .append(outcome.nodes()).append('\t').append(outcome.phaseMillis()[0]).append('\t')
                    .append(outcome.phaseMillis()[1]).append('\t').append(outcome.phaseMillis()[2]).append('\t')
                    .append(outcome.phaseMillis()[3]).append('\t').append(outcome.resolved().size() - 1)
                    .append('\t').append(rootsShown).append('\t').append(topShown);
        }
        row.append('\t').append(millis).append('\t').append(baseline >> 20).append('\t').append(peak >> 20)
                .append('\t').append(result);
        return row.toString();
    }

    /** 一棵树上有数据的格子数（不含根）。 */
    private static int cellsWithData(RollupNode node, boolean root) {
        int count = !root && !node.contributions().hasNoData() ? 1 : 0;
        for (RollupNode child : node.children()) {
            count += cellsWithData(child, false);
        }
        return count;
    }

    private static long heapUsed() {
        return ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
    }

    private static long maxHeapMb() {
        return Runtime.getRuntime().maxMemory() >> 20;
    }

    private static void write(String group, StringBuilder out) throws IOException {
        Path file = Path.of("target", "jointcheck", "timing-" + group + ".tsv");
        Files.createDirectories(file.getParent());
        Files.writeString(file, out.toString(), StandardCharsets.UTF_8);
    }
}
