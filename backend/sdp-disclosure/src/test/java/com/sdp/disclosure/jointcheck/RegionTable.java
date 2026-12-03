package com.sdp.disclosure.jointcheck;

import com.sdp.disclosure.CellContributions;
import com.sdp.disclosure.rollup.NodePath;
import com.sdp.disclosure.rollup.RegionHierarchy;
import com.sdp.disclosure.rollup.ResolvedNode;
import com.sdp.disclosure.rollup.ResolvedTree;
import com.sdp.disclosure.rollup.RollupNode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * “地区 × 品名以下成员”整张表的模型（一个品名、一个整周期、一个度量、一种地区口径）。
 *
 * <p>最小的数据块是“最下级地区 × 最细成员”。各级地区的树判定以后，发布出来的每个数都是若干个数据块之和：
 * 单独显示的格子、每组的“其他（合并披露）”、已上卷的那一行、品名的合计。把它们列成等式交给 {@link LinearAudit}。
 *
 * <p>原型的限制（正式实现要处理，设计文档里写了怎么处理）：各地区的树形状相同；没有“落不到下一级成员头上的数据”；
 * 上级地区的数据全部落在它的下级地区里。不满足时直接报错，不悄悄算。
 */
final class RegionTable {

    private final String top;
    private final Map<String, String> parentOf = new HashMap<>();
    private final List<String> leafRegions = new ArrayList<>();
    private final Map<String, int[]> leafRegionsOf = new TreeMap<>();
    private final List<NodePath> leaves = new ArrayList<>();
    private final Map<NodePath, int[]> leavesUnder = new LinkedHashMap<>();
    private final List<CellContributions> atoms = new ArrayList<>();

    private RegionTable(RegionHierarchy hierarchy, String top, Map<String, RollupNode> trees) {
        this.top = top;
        collectLeaves(trees.get(top), NodePath.root());
        collectRegions(hierarchy, top, trees);
        for (String region : leafRegions) {
            requireNoResidual(trees.get(region));
            for (NodePath leaf : leaves) {
                atoms.add(find(trees.get(region), leaf));
            }
        }
        for (int leaf = 0; leaf < leaves.size(); leaf++) {
            List<CellContributions> parts = new ArrayList<>();
            for (int region = 0; region < leafRegions.size(); region++) {
                parts.add(atoms.get(atom(region, leaf)));
            }
            if (!CellContributions.combine(parts).equals(find(trees.get(top), leaves.get(leaf)))) {
                throw new IllegalArgumentException("最上级地区的数据要全部落在最下级地区里：" + leaves.get(leaf));
            }
        }
    }

    static RegionTable of(RegionHierarchy hierarchy, String top, Map<String, RollupNode> trees) {
        return new RegionTable(hierarchy, top, trees);
    }

    private int[] collectLeaves(RollupNode node, NodePath path) {
        List<Integer> own = new ArrayList<>();
        if (node.isLeaf()) {
            own.add(leaves.size());
            leaves.add(path);
        } else {
            for (RollupNode child : node.children()) {
                for (int leaf : collectLeaves(child, path.child(child.key()))) {
                    own.add(leaf);
                }
            }
        }
        int[] array = CrossTable.toArray(own);
        leavesUnder.put(path, array);
        return array;
    }

    private int[] collectRegions(RegionHierarchy hierarchy, String region, Map<String, RollupNode> trees) {
        List<Integer> own = new ArrayList<>();
        for (String child : hierarchy.children(region)) {
            if (trees.containsKey(child)) {
                if (parentOf.put(child, region) != null) {
                    throw new IllegalArgumentException("原型只处理一个地区只有一个上级的情形：" + child);
                }
                for (int leaf : collectRegions(hierarchy, child, trees)) {
                    own.add(leaf);
                }
            }
        }
        if (own.isEmpty()) {
            own.add(leafRegions.size());
            leafRegions.add(region);
        }
        int[] array = CrossTable.toArray(own);
        leafRegionsOf.put(region, array);
        return array;
    }

    private static void requireNoResidual(RollupNode node) {
        if (node.residual() != null && !node.residual().hasNoData()) {
            throw new IllegalArgumentException("原型不处理落不到下一级成员头上的数据：" + node.key());
        }
        for (RollupNode child : node.children()) {
            requireNoResidual(child);
        }
    }

