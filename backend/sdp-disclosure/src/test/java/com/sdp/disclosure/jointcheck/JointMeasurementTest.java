package com.sdp.disclosure.jointcheck;

import static com.sdp.disclosure.jointcheck.JointFixtures.params;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.disclosure.rollup.ResolvedNode;
import com.sdp.disclosure.rollup.ResolvedTree;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * 试算：同一份构造数据上，三种做法各显示多少格子、联立检查要算多久。
 * <ul>
 *   <li>做法 A：品名以下只出全国的；</li>
 *   <li>逐对追加屏蔽：现有 {@code RegionalRollup}（PV-132）的做法，已知挡不住联立；</li>
 *   <li>联立检查：{@link JointCheck}，分“假定厂家知道哪些数据块没有数据”（从严）、“只凭发布的数”、
 *       “从严并且够门槛的隐藏格子也不许被唯一算出”三种口径。</li>
 * </ul>
 * 小规模的一组每次构建都跑；大规模的几组要带 {@code -Djointcheck.measure=组名} 才跑，结果写到
 * {@code target/jointcheck/}，再抄进 {@code docs/dev/acceptance/T-M4-19/}。
 */
@Timeout(value = 1500, unit = TimeUnit.SECONDS)
class JointMeasurementTest {

    private static final long NODE_CAP = 2_000_000;
    /** 一张表一种口径最多跑多久；超过的记“超时没跑完”。 */
    private static final long BUDGET_MILLIS = 60_000;
    /** 一组最多跑多久；到点以后剩下的表不再开始，记“没轮到”。Maven 的锁是各线共用的，不长时间占着。 */
    private static final long GROUP_MILLIS = Long.getLong("jointcheck.groupSeconds", 420L) * 1000;

    private record Config(String name, int provinces, int cities, int specs, int walls, int enterprises,
                          double reach, int seeds) {
    }

    @Test
    void small_threeApproachesOnTheSameTables() throws IOException {
        List<String> lines = measure("small", List.of(
                new Config("6省x36格，80家", 6, 0, 6, 6, 80, 2.5, 3),
                new Config("6省x36格，200家", 6, 0, 6, 6, 200, 2.5, 3),
                new Config("6省x36格，500家", 6, 0, 6, 6, 500, 2.5, 3),
                new Config("3省x3市x30格，400家", 3, 3, 5, 6, 400, 3.0, 3)));
        assertThat(lines).hasSize(12);
    }

    @Test
    @EnabledIfSystemProperty(named = "jointcheck.measure", matches = "(.*,)?province40(,.*)?")
    void province40() throws IOException {
        measure("province40", List.of(
                new Config("31省x40格，100家", 31, 0, 8, 5, 100, 3.0, 3),
                new Config("31省x40格，200家", 31, 0, 8, 5, 200, 3.0, 3),
                new Config("31省x40格，400家", 31, 0, 8, 5, 400, 3.0, 3),
                new Config("31省x40格，600家", 31, 0, 8, 5, 600, 3.0, 3),
                new Config("31省x40格，2000家", 31, 0, 8, 5, 2000, 3.0, 3)));
    }

    @Test
    @EnabledIfSystemProperty(named = "jointcheck.measure", matches = "(.*,)?province160(,.*)?")
    void province160() throws IOException {
        measure("province160", List.of(
                new Config("31省x160格，600家", 31, 0, 16, 10, 600, 3.0, 2),
                new Config("31省x160格，2000家", 31, 0, 16, 10, 2000, 3.0, 2),
                new Config("31省x160格，6000家", 31, 0, 16, 10, 6000, 3.0, 2)));
    }

