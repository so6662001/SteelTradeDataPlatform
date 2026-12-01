package com.sdp.enterprise.scope;

import static com.sdp.enterprise.EnterpriseTestKit.assertError;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.CommonErrorCode;
import com.sdp.enterprise.qualification.RegisteredCategory;
import com.sdp.enterprise.scope.ScopeChangeRules.FrequentChange;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * 可见范围变更的每一条规则，都是纯计算。
 */
class ScopeChangeRulesTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 1);
    private static final long ENTERPRISE = 9_630_001L;

    private static final List<RegisteredCategory> VALID = List.of(registered("CONSTRUCTION_STEEL"),
            registered("PIPE"), registered("AUX_MATERIAL"));

    // ---------------------------------------------------------------- 减少

    @Test
    void 减少_选的都是现在有效的_照给的顺序返回登记的内容() {
        List<RegisteredCategory> chosen = ScopeChangeRules.reducible(List.of("PIPE", "CONSTRUCTION_STEEL"), VALID,
                Set.of(), Set.of());
        assertThat(chosen).extracting(RegisteredCategory::categoryCode).containsExactly("PIPE",
                "CONSTRUCTION_STEEL");
        assertThat(chosen.get(0).productIds()).containsExactly(700501L);
    }

    @Test
    void 减少_没有选_选了不是现在有效的_重复选_里面有空的_太多_都报3913() {
        assertError(() -> ScopeChangeRules.reducible(null, VALID, Set.of(), Set.of()),
                ScopeChangeErrorCode.SCOPE_CHANGE_CATEGORY_NOT_ACTIVE);
        assertError(() -> ScopeChangeRules.reducible(List.of(), VALID, Set.of(), Set.of()),
                ScopeChangeErrorCode.SCOPE_CHANGE_CATEGORY_NOT_ACTIVE);
        assertError(() -> ScopeChangeRules.reducible(List.of("MEDIUM_PLATE"), VALID, Set.of(), Set.of()),
                ScopeChangeErrorCode.SCOPE_CHANGE_CATEGORY_NOT_ACTIVE);
        assertError(() -> ScopeChangeRules.reducible(List.of("PIPE", "PIPE"), VALID, Set.of(), Set.of()),
                ScopeChangeErrorCode.SCOPE_CHANGE_CATEGORY_NOT_ACTIVE);
        assertError(() -> ScopeChangeRules.reducible(Arrays.asList("PIPE", null), VALID, Set.of(), Set.of()),
                ScopeChangeErrorCode.SCOPE_CHANGE_CATEGORY_NOT_ACTIVE);
        List<String> tooMany = new ArrayList<>();
        for (int i = 0; i <= ScopeChangeRules.MAX_CATEGORIES; i++) {
            tooMany.add("C" + i);
        }
        assertError(() -> ScopeChangeRules.reducible(tooMany, VALID, Set.of(), Set.of()),
                ScopeChangeErrorCode.SCOPE_CHANGE_CATEGORY_NOT_ACTIVE);
    }

    @Test
    void 减少_不能把资格大类全部去掉_报3914() {
        assertError(() -> ScopeChangeRules.reducible(List.of("CONSTRUCTION_STEEL", "PIPE", "AUX_MATERIAL"), VALID,
                Set.of(), Set.of()), ScopeChangeErrorCode.SCOPE_CHANGE_REMOVES_ALL);
        assertError(() -> ScopeChangeRules.reducible(List.of("PIPE"), List.of(registered("PIPE")), Set.of(),
                Set.of()), ScopeChangeErrorCode.SCOPE_CHANGE_REMOVES_ALL);
        // 留一个就可以
        assertThat(ScopeChangeRules.reducible(List.of("CONSTRUCTION_STEEL", "PIPE"), VALID, Set.of(), Set.of()))
                .hasSize(2);
    }

    @Test
    void 减少_已经定了要移出的也算走了_两张合起来不能减光_报3914() {
        // 建筑钢材已经有一张减少的变更单在办，再减管材和配套辅材就一个不剩
        assertError(() -> ScopeChangeRules.reducible(List.of("PIPE", "AUX_MATERIAL"), VALID,
                Set.of("CONSTRUCTION_STEEL"), Set.of("CONSTRUCTION_STEEL")),
                ScopeChangeErrorCode.SCOPE_CHANGE_REMOVES_ALL);
        // 只再减管材，还剩配套辅材
        assertThat(ScopeChangeRules.reducible(List.of("PIPE"), VALID, Set.of("CONSTRUCTION_STEEL"),
                Set.of("CONSTRUCTION_STEEL"))).hasSize(1);
        // 在办的是“增加”别的大类：它还没有登记，不算剩下的，也不算走了的
        assertError(() -> ScopeChangeRules.reducible(List.of("CONSTRUCTION_STEEL", "PIPE", "AUX_MATERIAL"), VALID,
                Set.of("MEDIUM_PLATE"), Set.of()), ScopeChangeErrorCode.SCOPE_CHANGE_REMOVES_ALL);
    }

    @Test
    void 减少_同一个大类已经有一张没有办完的变更单_报3916() {
        assertError(() -> ScopeChangeRules.reducible(List.of("PIPE"), VALID, Set.of("PIPE"), Set.of("PIPE")),
                ScopeChangeErrorCode.SCOPE_CHANGE_ALREADY_OPEN);
        assertError(() -> ScopeChangeRules.reducible(List.of("CONSTRUCTION_STEEL", "PIPE"), VALID, Set.of("PIPE"),
                Set.of("PIPE")), ScopeChangeErrorCode.SCOPE_CHANGE_ALREADY_OPEN);
    }

    @Test
    void 减少_须先确认受影响的内容_报3915() {
        assertError(() -> ScopeChangeRules.requireImpactConfirmed(false),
                ScopeChangeErrorCode.SCOPE_CHANGE_IMPACT_NOT_CONFIRMED);
        ScopeChangeRules.requireImpactConfirmed(true);
    }

    @Test
    void 运营发起_原因必填_空白算没有写_报3924_太长报2003() {
        assertError(() -> ScopeChangeRules.requireReason(null), ScopeChangeErrorCode.SCOPE_CHANGE_REASON_REQUIRED);
        assertError(() -> ScopeChangeRules.requireReason("  \n "), ScopeChangeErrorCode.SCOPE_CHANGE_REASON_REQUIRED);
        assertThat(ScopeChangeRules.requireReason("  该大类已停产 ")).isEqualTo("该大类已停产");
        assertError(() -> ScopeChangeRules.requireReason("长".repeat(501)), CommonErrorCode.INVALID_FIELD_FORMAT);
    }

    @Test
    void 发起时的生效日期_运营必填_不早于今天_厂家不填_报3920() {
        assertError(() -> ScopeChangeRules.effectiveOnSubmit(null, TODAY, true),
                ScopeChangeErrorCode.SCOPE_CHANGE_EFFECTIVE_DATE_INVALID);
        assertError(() -> ScopeChangeRules.effectiveOnSubmit(TODAY.minusDays(1), TODAY, true),
                ScopeChangeErrorCode.SCOPE_CHANGE_EFFECTIVE_DATE_INVALID);
        assertError(() -> ScopeChangeRules.effectiveOnSubmit(TODAY.minusDays(1), TODAY, false),
                ScopeChangeErrorCode.SCOPE_CHANGE_EFFECTIVE_DATE_INVALID);
        assertThat(ScopeChangeRules.effectiveOnSubmit(TODAY, TODAY, true)).isEqualTo(TODAY);
        assertThat(ScopeChangeRules.effectiveOnSubmit(TODAY.plusDays(30), TODAY, true)).isEqualTo(TODAY.plusDays(30));
        assertThat(ScopeChangeRules.effectiveOnSubmit(null, TODAY, false)).isNull();
    }

    // ---------------------------------------------------------------- 增加

    @Test
    void 增加_已经登记着的报3917_已经有一张没有办完的报3916_都没有就可以() {
        assertError(() -> ScopeChangeRules.requireAddable(List.of("MEDIUM_PLATE", "PIPE"), Set.of("PIPE"), Set.of()),
                ScopeChangeErrorCode.SCOPE_CHANGE_CATEGORY_REGISTERED);
        assertError(() -> ScopeChangeRules.requireAddable(List.of("MEDIUM_PLATE"), Set.of("PIPE"),
                Set.of("MEDIUM_PLATE")), ScopeChangeErrorCode.SCOPE_CHANGE_ALREADY_OPEN);
        ScopeChangeRules.requireAddable(List.of("MEDIUM_PLATE"), Set.of("PIPE"), Set.of("SECTION_STEEL"));
    }

    // ---------------------------------------------------------------- 复核

    @Test
    void 复核通过时的生效日_给了用给的_没给用发起时填的_增加的都没有是当天_减少的都没有报3920() {
        assertThat(ScopeChangeRules.effectiveOnApprove(ScopeChangeType.REDUCE, TODAY.plusDays(3), TODAY.plusDays(9),
                TODAY)).isEqualTo(TODAY.plusDays(3));
        assertThat(ScopeChangeRules.effectiveOnApprove(ScopeChangeType.REDUCE, null, TODAY.plusDays(9), TODAY))
                .isEqualTo(TODAY.plusDays(9));
        assertThat(ScopeChangeRules.effectiveOnApprove(ScopeChangeType.ADD, null, null, TODAY)).isEqualTo(TODAY);
        assertError(() -> ScopeChangeRules.effectiveOnApprove(ScopeChangeType.REDUCE, null, null, TODAY),
                ScopeChangeErrorCode.SCOPE_CHANGE_EFFECTIVE_DATE_INVALID);
    }

    @Test
    void 复核通过时的生效日_不能早于今天_发起时填的那天已经过了也不行_报3920() {
        assertError(() -> ScopeChangeRules.effectiveOnApprove(ScopeChangeType.REDUCE, TODAY.minusDays(1), null,
                TODAY), ScopeChangeErrorCode.SCOPE_CHANGE_EFFECTIVE_DATE_INVALID);
        assertError(() -> ScopeChangeRules.effectiveOnApprove(ScopeChangeType.REDUCE, null, TODAY.minusDays(1),
                TODAY), ScopeChangeErrorCode.SCOPE_CHANGE_EFFECTIVE_DATE_INVALID);
        assertError(() -> ScopeChangeRules.effectiveOnApprove(ScopeChangeType.ADD, TODAY.minusDays(1), null, TODAY),
                ScopeChangeErrorCode.SCOPE_CHANGE_EFFECTIVE_DATE_INVALID);
        assertThat(ScopeChangeRules.effectiveOnApprove(ScopeChangeType.REDUCE, TODAY, TODAY.minusDays(1), TODAY))
                .isEqualTo(TODAY);
    }

    @Test
    void 复核人不能是发起人_运营发起的本人复核报3921_厂家发起的谁复核都行() {
        ScopeChange byOperator = change(1, ScopeChangeType.REDUCE, ScopeChangeOrigin.OPERATOR, 501, TODAY);
        assertError(() -> ScopeChangeRules.requireAnotherReviewer(byOperator, 501),
                ScopeChangeErrorCode.SCOPE_CHANGE_REVIEWER_SAME);
        ScopeChangeRules.requireAnotherReviewer(byOperator, 502);
        // 厂家用户的标识和运营的碰巧一样也不算同一个人
        ScopeChange byMill = change(2, ScopeChangeType.REDUCE, ScopeChangeOrigin.MILL, 501, TODAY);
        ScopeChangeRules.requireAnotherReviewer(byMill, 501);
    }

    @Test
    void 驳回须写原因_空白算没有写_报3922() {
        assertError(() -> ScopeChangeRules.requireRejectReason(null),
                ScopeChangeErrorCode.SCOPE_CHANGE_REJECT_REASON_REQUIRED);
        assertError(() -> ScopeChangeRules.requireRejectReason("   "),
                ScopeChangeErrorCode.SCOPE_CHANGE_REJECT_REASON_REQUIRED);
        assertThat(ScopeChangeRules.requireRejectReason(" 证据不足 ")).isEqualTo("证据不足");
    }

    // ---------------------------------------------------------------- 撤回

    @Test
    void 撤回只能由发起的一方_厂家发起的厂家撤_运营发起的只能发起的那个人_其余报3919() {
        ScopeChange byMill = change(1, ScopeChangeType.REDUCE, ScopeChangeOrigin.MILL, 96300013, TODAY);
        ScopeChange byOperator = change(2, ScopeChangeType.REDUCE, ScopeChangeOrigin.OPERATOR, 501, TODAY);
        // 厂家发起的：这家企业的企业管理员哪一位都行
        ScopeChangeRules.requireInitiator(byMill, true, 96300013);
        ScopeChangeRules.requireInitiator(byMill, true, 96300019);
        assertError(() -> ScopeChangeRules.requireInitiator(byMill, false, 501),
                ScopeChangeErrorCode.SCOPE_CHANGE_NOT_INITIATOR);
        // 运营发起的：厂家不能撤，别的运营也不能撤
        ScopeChangeRules.requireInitiator(byOperator, false, 501);
        assertError(() -> ScopeChangeRules.requireInitiator(byOperator, false, 502),
                ScopeChangeErrorCode.SCOPE_CHANGE_NOT_INITIATOR);
        assertError(() -> ScopeChangeRules.requireInitiator(byOperator, true, 501),
                ScopeChangeErrorCode.SCOPE_CHANGE_NOT_INITIATOR);
    }

    // ---------------------------------------------------------------- 别的

    @Test
    void 变更单编号_SC加发起日期加标识的后六位() {
        assertThat(ScopeChangeRules.changeNo(1234567890123L, TODAY)).isEqualTo("SC-20261201-890123");
        assertThat(ScopeChangeRules.changeNo(42, TODAY)).isEqualTo("SC-20261201-000042");
    }

    @Test
    void 反复增减_同一家企业同一个大类已执行的增减达到次数才算_轨迹按生效日从早到晚() {
        ScopeChange reduce = change(11, ScopeChangeType.REDUCE, ScopeChangeOrigin.MILL, 1, TODAY.minusDays(40));
        ScopeChange add = change(12, ScopeChangeType.ADD, ScopeChangeOrigin.MILL, 1, TODAY.minusDays(10));
        ScopeChange other = change(13, ScopeChangeType.REDUCE, ScopeChangeOrigin.MILL, 1, TODAY.minusDays(5));
        Map<Long, List<ScopeChangeCategory>> rows = Map.of(11L, List.of(row(11, "PIPE"), row(11, "MEDIUM_PLATE")),
                12L, List.of(row(12, "PIPE")), 13L, List.of(row(13, "AUX_MATERIAL")));
        List<FrequentChange> found = ScopeChangeRules.frequent(List.of(add, other, reduce), rows, 2);
        assertThat(found).hasSize(1);
        assertThat(found.get(0).enterpriseId()).isEqualTo(ENTERPRISE);
        assertThat(found.get(0).categoryCode()).isEqualTo("PIPE");
        assertThat(found.get(0).steps()).extracting(ScopeChange::changeId).containsExactly(11L, 12L);
        // 次数调到 3 就不算了；调到 1 以下按 1 算，三个大类都算
        assertThat(ScopeChangeRules.frequent(List.of(add, other, reduce), rows, 3)).isEmpty();
        assertThat(ScopeChangeRules.frequent(List.of(add, other, reduce), rows, 0)).extracting(
                FrequentChange::categoryCode).containsExactly("AUX_MATERIAL", "MEDIUM_PLATE", "PIPE");
    }

    @Test
    void 反复增减_两家企业各减一次同一个大类不算() {
        ScopeChange mine = change(21, ScopeChangeType.REDUCE, ScopeChangeOrigin.MILL, 1, TODAY.minusDays(3));
        ScopeChange theirs = new ScopeChange(22, "SC-22", 2, "另一家", ENTERPRISE + 1, "另一家", 2,
                ScopeChangeType.REDUCE, ScopeChangeOrigin.MILL, ScopeChangeStatus.EXECUTED, 3, null,
                TODAY.minusDays(2), false, null, null, 1, "某人", LocalDateTime.of(2026, 11, 1, 9, 0), null, null,
                null, null, null);
        assertThat(ScopeChangeRules.frequent(List.of(mine, theirs),
                Map.of(21L, List.of(row(21, "PIPE")), 22L, List.of(row(22, "PIPE"))), 2)).isEmpty();
    }

    @Test
    void 受影响的内容_四个数要么都有要么都没有_合计里有一个没有来源就没有来源() {
        assertThat(ScopeImpact.UNKNOWN.available()).isFalse();
        assertThat(new ScopeImpact(0, 0, 0, 0).available()).isTrue();
        assertThatThrownBy(() -> new ScopeImpact(1, null, null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ScopeImpact(1, 2, -1, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThat(ScopeImpact.sum(List.of(new ScopeImpact(1, 2, 3, 4), new ScopeImpact(10, 20, 30, 40))))
                .isEqualTo(new ScopeImpact(11, 22, 33, 44));
        assertThat(ScopeImpact.sum(List.of(new ScopeImpact(1, 2, 3, 4), ScopeImpact.UNKNOWN)))
                .isEqualTo(ScopeImpact.UNKNOWN);
        assertThat(ScopeImpact.sum(List.of())).isEqualTo(ScopeImpact.UNKNOWN);
    }

    @Test
    void 入口_库里存的名字认得就用_认不得算其他() {
        assertThat(ScopeRequestEntry.of("PULL_API")).isEqualTo(ScopeRequestEntry.PULL_API);
        assertThat(ScopeRequestEntry.of("PULL_API").label()).isEqualTo("数据拉取接口");
        assertThat(ScopeRequestEntry.of("将来才有的入口")).isEqualTo(ScopeRequestEntry.OTHER);
        assertThat(ScopeRequestEntry.of(null)).isEqualTo(ScopeRequestEntry.OTHER);
    }

    private static RegisteredCategory registered(String code) {
        long product = switch (code) {
            case "CONSTRUCTION_STEEL" -> 700101L;
            case "PIPE" -> 700501L;
            default -> 700901L;
        };
        return new RegisteredCategory(1, ENTERPRISE, code, !code.equals("AUX_MATERIAL"), List.of(product), true,
                TODAY.minusDays(100), TODAY.plusDays(265), 7);
    }

    private static ScopeChange change(long changeId, ScopeChangeType type, ScopeChangeOrigin origin,
            long submittedBy, LocalDate effective) {
        return new ScopeChange(changeId, "SC-" + changeId, 1, "某钢厂", ENTERPRISE, "某钢厂", 1, type, origin,
                ScopeChangeStatus.EXECUTED, 3, null, effective, false, null, null, submittedBy, "某人",
                LocalDateTime.of(2026, 11, 1, 9, 0), null, null, null, null, null);
    }

    private static ScopeChangeCategory row(long changeId, String code) {
        return new ScopeChangeCategory(changeId, code, ENTERPRISE, true, List.of(), ScopeImpact.UNKNOWN);
    }
}