    private static CellContributions find(RollupNode root, NodePath path) {
        RollupNode node = root;
        for (String key : path.keys()) {
            RollupNode next = null;
            for (RollupNode child : node.children()) {
                if (child.key().equals(key)) {
                    next = child;
                    break;
                }
            }
            if (next == null) {
                throw new IllegalArgumentException("原型要求各地区的树形状相同，缺少：" + path);
            }
            node = next;
        }
        return node.contributions();
    }

    int atom(int leafRegion, int leaf) {
        return leafRegion * leaves.size() + leaf;
    }

    int leafRegionOfAtom(int atom) {
        return atom / leaves.size();
    }

    int leafOfAtom(int atom) {
        return atom % leaves.size();
    }

    String top() {
        return top;
    }

    String parentOf(String region) {
        return parentOf.get(region);
    }

    int[] leafRegionsOf(String region) {
        return leafRegionsOf.get(region);
    }

    int[] leavesUnder(NodePath path) {
        return leavesUnder.get(path);
    }

    int atomCount() {
        return atoms.size();
    }

    CellContributions atomData(int atom) {
        return atoms.get(atom);
    }

    /** 一个地区的一个格子包含的数据块。zerosKnown 为真时不含没有数据的。 */
    int[] atomsOf(String region, int[] leafIndexes, boolean zerosKnown) {
        List<Integer> own = new ArrayList<>();
        for (int leafRegion : leafRegionsOf.get(region)) {
            for (int leaf : leafIndexes) {
                int atom = atom(leafRegion, leaf);
                if (!zerosKnown || !atoms.get(atom).hasNoData()) {
                    own.add(atom);
                }
            }
        }
        return CrossTable.toArray(own);
    }

    /**
     * 发布的数列成的等式。
     *
     * @param resolved        各地区判定以后的树
     * @param zerosKnown      为真：假定厂家知道哪些数据块没有数据（从严）；为假：没有数据的数据块也是未知数
     * @param detailOnlyAtTop 为真：品名以下的数只出最上级地区的，其余地区只出品名合计（做法 A）
     */
    List<int[]> equations(Map<String, ResolvedTree> resolved, boolean zerosKnown, boolean detailOnlyAtTop) {
        List<int[]> equations = new ArrayList<>();
        for (Map.Entry<String, ResolvedTree> entry : new TreeMap<>(resolved).entrySet()) {
            String region = entry.getKey();
            ResolvedTree tree = entry.getValue();
            boolean detail = !detailOnlyAtTop || region.equals(top);
            for (ResolvedNode node : tree.nodes()) {
                if (!node.state().standalone() || (!node.path().isRoot() && !detail)) {
                    continue;
                }
                add(equations, atomsOf(region, leavesUnder.get(node.path()), zerosKnown));
                if (detail && node.other().isPresent()) {
                    List<Integer> merged = new ArrayList<>();
                    for (RollupNode child : node.source().children()) {
                        NodePath childPath = node.path().child(child.key());
                        if (!tree.isStandalone(childPath)) {
                            for (int leaf : leavesUnder.get(childPath)) {
                                merged.add(leaf);
                            }
                        }
                    }
                    add(equations, atomsOf(region, CrossTable.toArray(merged), zerosKnown));
                }
            }
        }
        return equations;
    }

    LinearAudit.Analysis analyze(Map<String, ResolvedTree> resolved, boolean zerosKnown, boolean detailOnlyAtTop) {
        return LinearAudit.analyze(atoms, equations(resolved, zerosKnown, detailOnlyAtTop));
    }

    /** 最上级地区以外、品名以下没有单独显示而有数据的格子（PV-130 第一句要保护的对象）。 */
    List<int[]> hiddenCells(Map<String, ResolvedTree> resolved) {
        List<int[]> cells = new ArrayList<>();
        for (Map.Entry<String, ResolvedTree> entry : new TreeMap<>(resolved).entrySet()) {
            for (ResolvedNode node : entry.getValue().nodes()) {
                if (node.path().isRoot() || node.state().standalone()
                        || node.source().contributions().hasNoData()) {
                    continue;
                }
                cells.add(atomsOf(entry.getKey(), leavesUnder.get(node.path()), true));
            }
        }
        return cells;
    }

    private static void add(List<int[]> equations, int[] equation) {
        if (equation.length > 0) {
            equations.add(equation);
        }
    }
}
