package com.sdp.disclosure.rollup;

import static com.sdp.disclosure.rollup.RollupFixtures.even;
import static com.sdp.disclosure.rollup.RollupFixtures.none;
import static com.sdp.disclosure.rollup.RollupFixtures.params;
import static com.sdp.disclosure.rollup.RollupFixtures.passes;
import static com.sdp.disclosure.rollup.RollupFixtures.sales;
import static com.sdp.disclosure.rollup.RollupFixtures.total;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.disclosure.CellContributions;
import com.sdp.disclosure.CellDisclosure;
import com.sdp.disclosure.Measure;
import com.sdp.disclosure.RoundingRule;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * 一棵树沿固定路径的判定：PRD 08 第 3.1、3.2 节，PV-121、PV-122、PV-85、PV-87、PV-88，
 * 附录 C“不分段”一组里落在合并上卷上的用例。树用管材的路径（品名 → 规格 → 规格 × 壁厚）举例，
 * 板材把规格换成厚度、壁厚换成宽度，建材是品名 → 规格段 → 规格，判定的办法相同。
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class TreeRollupTest {

    private static RollupNode wall(String key, long sortNo, CellContributions contributions) {
        return RollupNode.leaf(key, sortNo, contributions);
    }

    /** 一个各壁厚都满足门槛的规格：三个壁厚，每个 6 家，合计 base × 6 × 6。 */
    private static RollupNode healthySpec(String key, long sortNo, int base) {
        return RollupNode.branch(key, sortNo, List.of(
                wall("2.75", 10, even(1, 6, String.valueOf(base))),
                wall("3.0", 20, even(1, 6, String.valueOf(base * 2))),
                wall("3.5", 30, even(1, 6, String.valueOf(base * 3)))));
    }

    private static BigDecimal shown(CellDisclosure disclosure) {
        assertThat(disclosure).isInstanceOf(CellDisclosure.Shown.class);
        return ((CellDisclosure.Shown) disclosure).value();
    }

    private static NodeState state(ResolvedTree tree, String... keys) {
        return tree.node(NodePath.of(keys)).orElseThrow().state();
    }

    // ------------------------------------------------------------ 全部满足、品名屏蔽

    @Test
    void everythingPassing_isShownAtTheFinestLevel() {
        ResolvedTree tree = TreeRollup.resolve(RollupNode.branch("焊管", 1, List.of(
                healthySpec("DN40", 40, 10), healthySpec("DN50", 50, 20))), params());
        assertThat(tree.hiddenPaths()).isEmpty();
        assertThat(tree.nodes()).allMatch(node -> node.state() == NodeState.STANDALONE);
        assertThat(shown(tree.present(NodePath.root()))).isEqualByComparingTo("1080");
        assertThat(shown(tree.present(NodePath.of("DN50")))).isEqualByComparingTo("720");
        assertThat(shown(tree.present(NodePath.of("DN50", "3.5")))).isEqualByComparingTo("360");
        assertThat(tree.presentOther(NodePath.root())).isEmpty();
    }

    @Test
    void productBelowThreshold_isMaskedAsAWhole() {
        // 第 3.1 节第 5 步：品名级仍不满足，屏蔽
        ResolvedTree tree = TreeRollup.resolve(RollupNode.branch("焊管", 1, List.of(
                RollupNode.branch("DN50", 50, List.of(wall("3.5", 30, even(1, 4, "100")))))), params());
        assertThat(state(tree)).isEqualTo(NodeState.MASKED);
        assertThat(state(tree, "DN50")).isEqualTo(NodeState.NOT_EXPANDED);
        assertThat(state(tree, "DN50", "3.5")).isEqualTo(NodeState.NOT_EXPANDED);
        assertThat(tree.present(NodePath.root())).isSameAs(CellDisclosure.MASKED);
        assertThat(tree.present(NodePath.of("DN50", "3.5"))).isSameAs(CellDisclosure.MASKED);
        assertThat(tree.presentOther(NodePath.root())).isEmpty();
    }

    // ------------------------------------------------------------ 附录 C：不分段

    @Test
    void appendixC_rowMerge() {
        // “不分段：行内合并”：DN50 的壁厚 3.5 只有 2 家，其余壁厚都满足
        RollupNode dn50 = RollupNode.branch("DN50", 50, List.of(
                wall("2.75", 10, even(1, 6, "100")),
                wall("3.0", 20, even(1, 6, "30")),
                wall("3.5", 30, even(7, 2, "40")),
                wall("4.0", 40, even(1, 6, "50"))));
        ResolvedTree tree = TreeRollup.resolve(RollupNode.branch("焊管", 1, List.of(
                dn50, healthySpec("DN40", 40, 10), healthySpec("DN65", 65, 20))), params());
        assertThat(state(tree, "DN50")).isEqualTo(NodeState.STANDALONE);
        assertThat(state(tree, "DN50", "3.5")).isEqualTo(NodeState.MERGED);
        assertThat(state(tree, "DN50", "3.0")).isEqualTo(NodeState.MERGED);
        assertThat(state(tree, "DN50", "2.75")).isEqualTo(NodeState.STANDALONE);
        assertThat(tree.present(NodePath.of("DN50", "3.5"))).isSameAs(CellDisclosure.MASKED);
        // DN50 的合计减去可见的格子，得到的是这个合并项，它满足披露条件
        BigDecimal rowTotal = shown(tree.present(NodePath.of("DN50")));
        BigDecimal visible = shown(tree.present(NodePath.of("DN50", "2.75")))
                .add(shown(tree.present(NodePath.of("DN50", "4.0"))));
        assertThat(rowTotal.subtract(visible)).isEqualByComparingTo(shown(tree.presentOther(NodePath.of("DN50"))
                .orElseThrow()));
        assertThat(passes(tree.node(NodePath.of("DN50")).orElseThrow().other().orElseThrow())).isTrue();
        // 别的规格不受影响
        assertThat(state(tree, "DN40", "3.5")).isEqualTo(NodeState.STANDALONE);
    }

    @Test
    void appendixC_wholeRowInsufficient_showsOnlyTheSpecTotal() {
        // “不分段：整行不足”：合并后可单独显示的壁厚少于上卷保留成员数，这一行只显示规格合计，标“已上卷”
        RollupNode dn50 = RollupNode.branch("DN50", 50, List.of(
                wall("2.75", 10, even(1, 2, "100")),
                wall("3.0", 20, even(3, 2, "30")),
                wall("3.5", 30, even(1, 6, "40")),
                wall("4.0", 40, even(1, 6, "50"))));
        ResolvedTree tree = TreeRollup.resolve(RollupNode.branch("焊管", 1, List.of(
                dn50, healthySpec("DN40", 40, 10), healthySpec("DN65", 65, 20))), params());
        ResolvedNode row = tree.node(NodePath.of("DN50")).orElseThrow();
        assertThat(row.state()).isEqualTo(NodeState.STANDALONE);
        assertThat(row.childrenRolledUp()).isTrue();
        assertThat(row.other()).isEmpty();
        assertThat(shown(tree.present(NodePath.of("DN50")))).isEqualByComparingTo("800");
        for (String wall : List.of("2.75", "3.0", "3.5", "4.0")) {
            assertThat(state(tree, "DN50", wall)).isEqualTo(NodeState.ROLLED_UP);
            assertThat(tree.present(NodePath.of("DN50", wall))).isSameAs(CellDisclosure.MASKED);
        }
        assertThat(tree.presentOther(NodePath.of("DN50"))).isEmpty();
    }

    @Test
    void appendixC_specMerge_otherRowShowsOnlyATotal() {
        // “不分段：规格合并”：3 个规格的企业数不足，与最小的可见规格并入“其他（合并披露）”一行
        List<RollupNode> specs = new ArrayList<>();
        specs.add(RollupNode.branch("20*20", 10, List.of(wall("1.5", 10, even(20, 2, "10")))));
        specs.add(RollupNode.branch("25*25", 20, List.of(wall("1.5", 10, even(22, 1, "10")))));
        specs.add(RollupNode.branch("30*30", 30, List.of(wall("1.5", 10, even(23, 3, "10")))));
        specs.add(healthySpec("40*40", 40, 1));
        specs.add(healthySpec("50*50", 50, 10));
        specs.add(healthySpec("40*80/60*60", 60, 20));
        ResolvedTree tree = TreeRollup.resolve(RollupNode.branch("方矩管", 1, specs), params());
        for (String spec : List.of("20*20", "25*25", "30*30", "40*40")) {
            assertThat(state(tree, spec)).isEqualTo(NodeState.MERGED);
        }
        // 该行只显示合计，不按壁厚展开
        assertThat(state(tree, "40*40", "3.0")).isEqualTo(NodeState.NOT_EXPANDED);
        assertThat(tree.present(NodePath.of("40*40"))).isSameAs(CellDisclosure.MASKED);
        assertThat(tree.present(NodePath.of("40*40", "3.0"))).isSameAs(CellDisclosure.MASKED);
        assertThat(tree.presentOther(NodePath.of("40*40"))).isEmpty();
        // 品名合计减去各可见规格的合计，得到的是这一行
        BigDecimal other = shown(tree.presentOther(NodePath.root()).orElseThrow());
        assertThat(shown(tree.present(NodePath.root()))
                .subtract(shown(tree.present(NodePath.of("50*50"))))
                .subtract(shown(tree.present(NodePath.of("40*80/60*60"))))).isEqualByComparingTo(other);
        assertThat(other).isEqualByComparingTo("96");
    }

    @Test
    void appendixC_wholeGroupInsufficient_goesUpToTheProduct() {
        // “管材上卷顺序”的最后一步：整组不足的只到品名
        ResolvedTree tree = TreeRollup.resolve(RollupNode.branch("焊管", 1, List.of(
                RollupNode.branch("DN15", 15, List.of(wall("2.75", 10, even(1, 3, "10")))),
                RollupNode.branch("DN20", 20, List.of(wall("2.75", 10, even(4, 3, "10")))),
                healthySpec("DN50", 50, 10))), params());
        ResolvedNode product = tree.node(NodePath.root()).orElseThrow();
        assertThat(product.state()).isEqualTo(NodeState.STANDALONE);
        assertThat(product.childrenRolledUp()).isTrue();
        assertThat(state(tree, "DN50")).isEqualTo(NodeState.ROLLED_UP);
        assertThat(state(tree, "DN50", "3.0")).isEqualTo(NodeState.NOT_EXPANDED);
        assertThat(tree.hiddenPaths()).hasSize(tree.cellPaths().size());
    }

    @Test
    void appendixC_unlistedAndUnfilledMembersAreOrdinaryMembers() {
        // “不分段：表外与未填”：“其他壁厚”“未填壁厚”只有 1 家企业，按普通成员与最小的可见壁厚合并
        ResolvedTree tree = TreeRollup.resolve(RollupNode.branch("焊管", 1, List.of(
                RollupNode.branch("DN50", 50, List.of(
                        wall("2.75", 10, even(1, 6, "100")),
                        wall("3.0", 20, even(1, 6, "30")),
                        wall("3.5", 30, even(1, 6, "40")),
                        wall("其他壁厚", 9000, sales(9, "5")),
                        wall("未填壁厚", 9100, sales(10, "7")))),
                healthySpec("DN40", 40, 10), healthySpec("DN65", 65, 20))), params());
        assertThat(state(tree, "DN50", "其他壁厚")).isEqualTo(NodeState.MERGED);
        assertThat(state(tree, "DN50", "未填壁厚")).isEqualTo(NodeState.MERGED);
        assertThat(state(tree, "DN50", "3.0")).isEqualTo(NodeState.MERGED);
        assertThat(shown(tree.presentOther(NodePath.of("DN50")).orElseThrow())).isEqualByComparingTo("192");
    }

    // ------------------------------------------------------------ 上卷后的格子重新聚合（13.6）

    @Test
    void parentCellsAreReaggregatedFromEnterpriseContributions() {
        // 两个壁厚各 3 家、是同样的 3 家企业：规格合计仍是 3 家，规格这一行也不满足，不能按“3 + 3 = 6 家”算
        RollupNode dn50 = RollupNode.branch("DN50", 50, List.of(
                wall("3.0", 20, even(1, 3, "30")), wall("3.5", 30, even(1, 3, "40"))));
        assertThat(passes(dn50.contributions())).isFalse();
        assertThat(total(dn50.contributions())).isEqualByComparingTo("210");
        ResolvedTree tree = TreeRollup.resolve(RollupNode.branch("焊管", 1, List.of(
                dn50, healthySpec("DN40", 40, 10), healthySpec("DN65", 65, 20), healthySpec("DN80", 80, 30))),
                params());
        assertThat(state(tree, "DN50")).isEqualTo(NodeState.MERGED);
        assertThat(state(tree, "DN40")).isEqualTo(NodeState.MERGED);
    }

    // ------------------------------------------------------------ 相同的范围只有一种划分（PV-87、PV-98）

    @Test
    void upperLevelsDoNotDependOnHowDeepTheRequestGoes() {
        RollupNode bad = RollupNode.branch("DN15", 15, List.of(wall("2.75", 10, even(20, 2, "10"))));
        RollupNode full = RollupNode.branch("焊管", 1, List.of(
                bad, healthySpec("DN40", 40, 10), healthySpec("DN50", 50, 20), healthySpec("DN65", 65, 30)));
        List<RollupNode> truncated = new ArrayList<>();
        for (RollupNode spec : full.children()) {
            truncated.add(RollupNode.leaf(spec.key(), spec.sortNo(), spec.contributions()));
        }
        ResolvedTree deep = TreeRollup.resolve(full, params());
        ResolvedTree shallow = TreeRollup.resolve(RollupNode.branch("焊管", 1, truncated), params());
        for (RollupNode spec : full.children()) {
            NodePath path = NodePath.of(spec.key());
            assertThat(deep.node(path).orElseThrow().state()).isEqualTo(shallow.node(path).orElseThrow().state());
            assertThat(deep.present(path)).isEqualTo(shallow.present(path));
        }
        assertThat(deep.presentOther(NodePath.root())).isEqualTo(shallow.presentOther(NodePath.root()));
    }

    @Test
    void sameInputGivesTheSameResult() {
        RollupNode root = RollupNode.branch("焊管", 1, List.of(
                RollupNode.branch("DN15", 15, List.of(wall("2.75", 10, even(20, 2, "10")))),
                healthySpec("DN40", 40, 10), healthySpec("DN50", 50, 20), healthySpec("DN65", 65, 30)));
        ResolvedTree first = TreeRollup.resolve(root, params());
        ResolvedTree second = TreeRollup.resolve(root, params());
        assertThat(new ArrayList<>(second.nodes())).isEqualTo(new ArrayList<>(first.nodes()));
    }

    // ------------------------------------------------------------ 销量和库存分别判定（PV-05）

    @Test
    void appendixC_salesAndInventoryAreResolvedSeparately() {
        // “不分段：销量与库存”：同一行里销量的 3.5 可见、库存的 3.5 不可见，两个指标各自合并
        RollupNode salesTree = RollupNode.branch("焊管", 1, List.of(
                healthySpec("DN50", 50, 10), healthySpec("DN40", 40, 20), healthySpec("DN65", 65, 30)));
        Measure inventory = Measure.inventoryTonnage();
        RollupNode inventoryTree = RollupNode.branch("焊管", 1, List.of(
                RollupNode.branch("DN50", 50, List.of(
                        wall("2.75", 10, RollupFixtures.cell(inventory, 1, "9", "9", "9", "9", "9", "9")),
                        wall("3.0", 20, RollupFixtures.cell(inventory, 1, "5", "5", "5", "5", "5", "5")),
                        wall("3.5", 30, RollupFixtures.cell(inventory, 1, "8", "8")),
                        wall("4.0", 40, RollupFixtures.cell(inventory, 1, "7", "7", "7", "7", "7", "7")))),
                RollupNode.leaf("DN40", 40, RollupFixtures.cell(inventory, 1, "50", "50", "50", "50", "50", "50")),
                RollupNode.leaf("DN65", 65, RollupFixtures.cell(inventory, 1, "60", "60", "60", "60", "60", "60"))));
        ResolvedTree salesResult = TreeRollup.resolve(salesTree, params());
        ResolvedTree inventoryResult = TreeRollup.resolve(inventoryTree, params());
        assertThat(salesResult.isStandalone(NodePath.of("DN50", "3.5"))).isTrue();
        assertThat(inventoryResult.isStandalone(NodePath.of("DN50", "3.5"))).isFalse();
        assertThat(state(inventoryResult, "DN50", "3.0")).isEqualTo(NodeState.MERGED);
        assertThat(shown(inventoryResult.presentOther(NodePath.of("DN50")).orElseThrow())).isEqualByComparingTo("46");
        // 销量和库存放不进一棵树
        assertThatThrownBy(() -> RollupNode.branch("焊管", 1, List.of(
                healthySpec("DN50", 50, 10),
                RollupNode.leaf("DN40", 40, RollupFixtures.cell(inventory, 1, "1")))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("度量不同");
    }

    // ------------------------------------------------------------ 指定不单独显示的格子

    @Test
    void forcedCellIsHandledLikeAnInsufficientOneInItsOwnGroup() {
        RollupNode root = RollupNode.branch("焊管", 1, List.of(
                healthySpec("DN40", 40, 10), healthySpec("DN50", 50, 20), healthySpec("DN65", 65, 30),
                healthySpec("DN80", 80, 40)));
        // DN50 × 3.5 自己满足门槛，被指定隐藏以后不能只有它一个：再拉最小的 2.75 一起合并
        ResolvedTree keepOne = TreeRollup.resolve(root, Set.of(NodePath.of("DN50", "3.5")), params(1));
        assertThat(state(keepOne, "DN50", "3.5")).isEqualTo(NodeState.MERGED);
        assertThat(state(keepOne, "DN50", "2.75")).isEqualTo(NodeState.MERGED);
        assertThat(state(keepOne, "DN50", "3.0")).isEqualTo(NodeState.STANDALONE);
        assertThat(state(keepOne, "DN40", "3.5")).isEqualTo(NodeState.STANDALONE);
        // 只剩 3.0 一个壁厚能单独显示，少于保留成员数 2：这一行只给规格合计
        ResolvedTree keepTwo = TreeRollup.resolve(root, Set.of(NodePath.of("DN50", "3.5")), params());
        assertThat(keepTwo.node(NodePath.of("DN50")).orElseThrow().childrenRolledUp()).isTrue();
        assertThat(state(keepTwo, "DN50", "3.5")).isEqualTo(NodeState.ROLLED_UP);
        assertThat(state(keepTwo, "DN50")).isEqualTo(NodeState.STANDALONE);

        ResolvedTree specForced = TreeRollup.resolve(root, Set.of(NodePath.of("DN65")), params());
        assertThat(state(specForced, "DN65")).isEqualTo(NodeState.MERGED);
        assertThat(state(specForced, "DN40")).isEqualTo(NodeState.MERGED);
        assertThat(state(specForced, "DN65", "3.0")).isEqualTo(NodeState.NOT_EXPANDED);
        // 树里没有的位置不起作用；指定品名自己时整个品名不显示
        assertThat(TreeRollup.resolve(root, Set.of(NodePath.of("DN999")), params()).hiddenPaths()).isEmpty();
        assertThat(state(TreeRollup.resolve(root, Set.of(NodePath.root()), params()))).isEqualTo(NodeState.MASKED);
    }

    // ------------------------------------------------------------ 父子不可差出（PV-85、PV-130）

    @Test
    void everyHiddenCellOnlyAppearsInsideAnOtherItemThatPasses() {
        RollupNode root = RollupNode.branch("焊管", 1, List.of(
                RollupNode.branch("DN15", 15, List.of(wall("2.75", 10, even(20, 2, "10")))),
                RollupNode.branch("DN50", 50, List.of(
                        wall("2.75", 10, even(1, 6, "100")),
                        wall("3.0", 20, even(1, 6, "30")),
                        wall("3.5", 30, even(7, 2, "40")),
                        wall("4.0", 40, even(1, 6, "50")))),
                healthySpec("DN40", 40, 10), healthySpec("DN65", 65, 20), healthySpec("DN80", 80, 30)));
        ResolvedTree tree = TreeRollup.resolve(root, params());
        RollupInvariants.assertTreeIsSafe(tree);
        assertThat(tree.hiddenPaths()).isNotEmpty();
    }

    // ------------------------------------------------------------ 按条件取数（PV-126、PV-22）

    @Test
    void appendixC_pickSumsOnlyVisibleCellsAndCountsTheRest() {
        RollupNode root = RollupNode.branch("焊管", 1, List.of(
                RollupNode.branch("DN50", 50, List.of(
                        wall("2.75", 10, even(1, 6, "100")),
                        wall("3.0", 20, even(1, 6, "30")),
                        wall("3.5", 30, even(7, 2, "40")),
                        wall("4.0", 40, even(1, 6, "50")))),
                healthySpec("DN40", 40, 10), healthySpec("DN65", 65, 20)));
        ResolvedTree tree = TreeRollup.resolve(root, params());
        // “实际取值：取值条件差分”：先按 2.75、3.5 查，再按 2.75 查，3.5 不可见，两次都不计入它，差为零
        ResolvedTree.PickResult both = tree.pick(List.of(NodePath.of("DN50", "2.75"), NodePath.of("DN50", "3.5")));
        ResolvedTree.PickResult one = tree.pick(List.of(NodePath.of("DN50", "2.75")));
        assertThat(total(both.included())).isEqualByComparingTo(total(one.included()));
        assertThat(both.excludedCount()).isEqualTo(1);
        assertThat(one.excludedCount()).isZero();
        // 只选壁厚、不限定规格：各规格下该壁厚的可见格子之和；这个范围里没有数据的格子也算未计入
        ResolvedTree.PickResult wall35 = tree.pick(List.of(NodePath.of("DN40", "3.5"), NodePath.of("DN50", "3.5"),
                NodePath.of("DN65", "3.5"), NodePath.of("DN80", "3.5")));
        assertThat(total(wall35.included())).isEqualByComparingTo("540");
        assertThat(wall35.excludedCount()).isEqualTo(2);
        // 所选的恰好是 DN50 下的全部壁厚：按 DN50 整体算
        ResolvedTree.PickResult whole = tree.pick(List.of(NodePath.of("DN50", "2.75"), NodePath.of("DN50", "3.0"),
                NodePath.of("DN50", "3.5"), NodePath.of("DN50", "4.0")));
        assertThat(total(whole.included())).isEqualByComparingTo("1160");
        assertThat(whole.excludedCount()).isZero();
        // 一个都没计入
        ResolvedTree.PickResult nothing = tree.pick(List.of(NodePath.of("DN50", "3.5")));
        assertThat(nothing.included().hasNoData()).isTrue();
        assertThat(nothing.excludedCount()).isEqualTo(1);
        assertThatThrownBy(() -> tree.pick(List.of(NodePath.of("DN50"), NodePath.of("DN50", "2.75"))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void appendixC_mergedSpecIsNotPickable() {
        // “不分段：合并行不展开”：按并入“其他”一行的规格设条件时不计入，并提示有 1 项未计入
        ResolvedTree tree = TreeRollup.resolve(RollupNode.branch("焊管", 1, List.of(
                RollupNode.branch("DN15", 15, List.of(wall("2.75", 10, even(20, 2, "10")))),
                healthySpec("DN40", 40, 10), healthySpec("DN50", 50, 20), healthySpec("DN65", 65, 30))), params());
        ResolvedTree.PickResult result = tree.pick(List.of(NodePath.of("DN15"), NodePath.of("DN50")));
        assertThat(total(result.included())).isEqualByComparingTo("720");
        assertThat(result.excludedCount()).isEqualTo(1);
    }

    // ------------------------------------------------------------ 出数

    @Test
    void quantityTreesNeedTheProductsRoundingRule() {
        Measure pieces = Measure.salesQuantity("PCS");
        RollupNode root = RollupNode.branch("套筒", 1, List.of(
                RollupNode.leaf("Φ16", 16, RollupFixtures.cell(pieces, 1, "10.4", "10", "10", "10", "10", "10")),
                RollupNode.leaf("Φ20", 20, RollupFixtures.cell(pieces, 1, "20", "20", "20", "20", "20", "20")),
                RollupNode.leaf("Φ25", 25, RollupFixtures.cell(pieces, 1, "3", "3"))));
        ResolvedTree tree = TreeRollup.resolve(root, params(1));
        RoundingRule whole = RoundingRule.ofStep("1");
        assertThat(shown(tree.present(NodePath.of("Φ20"), whole))).isEqualByComparingTo("120");
        assertThat(tree.present(NodePath.of("Φ16"), whole)).isSameAs(CellDisclosure.MASKED);
        assertThat(shown(tree.presentOther(NodePath.root(), whole).orElseThrow())).isEqualByComparingTo("66");
        assertThatThrownBy(() -> tree.present(NodePath.of("Φ20"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> tree.present(NodePath.of("Φ16"))).isInstanceOf(IllegalArgumentException.class);
        ResolvedTree tonnage = TreeRollup.resolve(healthySpec("DN50", 50, 10), params());
        assertThatThrownBy(() -> tonnage.present(NodePath.of("3.0"), whole))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> tonnage.present(NodePath.of("不存在"), whole))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void resultsNeverCarryExactNumbersIntoText() {
        ResolvedTree tree = TreeRollup.resolve(healthySpec("DN50", 50, 12345), params());
        assertThat(tree.toString()).doesNotContain("12345").doesNotContain("74070");
        assertThat(tree.source().toString()).doesNotContain("12345");
        assertThat(new ArrayList<>(tree.nodes()).toString()).doesNotContain("12345").doesNotContain("74070");
    }

    // ------------------------------------------------------------ 树的入参

    @Test
    void combineAddsTreesCellByCellFromEnterpriseContributions() {
        RollupNode january = RollupNode.branch("焊管", 1, List.of(
                RollupNode.branch("DN50", 50, List.of(wall("3.0", 20, even(1, 3, "10")))),
                RollupNode.branch("DN40", 40, List.of(wall("3.0", 20, even(1, 6, "10"))), even(30, 1, "5"))));
        RollupNode february = RollupNode.branch("焊管", 1, List.of(
                RollupNode.branch("DN50", 50, List.of(
                        wall("3.0", 20, even(1, 3, "10")), wall("3.5", 30, even(4, 3, "10"))))));
        RollupNode both = RollupNode.combine(List.of(january, february));
        assertThat(total(both.contributions())).isEqualByComparingTo("155");
        RollupNode dn50 = both.children().stream().filter(node -> node.key().equals("DN50")).findFirst()
                .orElseThrow();
        // DN50 × 3.0 两个月是同样的 3 家：合起来还是 3 家
        assertThat(passes(dn50.children().get(0).contributions())).isFalse();
        assertThat(total(dn50.children().get(0).contributions())).isEqualByComparingTo("60");
        assertThat(dn50.children()).extracting(RollupNode::key).containsExactly("3.0", "3.5");
        RollupNode dn40 = both.children().stream().filter(node -> node.key().equals("DN40")).findFirst()
                .orElseThrow();
        assertThat(total(dn40.residual())).isEqualByComparingTo("5");
        assertThatThrownBy(() -> RollupNode.combine(List.of(january, healthySpec("DN50", 50, 1))))
                .isInstanceOf(IllegalArgumentException.class);
        // 另一棵树里这个规格没有下一级（数据落不到任何壁厚上）：那一份算作余下的数据，在下一级不单独显示
        RollupNode march = RollupNode.branch("焊管", 1, List.of(RollupNode.leaf("DN50", 50, even(40, 2, "7"))));
        RollupNode withMarch = RollupNode.combine(List.of(january, march));
        RollupNode marchDn50 = withMarch.children().stream().filter(node -> node.key().equals("DN50")).findFirst()
                .orElseThrow();
        assertThat(marchDn50.children()).extracting(RollupNode::key).containsExactly("3.0");
        assertThat(total(marchDn50.residual())).isEqualByComparingTo("14");
        assertThat(total(marchDn50.contributions())).isEqualByComparingTo("44");
        assertThatThrownBy(() -> RollupNode.branch("焊管", 1, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RollupNode.branch("焊管", 1, List.of(
                wall("a", 1, none()), wall("a", 2, none())))).isInstanceOf(IllegalArgumentException.class);
    }
}
