package com.sdp.disclosure.rollup;

import com.sdp.disclosure.DisclosureKernel;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * 一个范围里的一棵树沿固定路径判定（PRD 08 第 1.1 节第 8 步、第 3 节）。
 *
 * <p>从品名往下一级一级判：品名自己不满足门槛，整个品名屏蔽；满足，它下一级的成员作为一组交给
 * {@link SiblingGroup#resolveCategory}；能单独显示的成员再各自往下判它的下一级。并进“其他（合并披露）”的成员
 * 和已上卷的一组不再往下展开（“其他”一行只显示合计，PV-122）。
 *
 * <p>路径是单链时，这样自上而下判和 PRD 写的“自下而上逐级重复”结果相同：一个格子能单独显示，当且仅当它和它上面
 * 各级都在各自那一组里能单独显示，而每一组的判定只看这一组成员自己的贡献。所以请求到哪一级不影响上面各级的结果，
 * 相同的数据范围只有一种划分（PV-87）。
 */
public final class TreeRollup {

    private TreeRollup() {
    }

    /** 没有指定不单独显示的格子时。 */
    public static ResolvedTree resolve(RollupNode root, RollupParams params) {
        return resolve(root, Set.of(), params);
    }

    /**
     * @param root         品名的树
     * @param forcedHidden 指定不单独显示的格子（上下级地区的追加屏蔽、时间序列、跨周期的范围带来的）。
     *                     它们在自己那一组里当作样本不足的成员处理；树里没有的位置不起作用。
     *                     含品名自己（空路径）时整个品名不显示
     */
    public static ResolvedTree resolve(RollupNode root, Set<NodePath> forcedHidden, RollupParams params) {
        Objects.requireNonNull(root, "树不能为空");
        Objects.requireNonNull(forcedHidden, "指定不单独显示的格子不能为 null，没有就传空集合");
        Objects.requireNonNull(params, "门槛不能为空");
        LinkedHashMap<NodePath, ResolvedNode> nodes = new LinkedHashMap<>();
        boolean rootShown = !forcedHidden.contains(NodePath.root())
                && DisclosureKernel.judge(DisclosureKernel.aggregate(root.contributions()), params.disclosure())
                        .disclosable();
        if (rootShown) {
            expand(root, NodePath.root(), NodeState.STANDALONE, forcedHidden, params, nodes);
        } else {
            hide(root, NodePath.root(), NodeState.MASKED, nodes);
        }
        return new ResolvedTree(root, params, forcedHidden, nodes);
    }

    private static void expand(RollupNode node, NodePath path, NodeState state, Set<NodePath> forcedHidden,
                               RollupParams params, LinkedHashMap<NodePath, ResolvedNode> nodes) {
        if (node.isLeaf()) {
            nodes.put(path, new ResolvedNode(path, node, state, false, Optional.empty()));
            return;
        }
        List<GroupMember> members = new ArrayList<>();
        Set<String> forcedKeys = new HashSet<>();
        for (RollupNode child : node.children()) {
            members.add(new GroupMember(child.key(), child.sortNo(), child.contributions()));
            if (forcedHidden.contains(path.child(child.key()))) {
                forcedKeys.add(child.key());
            }
        }
        GroupOutcome outcome = SiblingGroup.resolveCategory(members, node.residual(), forcedKeys, params);
        boolean rolledUp = outcome.kind() == GroupOutcome.Kind.ROLLED_UP;
        nodes.put(path, new ResolvedNode(path, node, state, rolledUp, outcome.other()));
        Set<String> standalone = new HashSet<>(outcome.standalone());
        for (RollupNode child : node.children()) {
            NodePath childPath = path.child(child.key());
            if (standalone.contains(child.key())) {
                expand(child, childPath, NodeState.STANDALONE, forcedHidden, params, nodes);
            } else {
                hide(child, childPath, rolledUp ? NodeState.ROLLED_UP : NodeState.MERGED, nodes);
            }
        }
    }

    private static void hide(RollupNode node, NodePath path, NodeState state,
                             LinkedHashMap<NodePath, ResolvedNode> nodes) {
        nodes.put(path, new ResolvedNode(path, node, state, false, Optional.empty()));
        for (RollupNode child : node.children()) {
            hide(child, path.child(child.key()), NodeState.NOT_EXPANDED, nodes);
        }
    }
}
