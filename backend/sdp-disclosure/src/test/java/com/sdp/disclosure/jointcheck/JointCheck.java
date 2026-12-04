package com.sdp.disclosure.jointcheck;

import com.sdp.disclosure.CellContributions;
import com.sdp.disclosure.DisclosureKernel;
import com.sdp.disclosure.rollup.GroupMember;
import com.sdp.disclosure.rollup.NodePath;
import com.sdp.disclosure.rollup.RegionHierarchy;
import com.sdp.disclosure.rollup.ResolvedNode;
import com.sdp.disclosure.rollup.ResolvedTree;
import com.sdp.disclosure.rollup.RollupNode;
import com.sdp.disclosure.rollup.RollupParams;
import com.sdp.disclosure.rollup.SiblingGroup;
import com.sdp.disclosure.rollup.TreeRollup;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * 整张表联立检查的原型（T-M4-19 的试算用，不是正式实现）：在逐对追加屏蔽之上，把整张表发布的数放在一起检查，
 * 能加减出不够门槛的合计就在下级地区里继续隐藏，直到查不出来。
 *
 * <p>做法：
 * <ol>
 *   <li>品名一级先做：各地区的品名合计照第 9 步在地区线上做补充屏蔽，品名合计不显示的地区品名以下都不显示；</li>
 *   <li>带着已经指定隐藏的格子做一遍逐对追加屏蔽（{@link PairwiseReplica}，全国的格子不动）；</li>
 *   <li>把结果列成等式做联立检查（{@link LinearAudit}）；</li>
 *   <li>查出的问题里，去掉“品名以下只出全国的、各地区只出品名合计”（做法 A）时就已经能算出来的——那不是分地区的
 *       规格明细带来的，在这里修不了，单独报；</li>
 *   <li>剩下的每个问题，在和它同一行或同一列上的可见的下级地区格子里挑一个指定不单独显示：先挑并进去以后这个合计
 *       就满足门槛的，其中数值最小的；没有这样的格子时挑数值最大的。挑了以后先验一下：隐藏了它，这一组是不是照样
 *       能加减出来；照样能就换下一个（最多试 24 个）；都没有用，这张表走退路。回到第 2 步。</li>
 * </ol>
 * 指定隐藏的格子只增不减，所以一定会停。联立检查查不完（超过节点数上限）、或者挑不出可以隐藏的格子、或者轮数
 * 超过上限时走退路：把下级地区品名以下的格子全部隐藏，那就是做法 A。
 * 每一步的选择只由数据决定（数值、地区编码、路径），同样的输入结果相同。
 */
final class JointCheck {

    private JointCheck() {
    }

    /**
     * @param zerosKnown   假定厂家知道哪些数据块没有数据（从严）
     * @param protectCells 够门槛的格子被隐藏以后能被唯一算出来，也算问题（PV-130 第一句的字面）
     * @param nodeCap      联立检查每一块搜索的节点数上限，超过按不通过处理
     * @param maxRounds    修补的轮数上限，超过就退到做法 A
     * @param exhaustive   为真时把能加减出来的集合全部列一遍再判（小表上对照用，大表上走不完）
     * @param budgetMillis 试算用的时间上限，超过就抛 {@link OverBudget}；0 表示不限。只为了试算不占着机器，
     *                     正式实现不能按时间截断（那样同样的输入结果会不同），只能用轮数和节点数
     * @param keepPairwiseHidden 逐对追加屏蔽（第一轮）没有单独显示的格子，以后各轮一律保持隐藏
     *                     （业务方 2026-12-03 14:58 UTC 定的）。这样最后显示的格子一定是逐对追加屏蔽以后显示的格子的子集
     */
    record Options(boolean zerosKnown, boolean protectCells, long nodeCap, int maxRounds, long budgetMillis,
                   boolean exhaustive, boolean keepPairwiseHidden) {

        Options(boolean zerosKnown, boolean protectCells, long nodeCap, int maxRounds, long budgetMillis,
                boolean exhaustive) {
            this(zerosKnown, protectCells, nodeCap, maxRounds, budgetMillis, exhaustive, false);
        }

        /** 默认只找不够门槛的集合（{@link LinearAudit.Analysis#findFailing}）。 */
        Options(boolean zerosKnown, boolean protectCells, long nodeCap, int maxRounds, long budgetMillis) {
            this(zerosKnown, protectCells, nodeCap, maxRounds, budgetMillis, false, false);
        }

        static Options strict() {
            return new Options(true, false, 2_000_000, 2_000, 0);
        }

        /** 耗时试算用的：从严口径，逐对追加屏蔽隐藏的格子保持隐藏。 */
        static Options timing(long nodeCap, int maxRounds, long budgetMillis) {
            return new Options(true, false, nodeCap, maxRounds, budgetMillis, false, true);
        }
    }

