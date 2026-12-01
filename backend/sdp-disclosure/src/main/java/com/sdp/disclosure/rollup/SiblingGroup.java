package com.sdp.disclosure.rollup;

import com.sdp.disclosure.CellContributions;
import com.sdp.disclosure.CellStats;
import com.sdp.disclosure.DisclosureKernel;
import com.sdp.disclosure.DisclosureParams;
import com.sdp.disclosure.MeasureKind;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * 同一个父节点下的一组成员怎么合并、什么时候整组上卷（PRD 08 第 3.1 节，PV-82、PV-10、PV-11、PV-122）。
 *
 * <p>做法：不能单独显示的成员先放到一起，再从可见的成员里由小到大往里拉，每拉一个就把这一堆
 * {@link CellContributions#combine 重新合并}、重新聚合、重新判定，直到合并项满足门槛；拉完还不满足，
 * 或者剩下能单独显示的成员太少，整组上卷。合并项的判定从企业一级的贡献重算，不拿各成员已有的判定结果推（13.6）。
 *
 * <p>不能单独显示的成员有四种，结果里不区分：
 * <ul>
 *   <li>自己不满足门槛的（企业数不足、占比过高）；</li>
 *   <li>没有数据的：和样本不足一样处理，不显示成 0〔自行决定：从严，OQ-214〕；</li>
 *   <li>被调用方指定“不单独显示”的：上下级地区的追加屏蔽（PV-132）、时间序列和跨周期的范围（PV-127、PV-133）
 *       要求它在这个范围里也隐藏；</li>
 *   <li>父节点上有、落不到任何成员头上的数据（清单以外的规格这一类）：当作一个永远不单独显示的成员，
 *       不然父节点的数减去各成员的数就是它〔自行决定：从严，PV-85〕。</li>
 * </ul>
 *
 * <p>结果只由入参决定，成员的先后顺序不影响结果：数值相同的先取固定顺序在前的，再取标识小的（PV-87）。
 */
public final class SiblingGroup {

    private SiblingGroup() {
    }

    /**
     * 品类维度上的一组成员（品名下的各规格、一个规格下的各壁厚……）。照 PRD 08 第 3.1 节：
     * 有不能单独显示的成员时，一定再拉一个最小的可见成员一起合并（只有一个不足时也是，PV-10）；
     * 合并以后能单独显示的成员少于“上卷保留成员数”，或者合并项仍不满足门槛，整组上卷。
     *
     * <p>被指定不单独显示的成员自己满足门槛时，它就是那个“一起合并的可见成员”，不再另拉；
     * 但合并项里有数据的成员只有一个时一定再拉一个，否则父节点的数减去可见成员就是它。
     *
     * @param members      这一组的全部成员（不是筛选以后的：成员筛选不改变划分，PV-98）
     * @param residual     父节点上落不到任何成员头上的数据；没有传 null 或空的
     * @param forcedHidden 被指定不单独显示的成员的标识；不在这一组里的标识不起作用
     */
    public static GroupOutcome resolveCategory(List<GroupMember> members, CellContributions residual,
                                               Set<String> forcedHidden, RollupParams params) {
        Objects.requireNonNull(params, "门槛不能为空");
        return resolve(members, residual, forcedHidden, params.disclosure(), params.minStandaloneMembers(), true);
    }

    /**
     * 品类维度以外的一组并列的行（品名一级和以上的各个地区这一类）的补充屏蔽，PRD 08 第 1.1 节第 9 步：
     * 被屏蔽的格子能由“合计 − 其余”得出时，把它和最小的可见项合并为“其他（合并披露）”，仍不满足的继续合并下一个最小的。
     *
     * <p>和品类维度的区别：不会因为剩下的成员少而上卷（地区、时间不自动变粗，PV-84）；被屏蔽的有数据的格子
     * 不止一个、它们合起来已经满足门槛时，不再拉可见的格子（“合计 − 其余”得到的本来就是一个满足门槛的数）。
     * PRD 只写了“只有一个格子被屏蔽”的情形；被屏蔽的不止一个、合起来仍不满足门槛时，这里同样接着合并
     * 〔自行决定：从严〕。全部拉完仍不满足时结果是 {@link GroupOutcome.Kind#ROLLED_UP}：只剩合计可以显示。
     *
     * <p>调用的前提是合计本身可见；合计被屏蔽时各成员怎么显示不归这里。
     */
    public static GroupOutcome resolveSupplementary(List<GroupMember> members, CellContributions residual,
                                                    Set<String> forcedHidden, DisclosureParams params) {
        return resolve(members, residual, forcedHidden, params, 0, false);
    }

    private static GroupOutcome resolve(List<GroupMember> members, CellContributions residual,
                                        Set<String> forcedHidden, DisclosureParams params, int minStandalone,
                                        boolean alwaysPullOne) {
        Objects.requireNonNull(members, "成员不能为空");
        Objects.requireNonNull(forcedHidden, "被指定不单独显示的成员不能为 null，没有就传空集合");
        Objects.requireNonNull(params, "门槛不能为空");
        requireDistinctVolumeMembers(members, residual);

        List<Judged> hidden = new ArrayList<>();
        List<Judged> visible = new ArrayList<>();
        for (GroupMember member : members) {
            CellStats stats = DisclosureKernel.aggregate(member.contributions());
            boolean passes = DisclosureKernel.judge(stats, params).disclosable();
            Judged judged = new Judged(member, stats, passes);
            if (passes && !forcedHidden.contains(member.key())) {
                visible.add(judged);
            } else {
                hidden.add(judged);
            }
        }
        boolean residualHasData = residual != null && !residual.hasNoData();
        if (hidden.isEmpty() && !residualHasData) {
            return new GroupOutcome(GroupOutcome.Kind.ALL_STANDALONE, keysInFixedOrder(visible), List.of(),
                    Optional.empty());
        }
        visible.sort(SMALLEST_FIRST);

        // 要保护的成员：自己不能露出来、又确实有数据的。被拉进来作伴的成员不算
        int protectedWithData = residualHasData ? 1 : 0;
        int membersWithData = residualHasData ? 1 : 0;
        boolean hasCompanion = false;
        for (Judged judged : hidden) {
            if (!judged.stats().hasNoData()) {
                protectedWithData++;
                membersWithData++;
            }
            hasCompanion |= judged.passes();
        }

        if (alwaysPullOne && !hasCompanion && !visible.isEmpty()) {
            hidden.add(visible.remove(0));
            membersWithData++;
        }
        CellContributions other;
        boolean acceptable;
        while (true) {
            other = combine(hidden, residual, residualHasData);
            acceptable = DisclosureKernel.judge(DisclosureKernel.aggregate(other), params).disclosable()
                    && (protectedWithData == 0 || membersWithData >= 2);
            if (acceptable || visible.isEmpty()) {
                break;
            }
            hidden.add(visible.remove(0));
            membersWithData++;
        }
        if (!acceptable || visible.size() < minStandalone) {
            return new GroupOutcome(GroupOutcome.Kind.ROLLED_UP, List.of(), List.of(), Optional.empty());
        }
        return new GroupOutcome(GroupOutcome.Kind.MERGED, keysInFixedOrder(visible), keysInFixedOrder(hidden),
                Optional.of(other));
    }

    private static CellContributions combine(List<Judged> hidden, CellContributions residual, boolean withResidual) {
        List<CellContributions> cells = new ArrayList<>();
        for (Judged judged : hidden) {
            cells.add(judged.member().contributions());
        }
        if (withResidual) {
            cells.add(residual);
        }
        return CellContributions.combine(cells);
    }

    private static void requireDistinctVolumeMembers(List<GroupMember> members, CellContributions residual) {
        Set<String> keys = new HashSet<>();
        for (GroupMember member : members) {
            Objects.requireNonNull(member, "成员里不能有空的");
            if (!keys.add(member.key())) {
                throw new IllegalArgumentException("同一组里成员的标识不能重复");
            }
            requireVolume(member.contributions());
        }
        if (residual != null) {
            requireVolume(residual);
        }
    }

    static void requireVolume(CellContributions contributions) {
        if (contributions.measure().kind() == MeasureKind.PRICED_SALES) {
            throw new IllegalArgumentException("这里只处理销量和库存量的合并上卷；价格的合并要带着量的结果按 k_价判定，不在这里");
        }
    }

    private static List<String> keysInFixedOrder(List<Judged> judged) {
        List<Judged> ordered = new ArrayList<>(judged);
        ordered.sort(FIXED_ORDER);
        List<String> keys = new ArrayList<>(ordered.size());
        for (Judged one : ordered) {
            keys.add(one.member().key());
        }
        return keys;
    }

    private static final Comparator<Judged> FIXED_ORDER = Comparator
            .comparingLong((Judged judged) -> judged.member().sortNo())
            .thenComparing(judged -> judged.member().key());

    /** “最小的可见项”：按没取整的合计从小到大，数值相同的按成员的固定顺序。 */
    private static final Comparator<Judged> SMALLEST_FIRST = Comparator
            .comparing((Judged judged) -> judged.stats().total())
            .thenComparing(FIXED_ORDER);

    private record Judged(GroupMember member, CellStats stats, boolean passes) {
    }
}
