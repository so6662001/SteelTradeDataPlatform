package com.sdp.disclosure.rollup;

import com.sdp.disclosure.CellContributions;
import com.sdp.disclosure.CellDisclosure;
import com.sdp.disclosure.DisclosureKernel;
import com.sdp.disclosure.Metering;
import com.sdp.disclosure.RoundingRule;
import com.sdp.disclosure.Verdict;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * 一个范围里一棵树判定完的结果：哪些格子单独显示、哪些并进了“其他（合并披露）”、哪些行已上卷。
 *
 * <p>相同的树、相同的门槛、相同的“指定不单独显示的格子”，得到的结果相同（PV-87）；页面、导出、定时发送、
 * 拉取接口都从这一份结果出数。给上游的数只能从 {@link #present}、{@link #presentOther} 取：
 * 它们经过内核的 {@code present}，出数之前还会按门槛再判一次。
 */
public final class ResolvedTree {

    private final RollupNode source;
    private final RollupParams params;
    private final Set<NodePath> forcedHidden;
    private final Map<NodePath, ResolvedNode> nodes;

    ResolvedTree(RollupNode source, RollupParams params, Set<NodePath> forcedHidden,
                 LinkedHashMap<NodePath, ResolvedNode> nodes) {
        this.source = source;
        this.params = params;
        this.forcedHidden = Collections.unmodifiableSet(new LinkedHashSet<>(forcedHidden));
        this.nodes = Collections.unmodifiableMap(nodes);
    }

    /** 判定以前的树。 */
    public RollupNode source() {
        return source;
    }

    public RollupParams params() {
        return params;
    }

    /** 判定时指定不单独显示的格子（只在引擎内部用，不给上游）。 */
    Set<NodePath> forcedHidden() {
        return forcedHidden;
    }

    /** 全部节点，自上而下、同一级按成员的固定顺序；第一个是品名。 */
    public Collection<ResolvedNode> nodes() {
        return nodes.values();
    }

    /** 某个位置上的节点；这棵树里没有这个格子（这个范围里没有它的数据）时为空。 */
    public Optional<ResolvedNode> node(NodePath path) {
        return Optional.ofNullable(nodes.get(path));
    }

    /** 这个格子是不是单独显示。树里没有的格子不算单独显示。 */
    public boolean isStandalone(NodePath path) {
        ResolvedNode node = nodes.get(path);
        return node != null && node.state().standalone();
    }

    /** 品名以下各级全部格子的位置，自上而下。 */
    public List<NodePath> cellPaths() {
        List<NodePath> paths = new ArrayList<>();
        for (NodePath path : nodes.keySet()) {
            if (!path.isRoot()) {
                paths.add(path);
            }
        }
        return paths;
    }

    /** 品名以下没有单独显示的格子。 */
    public Set<NodePath> hiddenPaths() {
        Set<NodePath> hidden = new LinkedHashSet<>();
        for (ResolvedNode node : nodes.values()) {
            if (!node.path().isRoot() && !node.state().standalone()) {
                hidden.add(node.path());
            }
        }
        return hidden;
    }

    /**
     * 一个格子给上游看的样子（吨位）。不单独显示的格子一律是 {@link CellDisclosure#MASKED}，不带原因。
     *
     * @throws IllegalArgumentException 按数量计量的树：要用带取整规则的那个方法
     */
    public CellDisclosure present(NodePath path) {
        ResolvedNode node = nodes.get(path);
        if (node == null || !node.state().standalone()) {
            requireTonnage();
            return CellDisclosure.MASKED;
        }
        return DisclosureKernel.present(DisclosureKernel.aggregate(node.source().contributions()),
                Verdict.DISCLOSABLE, params.disclosure());
    }

    /** 一个格子给上游看的样子（按数量计量，取整精度按品名配置，由调用方给）。 */
    public CellDisclosure present(NodePath path, RoundingRule quantityRounding) {
        Objects.requireNonNull(quantityRounding, "取整规则不能为空");
        ResolvedNode node = nodes.get(path);
        if (node == null || !node.state().standalone()) {
            requireQuantity();
            return CellDisclosure.MASKED;
        }
        return DisclosureKernel.present(DisclosureKernel.aggregate(node.source().contributions()),
                Verdict.DISCLOSABLE, params.disclosure(), quantityRounding);
    }

    /**
     * 某个节点下一级的“其他（合并披露）”这一项给上游看的样子（吨位）。下一级没有合并项时为空。
     * 这一项只有合计，不按再下一级展开，也不带成员的个数（PV-88）。
     */
    public Optional<CellDisclosure> presentOther(NodePath parent) {
        Optional<CellContributions> other = otherOf(parent);
        if (other.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(DisclosureKernel.present(DisclosureKernel.aggregate(other.get()), Verdict.DISCLOSABLE,
                params.disclosure()));
    }

    /** “其他（合并披露）”这一项给上游看的样子（按数量计量）。 */
    public Optional<CellDisclosure> presentOther(NodePath parent, RoundingRule quantityRounding) {
        Objects.requireNonNull(quantityRounding, "取整规则不能为空");
        Optional<CellContributions> other = otherOf(parent);
        if (other.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(DisclosureKernel.present(DisclosureKernel.aggregate(other.get()), Verdict.DISCLOSABLE,
                params.disclosure(), quantityRounding));
    }

    /**
     * 按条件取数（PV-126、PV-22、PV-107）：所选的格子里各自可见的加起来，不可见的不计入并数出有几项。
     * 被合并、已上卷、被追加隐藏、这个范围里没有数据的格子都算“未计入”，不区分原因。
     * 所选的恰好是某个节点下一级的全部成员时，按那个节点整体算。
     *
     * <p>加出来的贡献照样要过内核的 {@code aggregate}、{@code present} 才能给上游。
     *
     * @param selected 所选格子的位置；不能既选一个格子又选它上面或下面的格子
     */
    public PickResult pick(Collection<NodePath> selected) {
        Objects.requireNonNull(selected, "所选的格子不能为空");
        Set<NodePath> chosen = new LinkedHashSet<>(selected);
        for (NodePath path : chosen) {
            for (NodePath up = path; !up.isRoot(); ) {
                up = up.parent();
                if (chosen.contains(up)) {
                    throw new IllegalArgumentException("不能既选一个格子又选它上一级的格子");
                }
            }
        }
        // 一个节点下一级的成员全部选中：换成这个节点整体，原来选的几项记在它名下
        Map<NodePath, Integer> units = new LinkedHashMap<>();
        for (NodePath path : chosen) {
            units.put(path, 1);
        }
        boolean collapsed = true;
        while (collapsed) {
            collapsed = false;
            for (ResolvedNode node : nodes.values()) {
                List<RollupNode> children = node.source().children();
                if (children.isEmpty()) {
                    continue;
                }
                int covered = 0;
                boolean all = true;
                for (RollupNode child : children) {
                    Integer count = units.get(node.path().child(child.key()));
                    if (count == null) {
                        all = false;
                        break;
                    }
                    covered += count;
                }
                if (all) {
                    for (RollupNode child : children) {
                        units.remove(node.path().child(child.key()));
                    }
                    units.put(node.path(), covered);
                    collapsed = true;
                    break;
                }
            }
        }
        List<CellContributions> included = new ArrayList<>();
        int excluded = 0;
        for (Map.Entry<NodePath, Integer> unit : units.entrySet()) {
            ResolvedNode node = nodes.get(unit.getKey());
            if (node != null && node.state().standalone()) {
                included.add(node.source().contributions());
            } else {
                excluded += unit.getValue();
            }
        }
        CellContributions sum = included.isEmpty()
                ? CellContributions.empty(source.contributions().measure())
                : CellContributions.combine(included);
        return new PickResult(sum, excluded);
    }

    /**
     * 按条件取数的结果。
     *
     * @param included      计入的各个格子按企业加起来的贡献；一个都没计入时是空的
     * @param excludedCount 所选项里没有计入的项数，用来提示“所选项中有 X 项因样本不足未计入”
     */
    public record PickResult(CellContributions included, int excludedCount) {
    }

    private Optional<CellContributions> otherOf(NodePath parent) {
        ResolvedNode node = nodes.get(parent);
        if (node == null || !node.state().standalone()) {
            return Optional.empty();
        }
        return node.other();
    }

    private void requireTonnage() {
        if (source.contributions().measure().metering().type() != Metering.Type.TONNAGE) {
            throw new IllegalArgumentException("按数量计量的格子要给出这个品名的取整规则");
        }
    }

    private void requireQuantity() {
        if (source.contributions().measure().metering().type() != Metering.Type.QUANTITY) {
            throw new IllegalArgumentException("吨位的取整只取参数里的吨位修约");
        }
    }

    @Override
    public String toString() {
        return "ResolvedTree[" + source.key() + "，" + nodes.size() + " 个节点，数值已隐去]";
    }
}