    /** 走退路的原因。 */
    static final String UNFINISHED = "查不完";
    static final String UNREPAIRABLE = "修不动";
    static final String TOO_MANY_ROUNDS = "轮数超过上限";

    /** 一个问题最多试几个格子。 */
    private static final int TRIES = 24;

    /** 不为空时，每一轮往里记一行耗时和规模（只给试算看哪里慢用）。 */
    static List<String> trace;

    /** 试算超过了时间上限。 */
    static final class OverBudget extends RuntimeException {
        private static final long serialVersionUID = 1L;

        OverBudget(String message) {
            super(message);
        }
    }

    /** 走了退路，但是退路以后的那一次复查查不完（等式组太大，或者搜索超过节点数上限）。带着退路以后的结果。 */
    static final class FallbackUnchecked extends IllegalStateException {
        private static final long serialVersionUID = 1L;

        private final transient Outcome outcome;

        FallbackUnchecked(Outcome outcome) {
            super("退到做法 A 以后的复查查不完");
            this.outcome = outcome;
        }

        Outcome outcome() {
            return outcome;
        }
    }

    /**
     * @param resolved         各地区最后的结果
     * @param rounds           做了几轮“逐对追加屏蔽 + 联立检查”
     * @param hides            联立检查指定隐藏的格子数（不含逐对追加屏蔽自己隐藏的）
     * @param fellBack         退到了做法 A（下级地区品名以下全部隐藏）
     * @param inherent         做法 A 本身就能算出来的不够门槛的合计（没有修）
     * @param firstRoundIssues 第一轮（只做逐对追加屏蔽）联立检查查出的、不属于做法 A 本身的问题数
     * @param nodes            各轮联立检查搜索的节点数之和
     * @param largestComponent 各轮里最大的一块有多少个未知类
     * @param fallbackReason   走退路的原因（{@link #UNFINISHED}、{@link #UNREPAIRABLE}、{@link #TOO_MANY_ROUNDS}）；没有走退路是 null
     * @param shownFirstRound  第一轮（只做逐对追加屏蔽）以后，最上级地区以外单独显示的格子数（不含各地区的根）
     * @param phaseMillis      各段的耗时：逐对追加屏蔽、列等式和行化简、搜索、挑格子时的试算（只给试算看哪里慢用）
     */
    record Outcome(Map<String, ResolvedTree> resolved, int rounds, int hides, boolean fellBack,
                   List<LinearAudit.Finding> inherent, int firstRoundIssues, long nodes, int largestComponent,
                   String fallbackReason, int shownFirstRound, long[] phaseMillis) {
    }

    static Outcome run(RegionHierarchy hierarchy, String top, Map<String, RollupNode> trees, RollupParams params,
                       Options options) {
        long previousDeadline = LinearAudit.deadlineNanos;
        if (options.budgetMillis() > 0) {
            LinearAudit.deadlineNanos = System.nanoTime() + options.budgetMillis() * 1_000_000;
        }
        try {
            return runWithinBudget(hierarchy, top, trees, params, options);
        } finally {
            LinearAudit.deadlineNanos = previousDeadline;
        }
    }

