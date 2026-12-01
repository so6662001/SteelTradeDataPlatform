package com.sdp.access.rule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.access.rule.UploadRuleStateMachine.Transition;
import com.sdp.common.error.BizException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * SM-09 的状态、转换逐条核对：四个状态、七条转换，一条不多一条不少；别的组合都报 3962。
 */
class UploadRuleStateMachineTest {

    private static final LocalDateTime NOON = LocalDateTime.of(2026, 12, 1, 12, 0);

    /** 从哪个状态出发：没有（还没有这个版本）加四个状态。 */
    private static List<UploadRuleStatus> froms() {
        List<UploadRuleStatus> all = new ArrayList<>();
        all.add(null);
        all.addAll(Arrays.asList(UploadRuleStatus.values()));
        return all;
    }

    @Test
    void 状态正好是SM09的四个_名字和PRD一样() {
        assertThat(UploadRuleStatus.values()).containsExactly(UploadRuleStatus.DRAFT, UploadRuleStatus.PENDING,
                UploadRuleStatus.ACTIVE, UploadRuleStatus.RETIRED);
        assertThat(Arrays.stream(UploadRuleStatus.values()).map(UploadRuleStatus::label))
                .containsExactly("草稿", "待生效", "生效中", "已失效");
    }

    @Test
    void 转换正好是SM09的七条() {
        assertThat(UploadRuleStateMachine.transitions()).containsExactlyInAnyOrder(
                new Transition(null, UploadRuleAction.EDIT, UploadRuleStatus.DRAFT),
                new Transition(UploadRuleStatus.DRAFT, UploadRuleAction.SAVE_SCHEDULED, UploadRuleStatus.PENDING),
                new Transition(UploadRuleStatus.DRAFT, UploadRuleAction.SAVE_NOW, UploadRuleStatus.ACTIVE),
                new Transition(UploadRuleStatus.PENDING, UploadRuleAction.ACTIVATE, UploadRuleStatus.ACTIVE),
                new Transition(UploadRuleStatus.PENDING, UploadRuleAction.CANCEL, UploadRuleStatus.DRAFT),
                new Transition(UploadRuleStatus.ACTIVE, UploadRuleAction.RETIRE, UploadRuleStatus.RETIRED),
                new Transition(UploadRuleStatus.RETIRED, UploadRuleAction.ROLLBACK, UploadRuleStatus.DRAFT));
    }

    @Test
    void 穷举每个状态和每个动作_只有那七条走得通_别的都报3962() {
        int allowed = 0;
        for (UploadRuleStatus from : froms()) {
            for (UploadRuleAction action : UploadRuleAction.values()) {
                UploadRuleStatus expected = expected(from, action);
                String what = (from == null ? "没有" : from.label()) + " 做 " + action;
                if (expected != null) {
                    allowed++;
                    assertThat(UploadRuleStateMachine.next(from, action)).as(what).contains(expected);
                    assertThat(UploadRuleStateMachine.require(from, action)).as(what).isEqualTo(expected);
                    assertThat(UploadRuleStateMachine.allowed(from, action)).as(what).isTrue();
                } else {
                    assertThat(UploadRuleStateMachine.next(from, action)).as(what).isEmpty();
                    assertThat(UploadRuleStateMachine.allowed(from, action)).as(what).isFalse();
                    assertThatThrownBy(() -> UploadRuleStateMachine.require(from, action)).as(what)
                            .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.errorCode())
                                    .isEqualTo(UploadRuleErrorCode.UPLOAD_RULE_TRANSITION_NOT_ALLOWED));
                }
            }
        }
        assertThat(allowed).isEqualTo(7);
    }

    /** 照 PRD 04 的 SM-09 表手写的一份，不从被测的代码里取。 */
    private static UploadRuleStatus expected(UploadRuleStatus from, UploadRuleAction action) {
        if (from == null) {
            return action == UploadRuleAction.EDIT ? UploadRuleStatus.DRAFT : null;
        }
        return switch (from) {
            case DRAFT -> action == UploadRuleAction.SAVE_SCHEDULED ? UploadRuleStatus.PENDING
                    : action == UploadRuleAction.SAVE_NOW ? UploadRuleStatus.ACTIVE : null;
            case PENDING -> action == UploadRuleAction.ACTIVATE ? UploadRuleStatus.ACTIVE
                    : action == UploadRuleAction.CANCEL ? UploadRuleStatus.DRAFT : null;
            case ACTIVE -> action == UploadRuleAction.RETIRE ? UploadRuleStatus.RETIRED : null;
            case RETIRED -> action == UploadRuleAction.ROLLBACK ? UploadRuleStatus.DRAFT : null;
        };
    }

    @Test
    void 按时间算的状态_待生效的到时间就算生效中_生效中的被后一个版本取代就算已失效() {
        UploadRuleVersion pending = version(UploadRuleStatus.PENDING, NOON);
        assertThat(pending.statusAt(NOON.minusNanos(1_000_000), null)).isEqualTo(UploadRuleStatus.PENDING);
        assertThat(pending.statusAt(NOON, null)).isEqualTo(UploadRuleStatus.ACTIVE);
        assertThat(pending.cancellable(NOON.minusNanos(1_000_000))).isTrue();
        assertThat(pending.cancellable(NOON)).isFalse();

        UploadRuleVersion active = version(UploadRuleStatus.ACTIVE, NOON.minusDays(3));
        assertThat(active.statusAt(NOON, null)).isEqualTo(UploadRuleStatus.ACTIVE);
        assertThat(active.statusAt(NOON, NOON.plusHours(1))).isEqualTo(UploadRuleStatus.ACTIVE);
        assertThat(active.statusAt(NOON, NOON)).isEqualTo(UploadRuleStatus.RETIRED);
        assertThat(active.cancellable(NOON)).isFalse();

        assertThat(version(UploadRuleStatus.RETIRED, NOON.minusDays(9)).statusAt(NOON, null))
                .isEqualTo(UploadRuleStatus.RETIRED);
        assertThat(version(UploadRuleStatus.DRAFT, null).statusAt(NOON, null)).isEqualTo(UploadRuleStatus.DRAFT);
    }

    @Test
    void 试算过没有_只认内容和试算时一样的() {
        UploadRuleVersion draft = version(UploadRuleStatus.DRAFT, null);
        assertThat(draft.trialed()).isFalse();
        assertThat(withTrial(draft, draft.contentDigest()).trialed()).isTrue();
        assertThat(withTrial(draft, "另一份内容的指纹").trialed()).isFalse();
    }

    private static UploadRuleVersion version(UploadRuleStatus status, LocalDateTime effectiveAt) {
        return new UploadRuleVersion(1L, 9655001L, UploadRuleDataType.SALES, status == UploadRuleStatus.DRAFT ? null
                : 1, status, List.of(), UploadRuleConditions.digest(List.of()), null, null, null, null, null,
                effectiveAt, 7L, null, null, NOON.minusDays(10), null, null, NOON.minusDays(10), NOON.minusDays(10));
    }

    private static UploadRuleVersion withTrial(UploadRuleVersion draft, String trialDigest) {
        return new UploadRuleVersion(draft.versionId(), draft.enterpriseId(), draft.dataType(), draft.versionNo(),
                draft.status(), draft.conditions(), draft.contentDigest(), trialDigest, NOON, null, null, null, null,
                draft.editedBy(), null, null, draft.editedAt(), null, null, draft.createdAt(), draft.updatedAt());
    }
}