    @Test
    @EnabledIfSystemProperty(named = "jointcheck.measure", matches = "(.*,)?city(,.*)?")
    void city() throws IOException {
        measure("city", List.of(
                new Config("10省x5市x40格，300家", 10, 5, 8, 5, 300, 4.0, 2),
                new Config("10省x5市x40格，600家", 10, 5, 8, 5, 600, 4.0, 2),
                new Config("10省x5市x40格，2000家", 10, 5, 8, 5, 2000, 4.0, 2),
                new Config("31省x10市x40格，3000家", 31, 10, 8, 5, 3000, 5.0, 1),
                new Config("31省x10市x40格，10000家", 31, 10, 8, 5, 10000, 5.0, 1)));
    }

    /**
     * 小表上大量随机取数：逐对追加屏蔽以后还留下联立缺口的表有多少，联立检查为此多隐藏多少。
     * 表小、每格企业少，是有意往容易出问题的方向取的，不代表真实数据里的比例。
     */
    @Test
    void sweepSmall_howOftenPairwiseLeavesAGap() throws IOException {
        int gaps = sweep("small", new int[] {3, 6}, new int[][] {{1, 6}, {6, 6}}, new int[] {80, 160, 320}, 30);
        assertThat(gaps).isPositive();
    }

    @Test
    @EnabledIfSystemProperty(named = "jointcheck.measure", matches = "(.*,)?sweep(,.*)?")
    void sweepFull_howOftenPairwiseLeavesAGap() throws IOException {
        sweep("full", new int[] {3, 6, 10}, new int[][] {{1, 6}, {1, 10}, {6, 6}, {8, 5}},
                new int[] {40, 80, 160, 320}, 40);
    }

    /**
     * @return 逐对追加屏蔽以后有缺口的表数（从严口径）
     */
    private static int sweep(String group, int[] provinceCounts, int[][] shapes, int[] enterpriseCounts, int tables)
            throws IOException {
        // 一组同级成员不到 5 个时，要么全显示要么整组并掉（保留成员数 3），不会只隐藏一部分，所以取 5 个以上的
        StringBuilder out = new StringBuilder("省数\t规格x壁厚\t企业数\t表数"
                + "\t逐对之后有缺口的表数(从严)\t逐对之后有缺口的表数(只凭发布的数)"
                + "\t做法A本身有缺口的表数(从严)\t做法A本身有缺口的表数(只凭发布的数)"
                + "\t全国以下可见格子合计(逐对)\t全国以下可见格子合计(联立,从严)\t全国以下可见格子合计(联立,只凭发布的数)"
                + "\t联立指定隐藏的格子合计(从严)\t退到A的表数(从严)\t超时没跑完的表数\t最慢的一张ms\t这一行总耗时ms\n");
        int gaps = 0;
        long sweepStarted = System.nanoTime();
        for (int provinces : provinceCounts) {
            for (int[] shape : shapes) {
                for (int enterprises : enterpriseCounts) {
                    int gapStrict = 0;
                    int gapPublished = 0;
                    int inherentStrict = 0;
                    int inherentPublished = 0;
                    int shownPairwise = 0;
                    int shownStrict = 0;
                    int shownPublished = 0;
                    int hides = 0;
                    int fellBack = 0;
                    int overBudget = 0;
                    long slowest = 0;
                    long rowStarted = System.nanoTime();
                    if ((rowStarted - sweepStarted) / 1_000_000 > GROUP_MILLIS) {
                        out.append(provinces).append('\t').append(shape[0]).append('x').append(shape[1]).append('\t')
                                .append(enterprises).append("\t没轮到（这一组的时间用完了）\n");
                        continue;
                    }
                    for (int seed = 1; seed <= tables; seed++) {
                        Ledger.reset();
                        Scenarios.Scenario scenario = Scenarios.random("扫", 90_000L + seed, provinces, 0, shape[0],
                                shape[1], enterprises, 2.5);
                        Map<String, ResolvedTree> pairwise = PairwiseReplica.resolve(scenario.hierarchy(),
                                scenario.trees(), JointCheck.productLevel(scenario.hierarchy(), Scenarios.TOP,
                                        scenario.trees(), params()), params(), Scenarios.TOP);
                        Run strict = run(scenario, new JointCheck.Options(true, false, NODE_CAP, 5000, 10_000));
                        Run published = run(scenario, new JointCheck.Options(false, false, NODE_CAP, 5000, 10_000));
                        slowest = Math.max(slowest, Math.max(strict.millis(), published.millis()));
                        if (strict.outcome() == null || published.outcome() == null) {
                            // 超时的这一张不计入各列的合计
                            overBudget++;
                            continue;
                        }
                        gapStrict += strict.outcome().firstRoundIssues() > 0 ? 1 : 0;
                        gapPublished += published.outcome().firstRoundIssues() > 0 ? 1 : 0;
                        inherentStrict += strict.outcome().inherent().isEmpty() ? 0 : 1;
                        inherentPublished += published.outcome().inherent().isEmpty() ? 0 : 1;
                        shownPairwise += count(pairwise, false, false);
                        shownStrict += count(strict.outcome().resolved(), false, false);
                        shownPublished += count(published.outcome().resolved(), false, false);
                        hides += strict.outcome().hides();
                        fellBack += strict.outcome().fellBack() ? 1 : 0;
                    }
                    gaps += gapStrict;
                    out.append(provinces).append('\t').append(shape[0]).append('x').append(shape[1]).append('\t')
                            .append(enterprises).append('\t').append(tables).append('\t').append(gapStrict)
                            .append('\t').append(gapPublished).append('\t').append(inherentStrict).append('\t')
                            .append(inherentPublished).append('\t').append(shownPairwise).append('\t')
                            .append(shownStrict).append('\t').append(shownPublished).append('\t').append(hides)
                            .append('\t').append(fellBack).append('\t').append(overBudget).append('\t')
                            .append(slowest).append('\t').append((System.nanoTime() - rowStarted) / 1_000_000)
                            .append('\n');
                    Path file = Path.of("target", "jointcheck", "pairwise-gap-sweep-" + group + ".tsv");
                    Files.createDirectories(file.getParent());
                    Files.writeString(file, out.toString(), StandardCharsets.UTF_8);
                }
            }
        }
        return gaps;
    }