    private static Outcome runWithinBudget(RegionHierarchy hierarchy, String top, Map<String, RollupNode> trees,
                                           RollupParams params, Options options) {
        RegionTable table = RegionTable.of(hierarchy, top, trees);
        Map<String, Set<NodePath>> forced = productLevel(hierarchy, top, trees, params);
        // 做法 A 的等式组只在查出问题时才用得到（看这个问题是不是做法 A 本身就有的），用到时再列。
        // 大表上它自己就可能大到做不了行化简，那时按查不完处理
        Map<String, ResolvedTree> approachATrees = approachA(trees, forced, params);
        LinearAudit.Analysis approachA = null;
        boolean fellBack = false;
        int hides = 0;
        int firstRoundIssues = -1;
        long nodes = 0;
        int largest = 0;
        String fallbackReason = null;
        int shownFirstRound = -1;
        long[] phaseMillis = new long[4];
        long started = System.nanoTime();
        for (int round = 1; ; round++) {
            if (options.budgetMillis() > 0 && (System.nanoTime() - started) / 1_000_000 > options.budgetMillis()) {
                throw new OverBudget("第 " + round + " 轮时超过了试算的时间上限，已指定隐藏 " + hides + " 个格子");
            }
            long t0 = System.nanoTime();
            Map<String, ResolvedTree> resolved = PairwiseReplica.resolve(hierarchy, trees, forced, params, top);
            phaseMillis[0] += (System.nanoTime() - t0) / 1_000_000;
            if (round == 1) {
                shownFirstRound = 0;
                for (Map.Entry<String, ResolvedTree> entry : resolved.entrySet()) {
                    if (entry.getKey().equals(top)) {
                        continue;
                    }
                    for (ResolvedNode node : entry.getValue().nodes()) {
                        if (node.path().isRoot()) {
                            continue;
                        }
                        if (node.state().standalone()) {
                            shownFirstRound++;
                        } else if (options.keepPairwiseHidden() && !node.source().contributions().hasNoData()) {
                            forced.get(entry.getKey()).add(node.path());
                        }
                    }
                }
            }
            List<LinearAudit.Finding> inherent = new ArrayList<>();
            List<LinearAudit.Finding> issues = new ArrayList<>();
            boolean tooHard = false;
            try {
                long t1 = System.nanoTime();
                LinearAudit.Analysis analysis = table.analyze(resolved, options.zerosKnown(), false);
                long t2 = System.nanoTime();
                phaseMillis[1] += (t2 - t1) / 1_000_000;
                largest = Math.max(largest, analysis.largestComponent());
                List<int[]> protect = options.protectCells() ? table.hiddenCells(resolved) : List.of();
                LinearAudit.Report report = options.exhaustive()
                        ? analysis.enumerate(params.disclosure(), protect, options.nodeCap(), false)
                        : analysis.findFailing(params.disclosure(), protect, options.nodeCap());
                nodes += report.nodes();
                phaseMillis[2] += (System.nanoTime() - t2) / 1_000_000;
                if (trace != null) {
                    trace.add("第 " + round + " 轮：逐对 " + (t1 - t0) / 1_000_000 + " ms，列等式和行化简 "
                            + (t2 - t1) / 1_000_000 + " ms，搜索 " + (System.nanoTime() - t2) / 1_000_000 + " ms；"
                            + analysis.componentCount() + " 块，最大一块 " + analysis.largestComponent()
                            + " 个类；搜索节点 " + report.nodes() + "，查出 " + report.findings().size() + " 处；企业数少的搜索累计 "
                            + LinearAudit.fewNodes + " 节点 " + LinearAudit.fewSets + " 个集合，优势度的搜索累计 "
                            + LinearAudit.dominatedNodes + " 节点 " + LinearAudit.dominatedSets + " 个集合");
                }
                for (LinearAudit.Finding finding : report.findings()) {
                    if (finding.kind() != LinearAudit.Kind.NOT_FINISHED && approachA == null) {
                        approachA = table.analyze(approachATrees, options.zerosKnown(), true);
                    }
                    if (finding.kind() != LinearAudit.Kind.NOT_FINISHED
                            && approachA.isDeterminable(finding.unknowns())) {
                        if (finding.kind() == LinearAudit.Kind.BELOW_THRESHOLD) {
                            inherent.add(finding);
                        }
                    } else {
                        issues.add(finding);
                    }
                }
            } catch (LinearAudit.TooHard e) {
                tooHard = true;
            }
            if (firstRoundIssues < 0) {
                firstRoundIssues = tooHard ? Integer.MAX_VALUE : issues.size();
            }
            if (!tooHard && issues.isEmpty()) {
                return new Outcome(resolved, round, hides, fellBack, inherent, firstRoundIssues, nodes, largest,
                        fallbackReason, shownFirstRound, phaseMillis);
            }
            boolean unfinished = tooHard;
            boolean onlyUnfinished = true;
            for (LinearAudit.Finding finding : issues) {
                unfinished |= finding.kind() == LinearAudit.Kind.NOT_FINISHED;
                onlyUnfinished &= finding.kind() == LinearAudit.Kind.NOT_FINISHED;
            }
            if (fellBack && onlyUnfinished) {
                // 退路以后的这一次复查自己也查不完（设计第 6.3 节末尾登记过、原型没有处理的情形）
                throw new FallbackUnchecked(new Outcome(resolved, round, hides, true, inherent, firstRoundIssues,
                        nodes, largest, fallbackReason, shownFirstRound, phaseMillis));
            }
            if (fellBack) {
                throw new IllegalStateException("退到做法 A 以后仍然查出问题：" + issues);
            }
            int added = 0;
            String reason = unfinished ? UNFINISHED : round >= options.maxRounds() ? TOO_MANY_ROUNDS : UNREPAIRABLE;
            long t3 = System.nanoTime();
            // 查不完的不一格一格试：直接走退路。查不完是按节点数判的，同样的输入每次都一样
            if (!unfinished && round < options.maxRounds()) {
                Set<Integer> touched = new HashSet<>();
                for (LinearAudit.Finding finding : issues) {
                    boolean overlaps = false;
                    for (int atom : finding.unknowns()) {
                        overlaps |= touched.contains(atom);
                    }
                    if (overlaps) {
                        continue;
                    }
                    CellContributions sum = finding.kind() == LinearAudit.Kind.BELOW_THRESHOLD
                            ? CellContributions.combine(dataOf(table, finding.unknowns())) : null;
                    List<Candidate> ranked = rank(table, resolved, finding.unknowns(), sum, params);
                    Candidate candidate = null;
                    int tried = 0;
                    for (Candidate one : ranked) {
                        if (!one.related() || tried >= TRIES || !forced.get(one.region()).add(one.path())) {
                            continue;
                        }
                        if (LinearAudit.deadlineNanos != 0 && System.nanoTime() > LinearAudit.deadlineNanos) {
                            throw new OverBudget("第 " + round + " 轮挑格子时超过了试算的时间上限，已指定隐藏 " + hides + " 个格子");
                        }
                        tried++;
                        // 隐藏了它以后，这一组还照样能加减出来的话，等于白隐藏：换下一个
                        if (!stillDeterminable(table, hierarchy, trees, forced, params, top, options,
                                finding.unknowns())) {
                            candidate = one;
                            break;
                        }
                        forced.get(one.region()).remove(one.path());
                    }
                    if (trace != null && added < 2) {
                        CellContributions all = CellContributions.combine(dataOf(table, finding.unknowns()));
                        Set<Integer> regions = new HashSet<>();
                        Set<Integer> leaves = new HashSet<>();
                        Map<Long, BigDecimal> byEnterprise = new HashMap<>();
                        for (int atom : finding.unknowns()) {
                            regions.add(table.leafRegionOfAtom(atom));
                            leaves.add(table.leafOfAtom(atom));
                            Ledger.detail(table.atomData(atom)).forEach((id, amount) ->
                                    byEnterprise.merge(id, amount, BigDecimal::add));
                        }
                        BigDecimal largest1 = BigDecimal.ZERO;
                        for (BigDecimal amount : byEnterprise.values()) {
                            largest1 = largest1.max(amount);
                        }
                        trace.add("    问题：" + finding.unknowns().length + " 个数据块，跨 " + regions.size() + " 个最下级地区、"
                                + leaves.size() + " 个最细成员，合计 " + DisclosureKernel.aggregate(all).total()
                                + "，" + byEnterprise.size() + " 家企业，最大一家 " + largest1 + "；试了 " + tried
                                + " 个格子，挑的格子：" + (candidate == null ? "挑不出" : candidate.region() + " "
                                + candidate.path() + " 数值 " + candidate.total()
                                + (candidate.related() ? "，同一行或同一列" : "，不相关")
                                + (candidate.fixes() ? "，并进去就满足门槛" : "，并进去还不满足")));
                    }
                    if (candidate == null) {
                        // 试过的格子隐藏了都没有用（或者没有可试的）：这个问题修不动，这张表走退路
                        added = 0;
                        break;
                    }
                    added++;
                    for (int atom : finding.unknowns()) {
                        touched.add(atom);
                    }
                }
            }
            hides += added;
            phaseMillis[3] += (System.nanoTime() - t3) / 1_000_000;
            if (added == 0) {
                // 退路：下级地区品名以下全部隐藏
                fellBack = true;
                fallbackReason = reason;
                for (Map.Entry<String, RollupNode> entry : trees.entrySet()) {
                    if (entry.getKey().equals(top)) {
                        continue;
                    }
                    for (RollupNode child : entry.getValue().children()) {
                        forced.get(entry.getKey()).add(NodePath.root().child(child.key()));
                    }
                }
            }
        }
    }

