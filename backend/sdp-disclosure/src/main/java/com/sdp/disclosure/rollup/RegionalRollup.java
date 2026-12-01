package com.sdp.disclosure.rollup;

import com.sdp.disclosure.CellContributions;
import com.sdp.disclosure.DisclosureKernel;
import com.sdp.disclosure.Measure;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * 上下级地区之间的追加屏蔽（PRD 08 第 1.1 节第 9a 步、第 1.7 节，PV-132），以及它和时间方向合在一起时的处理
 * （第 11 步，PV-127、PV-133）。
 *
 * <p>对象是品名以下的每一个格子（树里品名以下的每个节点）；品名一级的地区行不归这里，仍按第 9 步合并为
 * “其他（合并披露）”（{@link SiblingGroup#resolveSupplementary}）。销量和库存、按仓库所在地和按流向地，
 * 各是各的一组树，各调一次（PV-05）。
 *
 * <p>规则，对每一对“上级地区、它的全部直接下级”，先上后下：
 * <ol>
 *   <li>上级的这个格子不单独显示（不论什么原因）：各下级的这个格子都不单独显示，否则把下级加起来又能得到它。
 *       PRD 只写了上级是被追加隐藏的情形；这里照原型，对上级不可见的各种情形一律这样做〔自行决定：从严〕。</li>
 *   <li>上级的这个格子单独显示：算“上级的数减去各可见下级的数”（按企业相减，{@link CellContributions#minus}）。
 *       差里没有任何企业的数据，不用处理。否则差要重新聚合以后满足 k 和优势度，并且被隐藏的有数据的下级不能正好只有一个
 *       （只有一个时差出来的就是它；照原型，〔自行决定：从严〕）。不满足，就把这个格子在数值最小的可见下级里也改为
 *       不单独显示，数值相同取编码小的，直到满足。下级全部隐藏了还不满足（上级的这个格子正好就是唯一那个有数据的
 *       下级的格子），上级的这个格子也改为不单独显示〔自行决定：从严，PRD 没有写这种情形〕。</li>
 *   <li>被追加隐藏的格子，在它自己的地区里当作样本不足的成员重新合并或上卷（{@link TreeRollup}），
 *       这又可能让那个地区别的格子不再单独显示，所以整个过程反复做到不再有变化为止。追加的隐藏只增不减。
 *       每追加一次，就有一个地区的一个格子从单独显示变成不单独显示，而且不会再变回来，所以追加的次数不超过
 *       各地区格子数之和；代码里按这个上界数着轮数，每次追加以后还断言那个格子确实不再单独显示，
 *       不成立就抛 {@link IllegalStateException}，不会一直转下去。</li>
 * </ol>
 *
 * <p>调用方必须把一个上级的<b>全部</b>直接下级的树都传进来，不能只传查询条件里选中的那几个（OQ-086）：
 * 没传的下级，这里只能当成“没有数据”。结果只由入参决定，相同的入参得到相同的结果。
 */
public final class RegionalRollup {

    private RegionalRollup() {
    }

    /**
     * 一个时间段（品名以下的层级是一个整周期）里各地区的判定。
     *
     * @param trees 地区编码 → 这个地区的树。各棵树是同一个品名、同一个度量、同一条路径
     * @throws IllegalArgumentException 有下级传了树而上级没有传；各棵树的品名或度量不一致
     */
    public static RegionalResult resolve(RegionHierarchy hierarchy, Map<String, RollupNode> trees,
                                         RollupParams params) {
        return resolve(hierarchy, trees, Map.of(), params);
    }

    /**
     * 一条时间序列（PV-86、PV-127）：各个时间点用同一组单独显示的格子。一个格子只要在一个时间点上不单独显示
     * （含那个时间点没有它的数据），在这个地区的整条系列里都不单独显示，并入“其他（合并披露）”或只给上一级的合计；
     * 这样改了以后各时间点重新做地区方向的检查，反复做到不再有变化为止。
     *
     * <p>品名一级不在此列：某个时间点品名整个被屏蔽时，那个时间点没有数，别的时间点品名照常显示（但品名以下各级
     * 在整条系列里都不单独显示）。
     *
     * @param periods 各时间点的“地区编码 → 树”，按时间先后
     * @return 各时间点的结果，和入参一一对应
     */
    public static List<RegionalResult> resolveSeries(RegionHierarchy hierarchy,
                                                     List<Map<String, RollupNode>> periods, RollupParams params) {
        Objects.requireNonNull(periods, "各时间点的树不能为空");
        Map<String, Set<NodePath>> common = new HashMap<>();
        List<RegionalResult> results = new ArrayList<>();
        int guard = 0;
        while (true) {
            results.clear();
            for (Map<String, RollupNode> period : periods) {
                results.add(resolve(hierarchy, period, common, params));
            }
            Map<String, Set<NodePath>> hidden = hiddenInAnyPeriod(results);
            boolean grew = false;
            for (Map.Entry<String, Set<NodePath>> entry : hidden.entrySet()) {
                grew |= common.computeIfAbsent(entry.getKey(), ignored -> new LinkedHashSet<>())
                        .addAll(entry.getValue());
            }
            if (!grew) {
                return List.copyOf(results);
            }
            guard = guardAgainstEndlessLoop(guard, results);
        }
    }

    /**
     * 跨多个整周期的范围（PV-133 第 4 点）：先逐个周期判定，一个格子只要有一个周期不单独显示，在这个范围里就不单独显示；
     * 范围的树是各周期的树按企业相加，带着这些指定不单独显示的格子重新判定，地区方向的检查在范围上再做一遍。
     *
     * @param periods 范围里每个整周期的“地区编码 → 树”
     */
    public static RangeResult resolveRange(RegionHierarchy hierarchy, List<Map<String, RollupNode>> periods,
                                           RollupParams params) {
        Objects.requireNonNull(periods, "各周期的树不能为空");
        if (periods.isEmpty()) {
            throw new IllegalArgumentException("范围里至少要有一个周期");
        }
        List<RegionalResult> perPeriod = new ArrayList<>();
        Map<String, List<RollupNode>> treesByRegion = new TreeMap<>();
        for (Map<String, RollupNode> period : periods) {
            perPeriod.add(resolve(hierarchy, period, params));
            for (Map.Entry<String, RollupNode> entry : period.entrySet()) {
                treesByRegion.computeIfAbsent(entry.getKey(), ignored -> new ArrayList<>()).add(entry.getValue());
            }
        }
        Map<String, RollupNode> combined = new TreeMap<>();
        for (Map.Entry<String, List<RollupNode>> entry : treesByRegion.entrySet()) {
            combined.put(entry.getKey(), RollupNode.combine(entry.getValue()));
        }
        RegionalResult range = resolve(hierarchy, combined, hiddenInAnyPeriod(perPeriod), params);
        return new RangeResult(List.copyOf(perPeriod), range);
    }

    /**
     * 跨周期范围的结果。
     *
     * @param periods 各个周期单独查询时的结果，和入参一一对应
     * @param range   整个范围的结果
     */
    public record RangeResult(List<RegionalResult> periods, RegionalResult range) {
    }

    static RegionalResult resolve(RegionHierarchy hierarchy, Map<String, RollupNode> trees,
                                  Map<String, Set<NodePath>> initialForced, RollupParams params) {
        Objects.requireNonNull(hierarchy, "地区的上下级关系不能为空");
        Objects.requireNonNull(trees, "各地区的树不能为空");
        Objects.requireNonNull(params, "门槛不能为空");
        requireConsistent(hierarchy, trees);

        Map<String, Set<NodePath>> forced = new HashMap<>();
        Map<String, ResolvedTree> resolved = new TreeMap<>();
        int cells = 0;
        for (Map.Entry<String, RollupNode> entry : new TreeMap<>(trees).entrySet()) {
            Set<NodePath> own = new LinkedHashSet<>(initialForced.getOrDefault(entry.getKey(), Set.of()));
            forced.put(entry.getKey(), own);
            ResolvedTree tree = TreeRollup.resolve(entry.getValue(), own, params);
            resolved.put(entry.getKey(), tree);
            cells += tree.cellPaths().size();
        }
        boolean changed = true;
        for (int pass = 0; changed; pass++) {
            if (pass > cells + 1) {
                throw new IllegalStateException("地区方向的追加屏蔽没有收敛");
            }
            changed = false;
            for (String parent : hierarchy.parentsTopDown()) {
                if (!resolved.containsKey(parent)) {
                    continue;
                }
                List<String> children = new ArrayList<>();
                for (String child : hierarchy.children(parent)) {
                    if (resolved.containsKey(child)) {
                        children.add(child);
                    }
                }
                for (NodePath cell : cellsOf(parent, children, resolved)) {
                    changed |= settle(parent, children, cell, trees, forced, resolved, params);
                }
            }
        }
        return new RegionalResult(resolved);
    }

    /** 处理一个格子在一对上下级之间的关系；有新的追加隐藏时返回 true。 */
    private static boolean settle(String parent, List<String> children, NodePath cell,
                                  Map<String, RollupNode> trees, Map<String, Set<NodePath>> forced,
                                  Map<String, ResolvedTree> resolved, RollupParams params) {
        boolean changed = false;
        if (!resolved.get(parent).isStandalone(cell)) {
            for (String child : children) {
                if (resolved.get(child).isStandalone(cell)) {
                    hide(child, cell, trees, forced, resolved, params);
                    changed = true;
                }
            }
            return changed;
        }
        CellContributions parentCell = resolved.get(parent).node(cell).orElseThrow().source().contributions();
        // 每一轮要么结束，要么让一个可见的下级变成不可见（hide 里有断言），所以最多 下级个数 + 1 轮
        for (int round = 0; round <= children.size(); round++) {
            List<String> visible = new ArrayList<>();
            List<CellContributions> visibleCells = new ArrayList<>();
            int hiddenWithData = 0;
            for (String child : children) {
                ResolvedTree tree = resolved.get(child);
                if (tree.isStandalone(cell)) {
                    visible.add(child);
                    visibleCells.add(tree.node(cell).orElseThrow().source().contributions());
                } else if (tree.node(cell).map(node -> !node.source().contributions().hasNoData()).orElse(false)) {
                    hiddenWithData++;
                }
            }
            CellContributions difference = visibleCells.isEmpty() ? parentCell
                    : parentCell.minus(CellContributions.combine(visibleCells));
            boolean safe = difference.hasNoData()
                    || (hiddenWithData != 1 && DisclosureKernel
                            .judge(DisclosureKernel.aggregate(difference), params.disclosure()).disclosable());
            if (safe) {
                return changed;
            }
            if (visible.isEmpty()) {
                // 下级已经全部隐藏还不行：上级的这个格子正好就是唯一那个有数据的下级的格子，上级也不能单独显示
                hide(parent, cell, trees, forced, resolved, params);
                return true;
            }
            hide(smallest(visible, cell, resolved), cell, trees, forced, resolved, params);
            changed = true;
        }
        throw new IllegalStateException("地区方向的追加屏蔽没有进展：上级 " + parent + " 的格子 " + cell);
    }

    /** 数值最小的可见下级；数值相同取编码小的。 */
    private static String smallest(List<String> visible, NodePath cell, Map<String, ResolvedTree> resolved) {
        String smallest = null;
        BigDecimal smallestTotal = null;
        for (String child : visible) {
            BigDecimal total = DisclosureKernel
                    .aggregate(resolved.get(child).node(cell).orElseThrow().source().contributions()).total();
            if (smallest == null || total.compareTo(smallestTotal) < 0
                    || (total.compareTo(smallestTotal) == 0 && child.compareTo(smallest) < 0)) {
                smallest = child;
                smallestTotal = total;
            }
        }
        return smallest;
    }

    private static void hide(String region, NodePath cell, Map<String, RollupNode> trees,
                             Map<String, Set<NodePath>> forced, Map<String, ResolvedTree> resolved,
                             RollupParams params) {
        boolean added = forced.get(region).add(cell);
        ResolvedTree tree = TreeRollup.resolve(trees.get(region), forced.get(region), params);
        resolved.put(region, tree);
        // 整个算法靠“指定隐藏的格子只增不减、指定以后一定不再单独显示”收敛。这一条不成立就立刻停下，
        // 不能在外面的循环里一直转
        if (!added || tree.isStandalone(cell)) {
            throw new IllegalStateException("指定不单独显示以后格子仍然单独显示：地区 " + region + " 的格子 " + cell);
        }
    }

    /** 要逐个检查的格子：上级树里品名以下的全部格子，加上只在下级树里出现的格子，顺序固定。 */
    private static Set<NodePath> cellsOf(String parent, List<String> children, Map<String, ResolvedTree> resolved) {
        Set<NodePath> cells = new LinkedHashSet<>(resolved.get(parent).cellPaths());
        for (String child : children) {
            cells.addAll(resolved.get(child).cellPaths());
        }
        return cells;
    }

    /** 各地区在任何一个时间点上没有单独显示的格子；某个时间点整个地区没有数据的，那个地区的格子全算。 */
    private static Map<String, Set<NodePath>> hiddenInAnyPeriod(List<RegionalResult> periods) {
        Map<String, Set<NodePath>> universe = new TreeMap<>();
        for (RegionalResult period : periods) {
            for (String region : period.regions()) {
                universe.computeIfAbsent(region, ignored -> new LinkedHashSet<>())
                        .addAll(period.tree(region).orElseThrow().cellPaths());
            }
        }
        Map<String, Set<NodePath>> hidden = new TreeMap<>();
        for (Map.Entry<String, Set<NodePath>> entry : universe.entrySet()) {
            Set<NodePath> own = new LinkedHashSet<>();
            for (NodePath cell : entry.getValue()) {
                for (RegionalResult period : periods) {
                    if (!period.isStandalone(entry.getKey(), cell)) {
                        own.add(cell);
                        break;
                    }
                }
            }
            hidden.put(entry.getKey(), own);
        }
        return hidden;
    }

    private static int guardAgainstEndlessLoop(int rounds, List<RegionalResult> results) {
        int cells = 0;
        for (RegionalResult result : results) {
            for (String region : result.regions()) {
                cells += result.tree(region).orElseThrow().cellPaths().size();
            }
        }
        if (rounds > cells + 1) {
            throw new IllegalStateException("时间序列的统一没有收敛");
        }
        return rounds + 1;
    }

    private static void requireConsistent(RegionHierarchy hierarchy, Map<String, RollupNode> trees) {
        String product = null;
        Measure measure = null;
        for (Map.Entry<String, RollupNode> entry : trees.entrySet()) {
            Objects.requireNonNull(entry.getKey(), "地区的编码不能为空");
            RollupNode tree = Objects.requireNonNull(entry.getValue(), "地区的树不能为空");
            if (product == null) {
                product = tree.key();
                measure = tree.contributions().measure();
            } else if (!product.equals(tree.key()) || !measure.equals(tree.contributions().measure())) {
                throw new IllegalArgumentException("各地区的树要是同一个品名、同一个度量：销量和库存、吨位和数量各调一次");
            }
        }
        Set<String> missing = new TreeSet<>();
        for (String parent : hierarchy.parentsTopDown()) {
            if (trees.containsKey(parent)) {
                continue;
            }
            for (String child : hierarchy.children(parent)) {
                if (trees.containsKey(child)) {
                    missing.add(parent);
                }
            }
        }
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException("下级地区传了树，上级地区也要传：" + missing);
        }
    }
}
