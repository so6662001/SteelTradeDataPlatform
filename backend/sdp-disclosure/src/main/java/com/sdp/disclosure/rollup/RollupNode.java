package com.sdp.disclosure.rollup;

import com.sdp.disclosure.CellContributions;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 一个范围（一个地区、一个时间段、一个度量）里，一个品名沿固定路径排成的树。不可变。
 *
 * <p>根是品名；往下一级一级是路径上的层级（管材：规格，再往下是规格 × 壁厚）。最细一级的节点带着
 * “格子 + 企业”的贡献；上面各级的贡献不由调用方给，一律把下一级的贡献按企业加起来得到
 * （{@link CellContributions#combine}），所以上卷以后的格子天然是从企业一级重新聚合的（13.6）。
 *
 * <p>有的数据只落得到上面的层级、落不到下面任何一个成员（建材里清单以外的规格只参与规格段及以上）：
 * 放在那一级节点的“余下的数据”里。它计入这个节点的合计，在下一级永远不单独显示。
 */
public final class RollupNode {

    private static final Comparator<RollupNode> FIXED_ORDER = Comparator
            .comparingLong(RollupNode::sortNo).thenComparing(RollupNode::key);

    private final String key;
    private final long sortNo;
    private final CellContributions contributions;
    private final CellContributions residual;
    private final List<RollupNode> children;

    private RollupNode(String key, long sortNo, CellContributions contributions, CellContributions residual,
                       List<RollupNode> children) {
        this.key = key;
        this.sortNo = sortNo;
        this.contributions = contributions;
        this.residual = residual;
        this.children = children;
    }

    /**
     * 最细一级的节点，或者调用方只请求到这一级时的节点。
     *
     * @param key           成员的标识，在同一个父节点下不重复；根节点填品名的标识
     * @param sortNo        成员的固定顺序（主数据的排序号），见 {@link GroupMember}
     * @param contributions 各企业的贡献；没有数据给空的
     */
    public static RollupNode leaf(String key, long sortNo, CellContributions contributions) {
        requireKey(key);
        Objects.requireNonNull(contributions, "贡献不能为空，没有数据用 CellContributions.empty");
        SiblingGroup.requireVolume(contributions);
        return new RollupNode(key, sortNo, contributions, CellContributions.empty(contributions.measure()),
                List.of());
    }

    /** 有下一级的节点，数据全部落在下一级的成员上。 */
    public static RollupNode branch(String key, long sortNo, Collection<RollupNode> children) {
        return branch(key, sortNo, children, null);
    }

    /**
     * 有下一级的节点。
     *
     * @param children 下一级的全部成员，至少一个
     * @param residual 属于这个节点、落不到下一级任何成员头上的数据；没有传 null
     * @throws IllegalArgumentException 下一级成员的标识重复，或者度量不一致（销量和库存、吨位和数量不能放进一棵树）
     */
    public static RollupNode branch(String key, long sortNo, Collection<RollupNode> children,
                                    CellContributions residual) {
        requireKey(key);
        Objects.requireNonNull(children, "下一级的成员不能为空");
        if (children.isEmpty()) {
            throw new IllegalArgumentException("有下一级的节点至少要有一个成员");
        }
        List<RollupNode> ordered = new ArrayList<>(children);
        Map<String, RollupNode> byKey = new LinkedHashMap<>();
        List<CellContributions> parts = new ArrayList<>();
        for (RollupNode child : ordered) {
            Objects.requireNonNull(child, "下一级的成员里不能有空的");
            if (byKey.put(child.key, child) != null) {
                throw new IllegalArgumentException("同一个父节点下成员的标识不能重复");
            }
            parts.add(child.contributions);
        }
        ordered.sort(FIXED_ORDER);
        CellContributions rest = residual == null ? CellContributions.empty(parts.get(0).measure()) : residual;
        SiblingGroup.requireVolume(rest);
        parts.add(rest);
        return new RollupNode(key, sortNo, CellContributions.combine(parts), rest, List.copyOf(ordered));
    }

    /**
     * 把几棵同一个品名、同一个度量的树合成一棵：同一条路径上的格子按企业相加。跨多个周期的范围、
     * 自定义销售大区（几个省、市合起来）的树用它得到，合出来的每个格子都是从企业一级重新加的。
     *
     * <p>同一条路径在一棵树里没有下一级、在另一棵里有（那个范围里它的数据都落不到下一级的成员上）：
     * 没有下一级的那一份数据算作这个节点“余下的数据”，在下一级不单独显示。
     *
     * @throws IllegalArgumentException 根节点的标识不同
     */
    public static RollupNode combine(List<RollupNode> trees) {
        Objects.requireNonNull(trees, "要合并的树不能为空");
        if (trees.isEmpty()) {
            throw new IllegalArgumentException("至少要有一棵树");
        }
        RollupNode first = trees.get(0);
        Map<String, List<RollupNode>> childrenByKey = new LinkedHashMap<>();
        List<CellContributions> own = new ArrayList<>();
        List<CellContributions> residuals = new ArrayList<>();
        for (RollupNode tree : trees) {
            Objects.requireNonNull(tree, "要合并的树里不能有空的");
            if (!tree.key.equals(first.key)) {
                throw new IllegalArgumentException("只能合并同一个节点的树");
            }
            own.add(tree.contributions);
            // 没有下一级的节点，它的数据整个算作余下的数据
            residuals.add(tree.isLeaf() ? tree.contributions : tree.residual);
            for (RollupNode child : tree.children) {
                childrenByKey.computeIfAbsent(child.key, ignored -> new ArrayList<>()).add(child);
            }
        }
        if (childrenByKey.isEmpty()) {
            return leaf(first.key, first.sortNo, CellContributions.combine(own));
        }
        List<RollupNode> children = new ArrayList<>();
        for (List<RollupNode> sameKey : childrenByKey.values()) {
            children.add(combine(sameKey));
        }
        return branch(first.key, first.sortNo, children, CellContributions.combine(residuals));
    }

    public String key() {
        return key;
    }

    public long sortNo() {
        return sortNo;
    }

    /** 这个节点的全部贡献：下一级各成员的加上余下的数据。 */
    public CellContributions contributions() {
        return contributions;
    }

    /** 落不到下一级任何成员头上的数据；没有时是空的。 */
    public CellContributions residual() {
        return residual;
    }

    /** 下一级的成员，按固定顺序。 */
    public List<RollupNode> children() {
        return children;
    }

    public boolean isLeaf() {
        return children.isEmpty();
    }

    private static void requireKey(String key) {
        Objects.requireNonNull(key, "节点的标识不能为空");
        if (key.isBlank()) {
            throw new IllegalArgumentException("节点的标识不能是空白");
        }
    }

    /** 单家企业的数量不进日志。 */
    @Override
    public String toString() {
        return "RollupNode[" + key + "，下一级 " + children.size() + " 个成员，贡献已隐去]";
    }
}