    /**
     * 品名一级的地区线：每个上级地区下面各下级地区的品名合计，照 PRD 08 第 1.1 节第 9 步做补充屏蔽
     * （现有的 {@link SiblingGroup#resolveSupplementary}）。品名合计不显示的地区，品名以下也都不显示，它的下级地区也一样。
     *
     * @return 各地区一开始就指定不单独显示的格子：品名合计不显示的地区是“品名自己”，其余地区是空的
     */
    static Map<String, Set<NodePath>> productLevel(RegionHierarchy hierarchy, String top,
                                                   Map<String, RollupNode> trees, RollupParams params) {
        Map<String, Set<NodePath>> forced = new HashMap<>();
        for (String region : trees.keySet()) {
            forced.put(region, new LinkedHashSet<>());
        }
        if (LinearAudit.belowThreshold(trees.get(top).contributions(), params.disclosure())
                || trees.get(top).contributions().hasNoData()) {
            forced.get(top).add(NodePath.root());
        }
        for (String parent : hierarchy.parentsTopDown()) {
            if (!trees.containsKey(parent)) {
                continue;
            }
            List<GroupMember> members = new ArrayList<>();
            for (String child : hierarchy.children(parent)) {
                if (trees.containsKey(child)) {
                    members.add(new GroupMember(child, members.size(), trees.get(child).contributions()));
                }
            }
            Set<String> shown = new HashSet<>();
            if (!forced.get(parent).contains(NodePath.root())) {
                shown.addAll(SiblingGroup.resolveSupplementary(members, null, Set.of(), params.disclosure())
                        .standalone());
            }
            for (GroupMember member : members) {
                if (!shown.contains(member.key())) {
                    forced.get(member.key()).add(NodePath.root());
                }
            }
        }
        return forced;
    }

