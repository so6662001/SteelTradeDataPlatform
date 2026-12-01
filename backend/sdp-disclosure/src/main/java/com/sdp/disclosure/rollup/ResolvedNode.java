package com.sdp.disclosure.rollup;

import com.sdp.disclosure.CellContributions;
import java.util.Objects;
import java.util.Optional;

/**
 * 判定以后的一个节点。
 *
 * @param path             在品名之下的位置
 * @param source           原来的节点（带着没取整的贡献，只在引擎内部用）
 * @param state            单独显示，还是以哪种方式不单独显示
 * @param childrenRolledUp 下一级整组上卷到了这一行：这一行带“已上卷”标识，下一级一个都不显示
 * @param other            下一级的“其他（合并披露）”这一项的贡献；下一级没有合并项时为空
 */
public record ResolvedNode(NodePath path, RollupNode source, NodeState state, boolean childrenRolledUp,
                           Optional<CellContributions> other) {

    public ResolvedNode {
        Objects.requireNonNull(path, "路径不能为空");
        Objects.requireNonNull(source, "节点不能为空");
        Objects.requireNonNull(state, "状态不能为空");
        Objects.requireNonNull(other, "合并项不能为 null，没有用 Optional.empty()");
    }
}
