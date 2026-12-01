package com.sdp.disclosure.rollup;

import static com.sdp.disclosure.rollup.RollupFixtures.disclosure;
import static com.sdp.disclosure.rollup.RollupFixtures.even;
import static com.sdp.disclosure.rollup.RollupFixtures.none;
import static com.sdp.disclosure.rollup.RollupFixtures.passes;
import static com.sdp.disclosure.rollup.RollupFixtures.sales;
import static com.sdp.disclosure.rollup.RollupFixtures.total;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.disclosure.CellContributions;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * 一组同父成员的合并规则，穷举对照。几种有代表性的成员（没有数据、企业太少、优势度过高、刚好够、明显够）
 * 排出 1 至 4 个成员的全部组合，再乘上“指定不单独显示”的全部子集、三种“余下的数据”、上卷保留成员数 1 至 3、
 * 两种用法，逐个和这里另写的一份算法比。
 *
 * <p>对照的算法不照着被测代码一步一步拉成员，而是直接照规则的定义找答案：把可见成员按数值从小到大排好，
 * 逐个试“并进最小的 j 个”，取满足条件的最小的 j。
 */
@Timeout(value = 180, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class SiblingGroupExhaustiveTest {

    /** 成员的几种样子。企业编号故意有重叠，合并以后企业数不是简单相加。 */
    private static final List<CellContributions> PALETTE = List.of(
            none(),
            sales(1, "40"),
            sales(2, "10", "10", "10"),
            // 5 家，但第一家占到一半以上
            sales(1, "500", "20", "20", "20", "20"),
            even(1, 5, "30"),
            even(3, 6, "25"),
            even(1, 8, "60"));

    private static final List<CellContributions> RESIDUALS = List.of(none(), sales(9, "15"), even(4, 5, "12"));

    private static final Comparator<GroupMember> FIXED = Comparator.comparingLong(GroupMember::sortNo)
            .thenComparing(GroupMember::key);

    private record Expected(GroupOutcome.Kind kind, List<String> standalone, List<String> merged,
                            Optional<CellContributions> other) {
    }

    private static Expected expected(List<GroupMember> members, CellContributions residual, Set<String> forced,
                                     int keep, boolean category) {
        List<GroupMember> hidden = new ArrayList<>();
        List<GroupMember> visible = new ArrayList<>();
        boolean companion = false;
        int protectedWithData = residual.hasNoData() ? 0 : 1;
        for (GroupMember member : members) {
            boolean ok = passes(member.contributions());
            if (ok && !forced.contains(member.key())) {
                visible.add(member);
            } else {
                hidden.add(member);
                companion |= ok;
                protectedWithData += member.contributions().hasNoData() ? 0 : 1;
            }
        }
        if (hidden.isEmpty() && residual.hasNoData()) {
            visible.sort(FIXED);
            return new Expected(GroupOutcome.Kind.ALL_STANDALONE, keys(visible), List.of(), Optional.empty());
        }
        visible.sort(Comparator.comparing((GroupMember member) -> total(member.contributions())).thenComparing(FIXED));
        // 品类维度：不足的成员至少要和一个满足门槛的成员合并（3.1 第 2 步），除非隐藏的里面本来就有满足门槛的
        int least = category && !companion && !visible.isEmpty() ? 1 : 0;
        for (int pulled = least; pulled <= visible.size(); pulled++) {
            List<CellContributions> parts = new ArrayList<>();
            hidden.forEach(member -> parts.add(member.contributions()));
            visible.subList(0, pulled).forEach(member -> parts.add(member.contributions()));
            parts.add(residual);
            CellContributions other = CellContributions.combine(parts);
            boolean acceptable = passes(other) && (protectedWithData == 0 || protectedWithData + pulled >= 2);
            if (!acceptable) {
                continue;
            }
            if (visible.size() - pulled < keep) {
                break;
            }
            List<GroupMember> merged = new ArrayList<>(hidden);
            merged.addAll(visible.subList(0, pulled));
            merged.sort(FIXED);
            List<GroupMember> standalone = new ArrayList<>(visible.subList(pulled, visible.size()));
            standalone.sort(FIXED);
            return new Expected(GroupOutcome.Kind.MERGED, keys(standalone), keys(merged), Optional.of(other));
        }
        return new Expected(GroupOutcome.Kind.ROLLED_UP, List.of(), List.of(), Optional.empty());
    }

    private static List<String> keys(List<GroupMember> members) {
        List<String> keys = new ArrayList<>();
        members.forEach(member -> keys.add(member.key()));
        return keys;
    }

    @Test
    void everyCombination_matchesTheRuleWrittenAsASearch() {
        int cases = 0;
        int[] kinds = new int[GroupOutcome.Kind.values().length];
        for (int size = 1; size <= 4; size++) {
            int combinations = (int) Math.pow(PALETTE.size(), size);
            for (int code = 0; code < combinations; code++) {
                List<GroupMember> members = new ArrayList<>();
                int rest = code;
                for (int position = 0; position < size; position++) {
                    // 排序号故意和数值大小的顺序相反，数值相同时才轮到它
                    members.add(new GroupMember("m" + position, 100 - position, PALETTE.get(rest % PALETTE.size())));
                    rest /= PALETTE.size();
                }
                for (int mask = 0; mask < (1 << size); mask++) {
                    Set<String> forced = new LinkedHashSet<>();
                    for (int position = 0; position < size; position++) {
                        if ((mask & (1 << position)) != 0) {
                            forced.add("m" + position);
                        }
                    }
                    for (CellContributions residual : RESIDUALS) {
                        for (int keep = 1; keep <= 3; keep++) {
                            GroupOutcome category = SiblingGroup.resolveCategory(members, residual, forced,
                                    new RollupParams(disclosure(), keep));
                            assertSame(category, expected(members, residual, forced, keep, true), members, forced,
                                    keep);
                            kinds[category.kind().ordinal()]++;
                            cases++;
                        }
                        GroupOutcome supplementary = SiblingGroup.resolveSupplementary(members, residual, forced,
                                disclosure());
                        assertSame(supplementary, expected(members, residual, forced, 0, false), members, forced, 0);
                        cases++;
                    }
                }
            }
        }
        assertThat(cases).isGreaterThan(400_000);
        // 全部单独显示只有一种情形：成员都是后三种（满足门槛）、没有指定隐藏、没有余下的数据。
        // 这样的组合有 3 + 9 + 27 + 81 = 120 个，乘上保留成员数的 3 个取值
        assertThat(kinds[GroupOutcome.Kind.ALL_STANDALONE.ordinal()]).isEqualTo(360);
        assertThat(kinds[GroupOutcome.Kind.MERGED.ordinal()]).isGreaterThan(1000);
        assertThat(kinds[GroupOutcome.Kind.ROLLED_UP.ordinal()]).isGreaterThan(1000);
    }

    private static void assertSame(GroupOutcome actual, Expected expected, List<GroupMember> members,
                                   Set<String> forced, int keep) {
        if (actual.kind() == expected.kind() && actual.standalone().equals(expected.standalone())
                && actual.merged().equals(expected.merged()) && actual.other().equals(expected.other())) {
            return;
        }
        List<String> shape = new ArrayList<>();
        for (GroupMember member : members) {
            shape.add(member.key() + "=" + PALETTE.indexOf(member.contributions()));
        }
        assertThat(actual.kind() + " " + actual.standalone() + " " + actual.merged())
                .as("成员 %s，指定隐藏 %s，保留成员数 %d", shape, forced, keep)
                .isEqualTo(expected.kind() + " " + expected.standalone() + " " + expected.merged());
        assertThat(actual.other()).as("成员 %s，指定隐藏 %s，保留成员数 %d", shape, forced, keep)
                .isEqualTo(expected.other());
    }
}
