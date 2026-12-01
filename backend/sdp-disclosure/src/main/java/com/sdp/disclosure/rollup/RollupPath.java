package com.sdp.disclosure.rollup;

import com.sdp.disclosure.CellContributions;
import com.sdp.disclosure.Measure;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 一个模板的披露层级路径（PRD 08 第 3.2 节，PV-77、PV-121）：从品名往下有哪几级，每一级两个维度各到多细。
 * 不可变。样本不足时沿它逐级往上，方向由模板定，查询不能改。
 *
 * <p>路径从主数据的 {@code md_dim_rollup} 来（调用方用 {@code DimensionDirectory.rollup(templateId)} 读出来，
 * 逐行转成 {@link PathLevel}）；五个模板的标准路径另见 {@link StandardPaths}。
 *
 * <p><b>只走单链</b>：每一级取分支号为 1 的那个层级。型材在一处有两个并存的层级（“规格（不分段）”和
 * “规格段 × 段”，PV-113），这里只用前一个，后一个记在 {@link #unusedLevels()} 里、不产生任何格子。
 * 并存层级要同时提供得先做 PV-114、PV-115 的联立检查，这个库没有做，所以不提供〔自行决定：从严〕。
 */
public final class RollupPath {

    private final List<PathLevel> chain;
    private final List<PathLevel> unused;

    private RollupPath(List<PathLevel> chain, List<PathLevel> unused) {
        this.chain = List.copyOf(chain);
        this.unused = List.copyOf(unused);
    }

    /**
     * @param levels 一个模板的全部层级，顺序不限
     * @throws IllegalArgumentException 级号不连续、最后一级不是品名、往上不是越来越粗、同一个级号和分支号出现两次
     */
    public static RollupPath of(Collection<PathLevel> levels) {
        Objects.requireNonNull(levels, "层级不能为空");
        Map<Integer, PathLevel> main = new LinkedHashMap<>();
        List<PathLevel> unused = new ArrayList<>();
        List<PathLevel> sorted = new ArrayList<>(levels);
        sorted.sort(Comparator.comparingInt(PathLevel::levelNo).thenComparingInt(PathLevel::branchNo));
        PathLevel previous = null;
        for (PathLevel level : sorted) {
            Objects.requireNonNull(level, "层级里不能有空的");
            if (previous != null && previous.levelNo() == level.levelNo()
                    && previous.branchNo() == level.branchNo()) {
                throw new IllegalArgumentException("同一个级号、分支号只能有一个层级：第 " + level.levelNo() + " 级");
            }
            previous = level;
            if (level.branchNo() == 1) {
                main.put(level.levelNo(), level);
            } else {
                unused.add(level);
            }
        }
        if (main.isEmpty()) {
            throw new IllegalArgumentException("路径至少要有品名这一级");
        }
        List<PathLevel> chain = new ArrayList<>();
        for (int levelNo = 1; levelNo <= main.size(); levelNo++) {
            PathLevel level = main.get(levelNo);
            if (level == null) {
                throw new IllegalArgumentException("路径的级号要从 1 起连续，缺第 " + levelNo + " 级");
            }
            chain.add(level);
        }
        for (PathLevel level : unused) {
            if (!main.containsKey(level.levelNo())) {
                throw new IllegalArgumentException("并存的层级所在的那一级没有分支号为 1 的层级：第 " + level.levelNo() + " 级");
            }
        }
        requireCoarsening(chain);
        return new RollupPath(chain, unused);
    }

    /** 品名以下有几级。 */
    public int depth() {
        return chain.size() - 1;
    }

    /** 走的这条链上的各级，从最细的一级到品名。 */
    public List<PathLevel> levels() {
        return chain;
    }

    /** 并存层级里没有用的那些（型材的“规格段 × 段”）。 */
    public List<PathLevel> unusedLevels() {
        return unused;
    }

    /**
     * 去掉中间的一级，其余各级的级号顺次补上。给“其他品类”用：路径里的“规格段（如已定义）”，
     * 品名没有定义规格段时去掉。去不去由主数据定，不能看某个范围里有没有数据来定。
     *
     * @param levelNo 要去掉的那一级，不能是品名
     */
    public RollupPath without(int levelNo) {
        if (levelNo < 1 || levelNo >= chain.size()) {
            throw new IllegalArgumentException("只能去掉品名以下的某一级");
        }
        List<PathLevel> kept = new ArrayList<>();
        for (PathLevel level : chain) {
            if (level.levelNo() != levelNo) {
                kept.add(renumbered(level, levelNo));
            }
        }
        for (PathLevel level : unused) {
            if (level.levelNo() != levelNo) {
                kept.add(renumbered(level, levelNo));
            }
        }
        return of(kept);
    }

    /**
     * 把一个范围（一个地区、一个时间段、一个度量）里一个品名最细一级的格子，沿这条路径排成一棵树。
     * 上面各级的贡献都是把下面的按企业加起来得到的。
     *
     * @param productKey    品名的标识
     * @param productSortNo 品名的排序号
     * @param facts         最细一级的各个格子；同一个格子给了几行的，按企业相加
     * @throws IllegalArgumentException 没有数据（没有数据的范围不用建树）；各行的度量不同；
     *                                  同一个成员在不同的行里排序号不同
     */
    public RollupNode tree(String productKey, long productSortNo, Collection<LeafFact> facts) {
        Objects.requireNonNull(facts, "格子不能为空");
        if (facts.isEmpty()) {
            throw new IllegalArgumentException("没有数据的范围不用建树");
        }
        Draft root = new Draft(productKey, productSortNo);
        Measure measure = null;
        for (LeafFact fact : facts) {
            Objects.requireNonNull(fact, "格子里不能有空的");
            if (measure == null) {
                measure = fact.contributions().measure();
            }
            Draft node = root;
            // 从品名的下一级往最细的一级走；给不出成员的那一级起，这一行数据留在上一级
            for (int index = chain.size() - 2; index >= 0; index--) {
                DimMember member = memberAt(fact, chain.get(index), chain.get(index + 1));
                if (member == null) {
                    break;
                }
                node = node.child(member);
            }
            node.own.add(fact.contributions());
        }
        return root.toNode(measure);
    }

    /** 这一级相对上一级新分出来的成员；有一个维度给不出成员时为 null。 */
    private static DimMember memberAt(LeafFact fact, PathLevel level, PathLevel coarser) {
        DimMember first = null;
        DimMember second = null;
        boolean firstRefined = level.dim1Grain() != coarser.dim1Grain();
        boolean secondRefined = level.dim2Grain() != coarser.dim2Grain();
        if (firstRefined) {
            first = fact.member(1, level.dim1Grain());
            if (first == null) {
                return null;
            }
        }
        if (secondRefined) {
            second = fact.member(2, level.dim2Grain());
            if (second == null) {
                return null;
            }
        }
        if (firstRefined && secondRefined) {
            return new DimMember(first.key() + "×" + second.key(), first.sortNo());
        }
        return firstRefined ? first : second;
    }

    private static PathLevel renumbered(PathLevel level, int removed) {
        int levelNo = level.levelNo() > removed ? level.levelNo() - 1 : level.levelNo();
        return new PathLevel(levelNo, level.branchNo(), level.label(), level.dim1Grain(), level.dim2Grain());
    }

    private static void requireCoarsening(List<PathLevel> chain) {
        PathLevel top = chain.get(chain.size() - 1);
        if (top.dim1Grain() != Grain.ALL || (top.dim2Grain() != Grain.ALL && top.dim2Grain() != Grain.NONE)) {
            throw new IllegalArgumentException("路径的最后一级要是品名（两个维度都不分）");
        }
        boolean hasSecond = top.dim2Grain() != Grain.NONE;
        for (int index = 0; index < chain.size(); index++) {
            PathLevel level = chain.get(index);
            if ((level.dim2Grain() != Grain.NONE) != hasSecond) {
                throw new IllegalArgumentException("第二维度要么各级都有，要么各级都没有：第 " + level.levelNo() + " 级");
            }
            if (index == 0) {
                continue;
            }
            PathLevel finer = chain.get(index - 1);
            int first = level.dim1Grain().coarseness() - finer.dim1Grain().coarseness();
            int second = level.dim2Grain().coarseness() - finer.dim2Grain().coarseness();
            if (first < 0 || second < 0 || first + second == 0) {
                throw new IllegalArgumentException("路径往上要一级比一级粗：第 " + level.levelNo() + " 级");
            }
        }
    }

    /** 建树时的中间形态。 */
    private static final class Draft {

        private final String key;
        private final long sortNo;
        private final Map<String, Draft> children = new LinkedHashMap<>();
        private final List<CellContributions> own = new ArrayList<>();

        private Draft(String key, long sortNo) {
            this.key = key;
            this.sortNo = sortNo;
        }

        private Draft child(DimMember member) {
            Draft child = children.computeIfAbsent(member.key(), key -> new Draft(key, member.sortNo()));
            if (child.sortNo != member.sortNo()) {
                throw new IllegalArgumentException("同一个成员的排序号前后不一致：" + member.key());
            }
            return child;
        }

        private RollupNode toNode(Measure measure) {
            CellContributions here = own.isEmpty() ? CellContributions.empty(measure)
                    : CellContributions.combine(own);
            if (children.isEmpty()) {
                return RollupNode.leaf(key, sortNo, here);
            }
            List<RollupNode> nodes = new ArrayList<>();
            for (Draft child : children.values()) {
                nodes.add(child.toNode(measure));
            }
            return RollupNode.branch(key, sortNo, nodes, here);
        }
    }

    @Override
    public String toString() {
        List<String> labels = new ArrayList<>();
        for (PathLevel level : chain) {
            labels.add(level.label());
        }
        return "RollupPath" + labels;
    }
}