    /** 看一张大表慢在哪里：每一轮的耗时和规模。 */
    @Test
    @EnabledIfSystemProperty(named = "jointcheck.measure", matches = "(.*,)?diag(,.*)?")
    void diag() throws IOException {
        StringBuilder out = new StringBuilder();
        // 省数、每省的市数、规格数、壁厚数、企业数、节点数上限、种子
        long[][] cases = {{31, 0, 8, 5, 200, 200_000, 1}, {31, 0, 8, 5, 200, 5_000_000, 1},
            {31, 0, 8, 5, 200, NODE_CAP, 2}, {31, 0, 8, 5, 600, NODE_CAP, 2}, {31, 0, 16, 10, 600, NODE_CAP, 1},
            {10, 5, 8, 5, 300, NODE_CAP, 1}, {10, 5, 8, 5, 600, NODE_CAP, 2}, {31, 10, 8, 5, 3000, NODE_CAP, 1}};
        // 节点数上限取 2,000 万的几种试过一次：31 省 × 40 格 200 家（种子 2）21.8 秒查完；31 省 × 160 格 600 家 35 秒仍然查不完；
        // 10 省 × 5 市 × 40 格 300 家在 512 MB 的堆里内存不够（记“同一个集合只报一次”的表太大）。结果留在验收目录的 diag 文件里
        for (long[] one : cases) {
            Ledger.reset();
            Scenarios.Scenario scenario = Scenarios.random("诊断", 7_000L + one[6], (int) one[0], (int) one[1],
                    (int) one[2], (int) one[3], (int) one[4], one[1] == 0 ? 3.0 : one[1] == 5 ? 4.0 : 5.0);
            LinearAudit.fewNodes = 0;
            LinearAudit.dominatedNodes = 0;
            LinearAudit.fewSets = 0;
            LinearAudit.dominatedSets = 0;
            JointCheck.trace = new java.util.ArrayList<>();
            Run run = run(scenario, new JointCheck.Options(true, false, one[5], 5000, 100_000));
            out.append(one[0]).append(" 省 x ").append(one[1]).append(" 市 x ").append(one[2] * one[3])
                    .append(" 格，").append(one[4]).append(" 家，种子 ").append(one[6]).append("，节点数上限 ").append(one[5]).append("：")
                    .append(run.outcome() == null ? "超时没跑完" : "跑完，指定隐藏 " + run.outcome().hides() + " 格，"
                            + run.outcome().rounds() + " 轮" + (run.outcome().fellBack() ? "，退到了做法 A" : "")
                            + "，全国以下可见 " + count(run.outcome().resolved(), false, false) + " 格")
                    .append("，").append(run.millis()).append(" ms\n");
            int line = 0;
            for (String text : JointCheck.trace) {
                if (line < 24 || line >= JointCheck.trace.size() - 6) {
                    out.append("  ").append(text).append('\n');
                }
                line++;
            }
            JointCheck.trace = null;
            Path file = Path.of("target", "jointcheck", "diag.txt");
            Files.createDirectories(file.getParent());
            Files.writeString(file, out.toString(), StandardCharsets.UTF_8);
        }
    }

