package com.sdp.access.setting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.access.setting.UploadGrainSwitchAction.Trigger;
import com.sdp.access.setting.UploadGrainSwitchStateMachine.Transition;
import com.sdp.common.error.BizException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * SM-10 的状态、转换、触发的人逐条核对：三个状态、三条转换，一条不多一条不少；别的组合都报 3942。
 */
class UploadGrainSwitchStateMachineTest {

    /** 从哪个状态出发：没有（还没有这次切换）加三个状态。 */
    private static List<UploadGrainSwitchStatus> froms() {
        List<UploadGrainSwitchStatus> all = new ArrayList<>();
        all.add(null);
        all.addAll(Arrays.asList(UploadGrainSwitchStatus.values()));
        return all;
    }

    @Test
    void 状态正好是SM10的三个_名字和PRD一样() {
        assertThat(UploadGrainSwitchStatus.values()).containsExactly(UploadGrainSwitchStatus.PENDING,
                UploadGrainSwitchStatus.ACTIVE, UploadGrainSwitchStatus.CANCELLED);
        assertThat(Arrays.stream(UploadGrainSwitchStatus.values()).map(UploadGrainSwitchStatus::label))
                .containsExactly("待生效", "已生效", "已取消");
        assertThat(UploadGrainSwitchStateMachine.INITIAL).isEqualTo(UploadGrainSwitchStatus.PENDING);
    }

    @Test
    void 转换正好是SM10的三条() {
        assertThat(UploadGrainSwitchStateMachine.transitions()).containsExactlyInAnyOrder(
                new Transition(null, UploadGrainSwitchAction.SUBMIT, UploadGrainSwitchStatus.PENDING),
                new Transition(UploadGrainSwitchStatus.PENDING, UploadGrainSwitchAction.ACTIVATE,
                        UploadGrainSwitchStatus.ACTIVE),
                new Transition(UploadGrainSwitchStatus.PENDING, UploadGrainSwitchAction.CANCEL,
                        UploadGrainSwitchStatus.CANCELLED));
    }

    @Test
    void 触发的人_提交和取消是企业管理员_到期生效是系统() {
        assertThat(UploadGrainSwitchAction.values()).containsExactly(UploadGrainSwitchAction.SUBMIT,
                UploadGrainSwitchAction.ACTIVATE, UploadGrainSwitchAction.CANCEL);
        assertThat(UploadGrainSwitchAction.SUBMIT.trigger()).isEqualTo(Trigger.ENTERPRISE_ADMIN);
        assertThat(UploadGrainSwitchAction.ACTIVATE.trigger()).isEqualTo(Trigger.SYSTEM);
        assertThat(UploadGrainSwitchAction.CANCEL.trigger()).isEqualTo(Trigger.ENTERPRISE_ADMIN);
    }

    @Test
    void 穷举每个状态和每个动作_只有那三条走得通_别的都报3942() {
        int allowed = 0;
        for (UploadGrainSwitchStatus from : froms()) {
            for (UploadGrainSwitchAction action : UploadGrainSwitchAction.values()) {
                UploadGrainSwitchStatus expected = expected(from, action);
                String what = (from == null ? "没有" : from.label()) + " 做 " + action.label();
                if (expected != null) {
                    allowed++;
                    assertThat(UploadGrainSwitchStateMachine.next(from, action)).as(what).contains(expected);
                    assertThat(UploadGrainSwitchStateMachine.require(from, action)).as(what).isEqualTo(expected);
                    assertThat(UploadGrainSwitchStateMachine.allowed(from, action)).as(what).isTrue();
                } else {
                    assertThat(UploadGrainSwitchStateMachine.next(from, action)).as(what).isEmpty();
                    assertThat(UploadGrainSwitchStateMachine.allowed(from, action)).as(what).isFalse();
                    assertThatThrownBy(() -> UploadGrainSwitchStateMachine.require(from, action)).as(what)
                            .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.errorCode())
                                    .isEqualTo(UploadSettingErrorCode.UPLOAD_GRAIN_TRANSITION_NOT_ALLOWED));
                }
            }
        }
        assertThat(allowed).isEqualTo(3);
    }

    @Test
    void 已生效和已取消是终点_从它们出发什么都做不了() {
        for (UploadGrainSwitchStatus end : List.of(UploadGrainSwitchStatus.ACTIVE,
                UploadGrainSwitchStatus.CANCELLED)) {
            for (UploadGrainSwitchAction action : UploadGrainSwitchAction.values()) {
                assertThat(UploadGrainSwitchStateMachine.allowed(end, action)).as(end + " " + action).isFalse();
            }
        }
    }

    /** 这张表是照 PRD 04 的 SM-10 手写的，不从被测的类里取。 */
    private static UploadGrainSwitchStatus expected(UploadGrainSwitchStatus from, UploadGrainSwitchAction action) {
        if (from == null && action == UploadGrainSwitchAction.SUBMIT) {
            return UploadGrainSwitchStatus.PENDING;
        }
        if (from == UploadGrainSwitchStatus.PENDING && action == UploadGrainSwitchAction.ACTIVATE) {
            return UploadGrainSwitchStatus.ACTIVE;
        }
        if (from == UploadGrainSwitchStatus.PENDING && action == UploadGrainSwitchAction.CANCEL) {
            return UploadGrainSwitchStatus.CANCELLED;
        }
        return null;
    }
}
