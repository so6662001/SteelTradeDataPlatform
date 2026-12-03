package com.sdp.disclosure.jointcheck;

import com.sdp.disclosure.CellContributions;
import com.sdp.disclosure.DisclosureKernel;
import com.sdp.disclosure.rollup.NodePath;
import com.sdp.disclosure.rollup.RegionHierarchy;
import com.sdp.disclosure.rollup.ResolvedTree;
import com.sdp.disclosure.rollup.RollupNode;
import com.sdp.disclosure.rollup.RollupParams;
import com.sdp.disclosure.rollup.TreeRollup;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * 逐对追加屏蔽（PV-132）的复刻。{@code RegionalRollup} 里带“一开始就指定隐藏的格子”的入口不是 public，
 * 测试包里用不了，联立检查的修补循环又要反复带着新增的隐藏格子重做逐对检查，所以照它的做法在这里另写一份；
 * {@code JointCheckTest} 逐例比对两份的结果相同。
 *
 * <p>多出来的一个开关 protectedTop：最上级地区（全国）的格子不因为下级而改成不单独显示。原版在“下级全部隐藏了还不满足”时
 * 会把上级的格子也隐藏（OQ-299 第三点）；联立检查的设计要求全国的明细不动（PRD 08 第 1.7 节），这种情形留给联立检查
 * 在下级地区里继续隐藏来解决。
 */
final class PairwiseReplica {

    private PairwiseReplica() {
    }

    /**
     * @param forced       各地区指定不单独显示的格子；会被改写：这一次追加隐藏的格子加进去
     * @param protectedTop 不许因为下级而隐藏格子的地区；传 null 就和原版完全一样
     */
    static Map<String, ResolvedTree> resolve(RegionHierarchy hierarchy, Map<String, RollupNode> trees,
                                             Map<String, Set<NodePath>> forced, RollupParams params,
                                             String protectedTop) {
        Map<String, ResolvedTree> resolved = new TreeMap<>();
        int cells = 0;
        for (Map.Entry<String, RollupNode> entry : new TreeMap<>(trees).entrySet()) {
            Set<NodePath> own = forced.computeIfAbsent(entry.getKey(), ignored -> new LinkedHashSet<>());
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
                Set<NodePath> all = new LinkedHashSet<>(resolved.get(parent).cellPaths());
                for (String child : children) {
                    all.addAll(resolved.get(child).cellPaths());
                }
                for (NodePath cell : all) {
                    changed |= settle(parent, children, cell, trees, forced, resolved, params, protectedTop);
                }
            }
        }
        return resolved;
    }

    private static boolean settle(String parent, List<String> children, NodePath cell,
                                  Map<String, RollupNode> trees, Map<String, Set<NodePath>> forced,
                                  Map<String, ResolvedTree> resolved, RollupParams params, String protectedTop) {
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
            boolean safe = difference.hasNoData() || (hiddenWithData != 1
                    && !LinearAudit.belowThreshold(difference, params.disclosure()));
            if (safe) {
                return changed;
            }
            if (visible.isEmpty()) {
                if (parent.equals(protectedTop)) {
                    return changed;
                }
                hide(parent, cell, trees, forced, resolved, params);
                return true;
            }
            hide(smallest(visible, cell, resolved), cell, trees, forced, resolved, params);
            changed = true;
        }
        throw new IllegalStateException("地区方向的追加屏蔽没有进展：上级 " + parent + " 的格子 " + cell);
    }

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
        if (!added || tree.isStandalone(cell)) {
            throw new IllegalStateException("指定不单独显示以后格子仍然单独显示：地区 " + region + " 的格子 " + cell);
        }
    }
}