    private static List<String> measure(String group, List<Config> configs) throws IOException {
        StringBuilder out = new StringBuilder("配置\t种子\t最下级地区数\t最细成员数\t有数据的数据块数"
                + "\t全国以下有数据的格子数\t全国可见(A/联立)\t全国可见(逐对)"
                + "\t全国以下可见(A)\t全国以下可见(逐对)\t全国以下可见(联立,从严)\t全国以下可见(联立,只凭发布的数)"
                + "\t全国以下可见(联立,从严+不许唯一算出)"
                + "\t逐对之后还能算出的问题数(从严)\t做法A本身能算出的(从严)\t做法A本身能算出的(只凭发布的数)"
                + "\t联立指定隐藏的格子数(从严)\t轮数(从严)\t退到A(从严)\t最大一块的未知类数\t搜索节点数"
                + "\t逐对耗时ms\t联立耗时ms(从严)\t联立耗时ms(只凭发布的数)\t联立耗时ms(从严+不许唯一算出)\n");
        int rows = 0;
        long groupStarted = System.nanoTime();
        for (Config config : configs) {
            for (int seed = 1; seed <= config.seeds(); seed++) {
                if ((System.nanoTime() - groupStarted) / 1_000_000 > GROUP_MILLIS) {
                    out.append(config.name()).append('\t').append(seed).append("\t没轮到（这一组的时间用完了）\n");
                    rows++;
                    write(group, out);
                    continue;
                }
                Ledger.reset();
                Scenarios.Scenario scenario = Scenarios.random(config.name(), 7_000L + seed, config.provinces(),
                        config.cities(), config.specs(), config.walls(), config.enterprises(), config.reach());
                RegionTable table = RegionTable.of(scenario.hierarchy(), Scenarios.TOP, scenario.trees());
                int dataAtoms = 0;
                for (int atom = 0; atom < table.atomCount(); atom++) {
                    dataAtoms += table.atomData(atom).hasNoData() ? 0 : 1;
                }
                Map<String, ResolvedTree> alone = JointCheck.approachA(scenario.trees(), JointCheck.productLevel(
                        scenario.hierarchy(), Scenarios.TOP, scenario.trees(), params()), params());
                // 逐对追加屏蔽：和 RegionalRollup 同样的做法，只是带上品名一级地区线的结果
                long t0 = System.nanoTime();
                Map<String, ResolvedTree> pairwise = PairwiseReplica.resolve(scenario.hierarchy(), scenario.trees(),
                        JointCheck.productLevel(scenario.hierarchy(), Scenarios.TOP, scenario.trees(), params()),
                        params(), null);
                long pairwiseMillis = (System.nanoTime() - t0) / 1_000_000;
                Run strict = run(scenario, new JointCheck.Options(true, false, NODE_CAP, 5000, BUDGET_MILLIS));
                Run published = run(scenario, new JointCheck.Options(false, false, NODE_CAP, 5000, BUDGET_MILLIS));
                // “够门槛的隐藏格子也不许被唯一算出”这一种只在小规模的一组里跑
                Run cells = group.equals("small")
                        ? run(scenario, new JointCheck.Options(true, true, NODE_CAP, 5000, BUDGET_MILLIS))
                        : new Run(null, 0, "没跑");
                out.append(config.name()).append('\t').append(seed).append('\t').append(scenario.leafRegions())
                        .append('\t').append(scenario.leaves()).append('\t').append(dataAtoms)
                        .append('\t').append(count(alone, false, true))
                        .append('\t').append(count(alone, true, false))
                        .append('\t').append(count(pairwise, true, false))
                        .append('\t').append(0)
                        .append('\t').append(count(pairwise, false, false))
                        .append('\t').append(strict.shown()).append('\t').append(published.shown())
                        .append('\t').append(cells.shown())
                        .append('\t').append(strict.text(o -> o.firstRoundIssues()))
                        .append('\t').append(strict.text(o -> o.inherent().size()))
                        .append('\t').append(published.text(o -> o.inherent().size()))
                        .append('\t').append(strict.text(o -> o.hides()))
                        .append('\t').append(strict.text(o -> o.rounds()))
                        .append('\t').append(strict.text(o -> o.fellBack()))
                        .append('\t').append(strict.text(o -> o.largestComponent()))
                        .append('\t').append(strict.text(o -> o.nodes()))
                        .append('\t').append(pairwiseMillis).append('\t').append(strict.millis())
                        .append('\t').append(published.millis()).append('\t').append(cells.millis()).append('\n');
                rows++;
                // 每跑完一张表就落盘，中途被打断也留得下已经跑完的
                write(group, out);
            }
        }
        write(group, out);
        return List.of(out.toString().split("\n")).subList(1, rows + 1);
    }

