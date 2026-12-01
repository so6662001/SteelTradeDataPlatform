package com.sdp.disclosure.rollup;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.disclosure.CellContributions;
import com.sdp.disclosure.DisclosureKernel;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 测试里反复用的检查：站在厂家的位置，拿一棵树发布出来的全部数（各个单独显示的格子、各行的“其他”、
 * 各级合计）去减，看能不能得到不该得到的东西（PV-85、PV-130）。单链的路径上，每个没有单独显示的格子只出现在
 * “上一级 = 各可见成员 + 其他”这一个等式里，所以逐个节点检查这个等式就够了。
 *
 * <p>判定在这里重新调内核算，不看被测代码自己记下的中间结果。
 */
final class RollupInvariants {

    private RollupInvariants() {
    }

    static boolean passes(CellContributions contributions, RollupParams params) {
        return DisclosureKernel.judge(DisclosureKernel.aggregate(contributions), params.disclosure()).disclosable();
    }

    static void assertTreeIsSafe(ResolvedTree tree) {
        RollupParams params = tree.params();
        for (ResolvedNode node : tree.nodes()) {
            String where = "节点 " + node.path();
            if (!node.state().standalone()) {
                // 不单独显示的节点，下面各级都不显示，也没有合并项
                for (RollupNode child : node.source().children()) {
                    assertThat(tree.isStandalone(node.path().child(child.key()))).as(where).isFalse();
                }
                assertThat(node.other()).as(where).isEmpty();
                assertThat(node.childrenRolledUp()).as(where).isFalse();
                continue;
            }
            // 单独显示的格子自己满足门槛
            assertThat(passes(node.source().contributions(), params)).as(where + " 单独显示却不满足门槛").isTrue();
            if (node.source().isLeaf()) {
                continue;
            }
            List<CellContributions> visible = new ArrayList<>();
            int hiddenWithData = node.source().residual().hasNoData() ? 0 : 1;
            int protectedWithData = hiddenWithData;
            int hiddenCount = 0;
            for (RollupNode child : node.source().children()) {
                NodePath childPath = node.path().child(child.key());
                if (tree.isStandalone(childPath)) {
                    visible.add(child.contributions());
                    continue;
                }
                hiddenCount++;
                if (!child.contributions().hasNoData()) {
                    hiddenWithData++;
                    if (!passes(child.contributions(), params) || tree.forcedHidden().contains(childPath)) {
                        protectedWithData++;
                    }
                }
            }
            // 厂家能算出来的差：这一行的数减去下一级各个可见的格子
            CellContributions difference = visible.isEmpty() ? node.source().contributions()
                    : node.source().contributions().minus(CellContributions.combine(visible));
            if (node.childrenRolledUp()) {
                assertThat(visible).as(where + " 已上卷，下一级不应有可见的格子").isEmpty();
                assertThat(node.other()).as(where).isEmpty();
                continue;
            }
            if (hiddenCount == 0 && node.source().residual().hasNoData()) {
                assertThat(node.other()).as(where).isEmpty();
                assertThat(difference.hasNoData()).as(where).isTrue();
                continue;
            }
            assertThat(node.other()).as(where + " 有不单独显示的成员，应当有合并项").isPresent();
            assertThat(node.other().orElseThrow()).as(where + " 合并项应当正好是差出来的那个数").isEqualTo(difference);
            assertThat(passes(difference, params)).as(where + " 差出来的数不满足门槛").isTrue();
            if (protectedWithData > 0) {
                assertThat(hiddenWithData).as(where + " 差出来的数只来自一个成员").isGreaterThanOrEqualTo(2);
            }
            assertThat(visible.size()).as(where + " 可单独显示的成员少于上卷保留成员数")
                    .isGreaterThanOrEqualTo(params.minStandaloneMembers());
        }
    }

    /**
     * 上下级地区之间（PV-132）：上级地区的格子减去各可见下级的同一格子，要么是零（没有任何企业的数据），
     * 要么满足 k 和优势度；并且差出来的数不能只来自一个下级。上级不单独显示的格子，各下级也不单独显示。
     * 每个地区自己的那棵树照 {@link #assertTreeIsSafe} 检查。
     */
    static void assertRegionsAreSafe(RegionHierarchy hierarchy, RegionalResult result, RollupParams params) {
        for (String region : result.regions()) {
            assertTreeIsSafe(result.tree(region).orElseThrow());
        }
        for (String parent : hierarchy.parentsTopDown()) {
            Optional<ResolvedTree> parentTree = result.tree(parent);
            if (parentTree.isEmpty()) {
                continue;
            }
            Set<NodePath> cells = new LinkedHashSet<>(parentTree.get().cellPaths());
            for (String child : hierarchy.children(parent)) {
                result.tree(child).ifPresent(tree -> cells.addAll(tree.cellPaths()));
            }
            for (NodePath cell : cells) {
                assertParentMinusVisibleChildrenIsSafe(hierarchy, result, params, parent, cell);
            }
        }
    }

    private static void assertParentMinusVisibleChildrenIsSafe(RegionHierarchy hierarchy, RegionalResult result,
                                                               RollupParams params, String parent, NodePath cell) {
        String where = "上级 " + parent + " 的格子 " + cell;
        ResolvedTree parentTree = result.tree(parent).orElseThrow();
        if (!parentTree.isStandalone(cell)) {
            for (String child : hierarchy.children(parent)) {
                assertThat(result.isStandalone(child, cell)).as(where + " 不单独显示，下级 " + child + " 却显示").isFalse();
            }
            return;
        }
        List<CellContributions> visible = new ArrayList<>();
        int hiddenWithData = 0;
        for (String child : hierarchy.children(parent)) {
            Optional<ResolvedNode> node = result.tree(child).flatMap(tree -> tree.node(cell));
            if (node.isEmpty()) {
                continue;
            }
            if (node.get().state().standalone()) {
                visible.add(node.get().source().contributions());
            } else if (!node.get().source().contributions().hasNoData()) {
                hiddenWithData++;
            }
        }
        CellContributions whole = parentTree.node(cell).orElseThrow().source().contributions();
        CellContributions difference = visible.isEmpty() ? whole : whole.minus(CellContributions.combine(visible));
        if (difference.hasNoData()) {
            return;
        }
        assertThat(passes(difference, params)).as(where + " 减去各可见下级，差出来的数不满足 k 和优势度").isTrue();
        assertThat(hiddenWithData).as(where + " 减去各可见下级，差出来的数只来自一个下级").isNotEqualTo(1);
    }
}