    /** 做法 A 下各地区的结果：各地区单独判定（品名一级的地区线已经处理过），品名以下只有最上级地区的会发布。 */
    static Map<String, ResolvedTree> approachA(Map<String, RollupNode> trees, Map<String, Set<NodePath>> forced,
                                               RollupParams params) {
        Map<String, ResolvedTree> alone = new TreeMap<>();
        for (Map.Entry<String, RollupNode> entry : trees.entrySet()) {
            alone.put(entry.getKey(), TreeRollup.resolve(entry.getValue(), forced.get(entry.getKey()), params));
        }
        return alone;
    }

    private record Candidate(String region, NodePath path, BigDecimal total, boolean related, boolean fixes) {
    }

    private static List<CellContributions> dataOf(RegionTable table, int[] atoms) {
        List<CellContributions> data = new ArrayList<>(atoms.length);
        for (int atom : atoms) {
            data.add(table.atomData(atom));
        }
        return data;
    }

    /**
     * 下级地区里可见的格子，按隐藏的先后排好。和这个问题同一行、同一列的在前；其中“并进去以后这个合计就满足门槛”的在前，
     * 这样的格子按数值从小到大；其余的按数值从大到小（离满足门槛最近）。数值相同按地区编码、路径。
     *
     * @param sum 这个问题的合计；为 null 时不看“并进去以后满不满足”，都按从小到大
     */
    private static List<Candidate> rank(RegionTable table, Map<String, ResolvedTree> resolved, int[] atoms,
                                        CellContributions sum, RollupParams params) {
        Set<Integer> regionsOfIssue = new HashSet<>();
        Set<Integer> leavesOfIssue = new HashSet<>();
        for (int atom : atoms) {
            regionsOfIssue.add(table.leafRegionOfAtom(atom));
            leavesOfIssue.add(table.leafOfAtom(atom));
        }
        List<Candidate> all = new ArrayList<>();
        for (Map.Entry<String, ResolvedTree> entry : resolved.entrySet()) {
            String region = entry.getKey();
            if (region.equals(table.top())) {
                continue;
            }
            boolean sameRegion = intersects(table.leafRegionsOf(region), regionsOfIssue);
            boolean siblingRegion = !sameRegion
                    && intersects(table.leafRegionsOf(table.parentOf(region)), regionsOfIssue);
            for (ResolvedNode node : entry.getValue().nodes()) {
                if (node.path().isRoot() || !node.state().standalone()) {
                    continue;
                }
                boolean related = sameRegion
                        ? intersects(table.leavesUnder(node.path().parent()), leavesOfIssue)
                        : siblingRegion && intersects(table.leavesUnder(node.path()), leavesOfIssue);
                CellContributions own = node.source().contributions();
                boolean fixes = sum == null || (related && !LinearAudit.belowThreshold(
                        CellContributions.combine(List.of(sum, own)), params.disclosure()));
                all.add(new Candidate(region, node.path(), DisclosureKernel.aggregate(own).total(), related, fixes));
            }
        }
        all.sort((one, other) -> better(one, other) ? -1 : better(other, one) ? 1 : 0);
        return all;
    }

