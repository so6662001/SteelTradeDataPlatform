package com.sdp.access.price;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.access.price.PriceUploadStateMachine.Transition;
import com.sdp.common.error.BizException;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/**
 * SM-11 的状态、转换逐条核对：三个状态；图上七条边加“开启状态下也可以清除”的两条，一条不多一条不少；别的组合都报 3970。
 */
class PriceUploadStateMachineTest {

    private static final PriceUploadStatus OFF = PriceUploadStatus.OFF;
    private static final PriceUploadStatus ON_SHARE = PriceUploadStatus.ON_SHARE;
    private static final PriceUploadStatus ON_SELF = PriceUploadStatus.ON_SELF;

    @Test
    void 状态正好是SM11的三个_名字和PRD一样_默认关闭() {
        assertThat(PriceUploadStatus.values()).containsExactly(OFF, ON_SHARE, ON_SELF);
        assertThat(Arrays.stream(PriceUploadStatus.values()).map(PriceUploadStatus::label))
                .containsExactly("关闭", "开启·参与披露", "开启·仅自查与对标");
        assertThat(Arrays.stream(PriceUploadStatus.values()).map(PriceUploadStatus::enabled))
                .containsExactly(false, true, true);
        assertThat(PriceUploadStateMachine.INITIAL).isEqualTo(OFF);
        assertThat(PriceUploadSetting.initial(1L).status()).isEqualTo(OFF);
    }

    @Test
    void 转换正好是SM11的那几条() {
        assertThat(PriceUploadStateMachine.transitions()).containsExactlyInAnyOrder(
                new Transition(OFF, PriceUploadAction.OPEN_SHARE, ON_SHARE),
                new Transition(OFF, PriceUploadAction.OPEN_SELF, ON_SELF),
                new Transition(ON_SHARE, PriceUploadAction.USAGE_TO_SELF, ON_SELF),
                new Transition(ON_SELF, PriceUploadAction.USAGE_TO_SHARE, ON_SHARE),
                new Transition(ON_SHARE, PriceUploadAction.CLOSE, OFF),
                new Transition(ON_SELF, PriceUploadAction.CLOSE, OFF),
                new Transition(OFF, PriceUploadAction.PURGE, OFF),
                new Transition(ON_SHARE, PriceUploadAction.PURGE, ON_SHARE),
                new Transition(ON_SELF, PriceUploadAction.PURGE, ON_SELF));
    }

    @Test
    void 穷举每个状态和每个动作_只有表里的走得通_别的都报3970() {
        int allowed = 0;
        for (PriceUploadStatus from : PriceUploadStatus.values()) {
            for (PriceUploadAction action : PriceUploadAction.values()) {
                PriceUploadStatus expected = expected(from, action);
                String what = from.label() + " 做 " + action;
                if (expected != null) {
                    allowed++;
                    assertThat(PriceUploadStateMachine.next(from, action)).as(what).contains(expected);
                    assertThat(PriceUploadStateMachine.require(from, action)).as(what).isEqualTo(expected);
                    assertThat(PriceUploadStateMachine.allowed(from, action)).as(what).isTrue();
                } else {
                    assertThat(PriceUploadStateMachine.next(from, action)).as(what).isEmpty();
                    assertThat(PriceUploadStateMachine.allowed(from, action)).as(what).isFalse();
                    assertThatThrownBy(() -> PriceUploadStateMachine.require(from, action)).as(what)
                            .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.errorCode())
                                    .isEqualTo(PriceUploadErrorCode.PRICE_UPLOAD_TRANSITION_NOT_ALLOWED));
                }
            }
        }
        assertThat(allowed).isEqualTo(9);
        assertThat(PriceUploadStatus.values().length * PriceUploadAction.values().length - allowed).isEqualTo(9);
    }

    @Test
    void 开启和变更用途对应的动作() {
        assertThat(PriceUploadStateMachine.openAs(ON_SHARE)).isEqualTo(PriceUploadAction.OPEN_SHARE);
        assertThat(PriceUploadStateMachine.openAs(ON_SELF)).isEqualTo(PriceUploadAction.OPEN_SELF);
        assertThat(PriceUploadStateMachine.usageTo(ON_SHARE)).isEqualTo(PriceUploadAction.USAGE_TO_SHARE);
        assertThat(PriceUploadStateMachine.usageTo(ON_SELF)).isEqualTo(PriceUploadAction.USAGE_TO_SELF);
    }

    /** 照 PRD 04 的 SM-11 另写一遍（不引用被测的表）：这个状态做这个动作该到哪里，走不通为 null。 */
    private static PriceUploadStatus expected(PriceUploadStatus from, PriceUploadAction action) {
        return switch (action) {
            case OPEN_SHARE -> from == OFF ? ON_SHARE : null;
            case OPEN_SELF -> from == OFF ? ON_SELF : null;
            case USAGE_TO_SELF -> from == ON_SHARE ? ON_SELF : null;
            case USAGE_TO_SHARE -> from == ON_SELF ? ON_SHARE : null;
            case CLOSE -> from == OFF ? null : OFF;
            case PURGE -> from;
        };
    }
}