    private record Run(JointCheck.Outcome outcome, long millis, String failure) {

        String shown() {
            return outcome == null ? failure : String.valueOf(count(outcome.resolved(), false, false));
        }

        String text(java.util.function.Function<JointCheck.Outcome, Object> value) {
            return outcome == null ? failure : String.valueOf(value.apply(outcome));
        }
    }

    private static Run run(Scenarios.Scenario scenario, JointCheck.Options options) {
        long started = System.nanoTime();
        try {
            JointCheck.Outcome outcome = JointCheck.run(scenario.hierarchy(), Scenarios.TOP, scenario.trees(),
                    params(), options);
            return new Run(outcome, (System.nanoTime() - started) / 1_000_000, null);
        } catch (JointCheck.OverBudget e) {
            return new Run(null, (System.nanoTime() - started) / 1_000_000, "超时没跑完");
        }
    }

    /**
     * 数格子：品名以下的格子（不含品名自己）。
     *
     * @param topOnly  只数最上级地区的；否则只数最上级地区以外的
     * @param withData 数有数据的格子（不管显示不显示）；否则数单独显示的
     */
    private static int count(Map<String, ResolvedTree> resolved, boolean topOnly, boolean withData) {
        int count = 0;
        for (Map.Entry<String, ResolvedTree> entry : resolved.entrySet()) {
            if (entry.getKey().equals(Scenarios.TOP) != topOnly) {
                continue;
            }
            for (ResolvedNode node : entry.getValue().nodes()) {
                if (node.path().isRoot()) {
                    continue;
                }
                boolean counted = withData ? !node.source().contributions().hasNoData() : node.state().standalone();
                count += counted ? 1 : 0;
            }
        }
        return count;
    }

    private static void write(String group, StringBuilder out) throws IOException {
        Path file = Path.of("target", "jointcheck", "measurement-" + group + ".tsv");
        Files.createDirectories(file.getParent());
        Files.writeString(file, out.toString(), StandardCharsets.UTF_8);
    }
}
