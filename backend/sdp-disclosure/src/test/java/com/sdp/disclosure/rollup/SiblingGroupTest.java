package com.sdp.disclosure.rollup;

import static com.sdp.disclosure.rollup.RollupFixtures.disclosure;
import static com.sdp.disclosure.rollup.RollupFixtures.even;
import static com.sdp.disclosure.rollup.RollupFixtures.member;
import static com.sdp.disclosure.rollup.RollupFixtures.none;
import static com.sdp.disclosure.rollup.RollupFixtures.params;
import static com.sdp.disclosure.rollup.RollupFixtures.passes;
import static com.sdp.disclosure.rollup.RollupFixtures.sales;
import static com.sdp.disclosure.rollup.RollupFixtures.total;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.disclosure.CellContributions;
import com.sdp.disclosure.Measure;
import com.sdp.disclosure.rollup.GroupOutcome.Kind;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * 一组同父成员的合并与上卷：PRD 08 第 3.1 节的五步、PV-10、PV-11、PV-82、PV-122，和第 1.1 节第 9 步的补充屏蔽。
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class SiblingGroupTest {

    private static GroupOutcome category(List<GroupMember> members) {
        return SiblingGroup.resolveCategory(members, null, Set.of(), params());
    }

    // ------------------------------------------------------------ 第 3.1 节第 1 步：全部满足

    @Test
    void allMembersPassingAreDisclosedOneByOne() {
        GroupOutcome outcome = category(List.of(
                member("2.75", 10, even(1, 6, "10")),
                member("3.0", 20, even(1, 5, "20")),
                member("3.5", 30, even(3, 8, "5"))));
        assertThat(outcome.kind()).isEqualTo(Kind.ALL_STANDALONE);
        assertThat(outcome.standalone()).containsExactly("2.75", "3.0", "3.5");
        assertThat(outcome.merged()).isEmpty();
        assertThat(outcome.other()).isEmpty();
    }

    // ------------------------------------------------------------ 第 2 步：和最小的可见成员合并

    @Test
    void appendixC_rowMerge_insufficientCellJoinsTheSmallestVisibleOne() {
        // 附录 C“不分段：行内合并”：DN50 的壁厚 3.5 只有 2 家，其余壁厚都满足
        GroupOutcome outcome = category(List.of(
                member("2.75", 10, even(1, 6, "100")),
                member("3.0", 20, even(1, 6, "30")),
                member("3.5", 30, even(7, 2, "40")),
                member("4.0", 40, even(1, 6, "50"))));
        assertThat(outcome.kind()).isEqualTo(Kind.MERGED);
        assertThat(outcome.merged()).containsExactly("3.0", "3.5");
        assertThat(outcome.standalone()).containsExactly("2.75", "4.0");
        // 规格合计减去可见的格子，得到的是这个合并项；它是从企业一级重新加的，自己满足门槛
        assertThat(total(outcome.other().orElseThrow())).isEqualByComparingTo("260");
        assertThat(passes(outcome.other().orElseThrow())).isTrue();
    }

    @Test
    void severalInsufficientMembersStillPullOneVisibleMember() {
        // 第 3.1 节第 2 步的原文不设条件：两个不足的成员合起来已经 6 家，仍然要拉一个可见的一起合并
        GroupOutcome outcome = category(List.of(
                member("a", 10, even(1, 3, "10")),
                member("b", 20, even(4, 3, "10")),
                member("c", 30, even(1, 6, "5")),
                member("d", 40, even(1, 6, "50")),
                member("e", 50, even(1, 6, "60"))));
        assertThat(passes(CellContributions.combine(List.of(even(1, 3, "10"), even(4, 3, "10"))))).isTrue();
        assertThat(outcome.merged()).containsExactly("a", "b", "c");
        assertThat(outcome.standalone()).containsExactly("d", "e");
    }

    @Test
    void mergedItemIsJudgedAgainAndKeepsPullingUntilItPasses() {
        // PV-11：一家独大的成员和最小的可见成员合起来，最大一家仍超过 50%，接着拉下一个最小的
        GroupOutcome outcome = category(List.of(
                member("bad", 10, sales(1, "500")),
                member("s", 20, even(2, 5, "20")),
                member("m", 30, even(2, 5, "90")),
                member("l", 40, even(2, 6, "200")),
                member("xl", 50, even(2, 6, "300"))));
        // bad + s：500 / 600 超过 50%；再加 m：500 / 1050 不超过，前两家 590 / 1050 不超过 80%
        assertThat(outcome.kind()).isEqualTo(Kind.MERGED);
        assertThat(outcome.merged()).containsExactly("bad", "s", "m");
        assertThat(outcome.standalone()).containsExactly("l", "xl");
        assertThat(passes(outcome.other().orElseThrow())).isTrue();
    }

    @Test
    void mergedItemIsReaggregatedFromEnterprisesNotInferredFromMemberResults() {
        // 13.6：不足的成员 3 家、最小的可见成员 5 家，是同样的企业：合起来还是 5 家，不是 8 家；
        // 其中一家在两格里都最大，合起来占比超过 50%，要接着拉
        GroupOutcome outcome = category(List.of(
                member("bad", 10, sales(1, "300", "10", "10")),
                member("s", 20, sales(1, "100", "50", "50", "50", "50")),
                member("m", 30, even(6, 5, "100")),
                member("l", 40, even(6, 5, "400")),
                member("xl", 50, even(6, 5, "500"))));
        assertThat(passes(sales(1, "100", "50", "50", "50", "50"))).isTrue();
        // bad + s：第 1 家 400，合计 620，超过 50%
        assertThat(outcome.merged()).containsExactly("bad", "s", "m");
        assertThat(passes(outcome.other().orElseThrow())).isTrue();
    }

    // ------------------------------------------------------------ 第 3 步：整组上卷

    @Test
    void groupRollsUpWhenTooFewStandaloneMembersRemain() {
        // 合并以后只剩 1 个能单独显示，少于上卷保留成员数 2
        List<GroupMember> members = List.of(
                member("a", 10, even(1, 2, "10")),
                member("b", 20, even(1, 6, "20")),
                member("c", 30, even(1, 6, "30")));
        assertThat(category(members).kind()).isEqualTo(Kind.ROLLED_UP);
        assertThat(category(members).standalone()).isEmpty();
        assertThat(category(members).merged()).isEmpty();
        assertThat(category(members).other()).isEmpty();
        // 保留成员数是 1 时同样的数据不上卷
        GroupOutcome keepOne = SiblingGroup.resolveCategory(members, null, Set.of(), params(1));
        assertThat(keepOne.kind()).isEqualTo(Kind.MERGED);
        assertThat(keepOne.standalone()).containsExactly("c");
        // 保留成员数是 3 时，四个成员里合并掉两个也要上卷
        List<GroupMember> four = new ArrayList<>(members);
        four.add(member("d", 40, even(1, 6, "40")));
        assertThat(SiblingGroup.resolveCategory(four, null, Set.of(), params()).kind()).isEqualTo(Kind.MERGED);
        assertThat(SiblingGroup.resolveCategory(four, null, Set.of(), params(3)).kind()).isEqualTo(Kind.ROLLED_UP);
    }

    @Test
    void groupRollsUpWhenMergedItemNeverPasses() {
        // 一家独大，把可见的全部拉进来仍超过 50%
        GroupOutcome outcome = category(List.of(
                member("bad", 10, sales(1, "5000")),
                member("a", 20, even(2, 5, "20")),
                member("b", 30, even(2, 5, "30")),
                member("c", 40, even(2, 5, "40"))));
        assertThat(outcome.kind()).isEqualTo(Kind.ROLLED_UP);
    }

    @Test
    void groupWithNoVisibleMemberRollsUp() {
        GroupOutcome outcome = category(List.of(
                member("a", 10, even(1, 2, "10")),
                member("b", 20, even(3, 2, "10")),
                member("c", 30, even(5, 2, "10"))));
        assertThat(outcome.kind()).isEqualTo(Kind.ROLLED_UP);
    }

    // ------------------------------------------------------------ 结果确定（PV-87）

    @Test
    void equalValuesAreBrokenByFixedOrderThenKeyAndInputOrderDoesNotMatter() {
        List<GroupMember> members = new ArrayList<>(List.of(
                member("bad", 5, even(20, 2, "10")),
                member("x", 30, even(1, 6, "10")),
                member("y", 20, even(1, 6, "10")),
                member("z", 20, even(1, 6, "10.0")),
                member("w", 40, even(1, 6, "70"))));
        GroupOutcome expected = category(members);
        // 三个可见成员都是 60：先取固定顺序小的（20），再取标识小的（y）
        assertThat(expected.merged()).containsExactly("bad", "y");
        assertThat(expected.standalone()).containsExactly("z", "x", "w");
        Random random = new Random(20261201L);
        for (int i = 0; i < 50; i++) {
            Collections.shuffle(members, random);
            assertThat(category(members)).isEqualTo(expected);
        }
    }

    // ------------------------------------------------------------ 没有数据的成员、余下的数据

    @Test
    void memberWithoutDataIsTreatedLikeAnInsufficientOne() {
        // 没有数据的成员不显示成 0：和样本不足一样进“其他”，并且同样拉一个可见的成员
        GroupOutcome outcome = category(List.of(
                member("empty", 10, none()),
                member("a", 20, even(1, 6, "10")),
                member("b", 30, even(1, 6, "20")),
                member("c", 40, even(1, 6, "30"))));
        assertThat(outcome.kind()).isEqualTo(Kind.MERGED);
        assertThat(outcome.merged()).containsExactly("empty", "a");
        assertThat(outcome.standalone()).containsExactly("b", "c");
    }

    @Test
    void dataNotAttributableToAnyMemberIsNeverDerivable() {
        // 父节点上有 2 家企业的数据落不到任何成员头上：不处理的话，父节点减去三个可见成员就是它
        List<GroupMember> members = List.of(
                member("a", 10, even(1, 6, "10")),
                member("b", 20, even(1, 6, "20")),
                member("c", 30, even(1, 6, "30")));
        GroupOutcome outcome = SiblingGroup.resolveCategory(members, even(40, 2, "15"), Set.of(), params());
        assertThat(outcome.kind()).isEqualTo(Kind.MERGED);
        assertThat(outcome.merged()).containsExactly("a");
        assertThat(total(outcome.other().orElseThrow())).isEqualByComparingTo("90");
        // 余下的数据是空的时候不影响
        assertThat(SiblingGroup.resolveCategory(members, none(), Set.of(), params()).kind())
                .isEqualTo(Kind.ALL_STANDALONE);
    }

    // ------------------------------------------------------------ 指定不单独显示的成员

    @Test
    void forcedMemberAloneStillPullsAnotherSoItCannotBeDerived() {
        // 只有它一个被隐藏：父节点减去其余可见成员就是它，所以一定再拉一个
        GroupOutcome outcome = SiblingGroup.resolveCategory(List.of(
                member("a", 10, even(1, 6, "10")),
                member("b", 20, even(1, 6, "20")),
                member("c", 30, even(1, 6, "30")),
                member("d", 40, even(1, 6, "40"))), null, Set.of("c"), params());
        assertThat(outcome.kind()).isEqualTo(Kind.MERGED);
        assertThat(outcome.merged()).containsExactly("a", "c");
        assertThat(outcome.standalone()).containsExactly("b", "d");
    }

    @Test
    void forcedMemberThatPassesServesAsTheCompanionOfAnInsufficientOne() {
        GroupOutcome outcome = SiblingGroup.resolveCategory(List.of(
                member("bad", 5, even(20, 2, "10")),
                member("a", 10, even(1, 6, "10")),
                member("b", 20, even(1, 6, "20")),
                member("c", 30, even(1, 6, "30")),
                member("d", 40, even(1, 6, "40"))), null, Set.of("c"), params());
        assertThat(outcome.merged()).containsExactly("bad", "c");
        assertThat(outcome.standalone()).containsExactly("a", "b", "d");
    }

    @Test
    void forcedMemberThatIsItselfInsufficientChangesNothing() {
        List<GroupMember> members = List.of(
                member("bad", 5, even(20, 2, "10")),
                member("a", 10, even(1, 6, "10")),
                member("b", 20, even(1, 6, "20")),
                member("c", 30, even(1, 6, "30")));
        assertThat(SiblingGroup.resolveCategory(members, null, Set.of("bad", "不在这一组"), params()))
                .isEqualTo(category(members));
    }

    @Test
    void outcomeDoesNotTellWhyAMemberIsHidden() {
        // 一个是样本不足，一个是被指定隐藏：结果的形状完全一样，只有成员不同
        GroupOutcome natural = category(List.of(
                member("x", 10, even(20, 2, "10")),
                member("a", 20, even(1, 6, "10")),
                member("b", 30, even(1, 6, "20")),
                member("c", 40, even(1, 6, "30"))));
        GroupOutcome forced = SiblingGroup.resolveCategory(List.of(
                member("x", 10, even(20, 6, "1")),
                member("a", 20, even(1, 6, "10")),
                member("b", 30, even(1, 6, "20")),
                member("c", 40, even(1, 6, "30"))), null, Set.of("x"), params());
        assertThat(natural.kind()).isEqualTo(forced.kind());
        assertThat(natural.merged()).isEqualTo(forced.merged());
        assertThat(natural.standalone()).isEqualTo(forced.standalone());
    }

    // ------------------------------------------------------------ 第 1.1 节第 9 步：品名一级地区行的补充屏蔽

    private static GroupOutcome supplementary(List<GroupMember> members) {
        return SiblingGroup.resolveSupplementary(members, null, Set.of(), disclosure());
    }

    @Test
    void appendixC_totalMinusRest_singleMaskedCityJoinsTheSmallestVisibleCity() {
        // 附录 C“合计倒推”：某省下 10 个市仅 1 个市被屏蔽
        List<GroupMember> cities = new ArrayList<>();
        cities.add(member("320500", 320500, even(100, 3, "40")));
        for (int i = 1; i <= 9; i++) {
            cities.add(member(String.valueOf(320500 + i * 100), 320500 + i * 100, even(1, 6, String.valueOf(i * 10))));
        }
        GroupOutcome outcome = supplementary(cities);
        assertThat(outcome.kind()).isEqualTo(Kind.MERGED);
        assertThat(outcome.merged()).containsExactly("320500", "320600");
        assertThat(outcome.standalone()).hasSize(8);
        assertThat(passes(outcome.other().orElseThrow())).isTrue();
    }

    @Test
    void supplementary_severalMaskedCellsThatPassTogetherNeedNoVisibleCell() {
        // 两个被屏蔽的市合起来 6 家、满足门槛：“合计 − 其余”得到的是这个满足门槛的数，不再拉可见的市
        GroupOutcome outcome = supplementary(List.of(
                member("a", 1, even(1, 3, "10")),
                member("b", 2, even(4, 3, "10")),
                member("c", 3, even(1, 6, "5")),
                member("d", 4, even(1, 6, "50"))));
        assertThat(outcome.merged()).containsExactly("a", "b");
        assertThat(outcome.standalone()).containsExactly("c", "d");
    }

    @Test
    void supplementary_severalMaskedCellsThatFailTogetherKeepMerging() {
        // PRD 只写了“只有一个格子被屏蔽”；两个被屏蔽的合起来只有 2 家时，“合计 − 其余”就是这 2 家，同样要合并
        GroupOutcome outcome = supplementary(List.of(
                member("a", 1, sales(1, "10")),
                member("b", 2, sales(2, "10")),
                member("c", 3, even(3, 6, "5")),
                member("d", 4, even(3, 6, "50"))));
        assertThat(outcome.merged()).containsExactly("a", "b", "c");
        assertThat(outcome.standalone()).containsExactly("d");
    }

    @Test
    void supplementary_neverRollsUpForFewMembersButEndsWithTotalOnlyWhenNothingHelps() {
        // 地区不自动变粗（PV-84）：只剩一个可见的市也不上卷
        GroupOutcome one = supplementary(List.of(
                member("a", 1, even(1, 2, "10")),
                member("b", 2, even(3, 6, "5")),
                member("c", 3, even(3, 6, "50"))));
        assertThat(one.kind()).isEqualTo(Kind.MERGED);
        assertThat(one.standalone()).containsExactly("c");
        // 全部拉完仍不满足：只剩合计
        GroupOutcome nothing = supplementary(List.of(
                member("a", 1, sales(1, "5000")),
                member("b", 2, even(3, 6, "5")),
                member("c", 3, even(3, 6, "50"))));
        assertThat(nothing.kind()).isEqualTo(Kind.ROLLED_UP);
    }

    @Test
    void supplementary_allVisibleNeedsNothing() {
        assertThat(supplementary(List.of(
                member("a", 1, even(1, 6, "10")),
                member("b", 2, even(1, 6, "5")))).kind()).isEqualTo(Kind.ALL_STANDALONE);
    }

    // ------------------------------------------------------------ 入参不对

    @Test
    void rejectsDuplicateKeysMixedMeasuresAndPrice() {
        assertThatThrownBy(() -> category(List.of(
                member("a", 1, even(1, 6, "10")), member("a", 2, even(1, 6, "10")))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("不能重复");
        assertThatThrownBy(() -> category(List.of(
                member("a", 1, even(1, 2, "10")),
                member("b", 2, RollupFixtures.cell(Measure.inventoryTonnage(), 1, "1", "1", "1", "1", "1")))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("度量不同");
        assertThatThrownBy(() -> category(List.of(
                member("a", 1, RollupFixtures.cell(Measure.pricedSalesTonnage(), 1, "1", "1", "1", "1", "1")))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("价格");
        assertThatThrownBy(() -> new RollupParams(disclosure(), 0))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("上卷保留成员数");
        assertThatThrownBy(() -> new GroupMember(" ", 1, none())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void emptyGroupIsTrivial() {
        assertThat(category(List.of()).kind()).isEqualTo(Kind.ALL_STANDALONE);
        assertThat(SiblingGroup.resolveCategory(List.of(), even(1, 6, "10"), Set.of(), params()).kind())
                .isEqualTo(Kind.ROLLED_UP);
    }
}