    /** 带着现在指定隐藏的格子重新做一遍逐对追加屏蔽，看这一组数据块是不是照样能加减出来。算不了的当作照样能。 */
    private static boolean stillDeterminable(RegionTable table, RegionHierarchy hierarchy,
                                             Map<String, RollupNode> trees, Map<String, Set<NodePath>> forced,
                                             RollupParams params, String top, Options options, int[] atoms) {
        try {
            Map<String, ResolvedTree> resolved = PairwiseReplica.resolve(hierarchy, trees, forced, params, top);
            return table.analyze(resolved, options.zerosKnown(), false).isDeterminable(atoms);
        } catch (LinearAudit.TooHard e) {
            return true;
        }
    }

    private static boolean better(Candidate one, Candidate other) {
        if (one.related() != other.related()) {
            return one.related();
        }
        if (one.fixes() != other.fixes()) {
            return one.fixes();
        }
        int byTotal = one.total().compareTo(other.total());
        if (byTotal != 0) {
            return one.fixes() ? byTotal < 0 : byTotal > 0;
        }
        int byRegion = one.region().compareTo(other.region());
        if (byRegion != 0) {
            return byRegion < 0;
        }
        return one.path().toString().compareTo(other.path().toString()) < 0;
    }

    private static boolean intersects(int[] values, Set<Integer> set) {
        for (int value : values) {
            if (set.contains(value)) {
                return true;
            }
        }
        return false;
    }
}
