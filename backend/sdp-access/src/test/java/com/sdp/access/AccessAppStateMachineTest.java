package com.sdp.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.BizException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 应用与密钥的状态机（PRD 04 SM-06）：创建加五条转换，一条不多一条不少。
 */
class AccessAppStateMachineTest {

    private record Edge(AccessAppStatus from, AccessAppAction action, AccessAppStatus to) {
    }

    /** SM-06 转换规则表的五行，照 PRD 的顺序。 */
    private static final List<Edge> SM06 = List.of(
            new Edge(AccessAppStatus.ENABLED, AccessAppAction.ROTATE, AccessAppStatus.ROTATING),
            new Edge(AccessAppStatus.ROTATING, AccessAppAction.FINISH_ROTATION, AccessAppStatus.ENABLED),
            new Edge(AccessAppStatus.ENABLED, AccessAppAction.DISABLE, AccessAppStatus.DISABLED),
            new Edge(AccessAppStatus.ROTATING, AccessAppAction.DISABLE, AccessAppStatus.DISABLED),
            new Edge(AccessAppStatus.DISABLED, AccessAppAction.ENABLE, AccessAppStatus.ENABLED));

    @Test
    void 创建以后是启用() {
        assertThat(AccessAppStateMachine.INITIAL).isEqualTo(AccessAppStatus.ENABLED);
    }

    @Test
    void 状态只有三个_叫法照PRD() {
        assertThat(AccessAppStatus.values()).extracting(AccessAppStatus::label)
                .containsExactly("启用", "轮换中", "已停用");
    }

    @Test
    void 五条转换每一条都走得通() {
        for (Edge edge : SM06) {
            assertThat(AccessAppStateMachine.next(edge.from(), edge.action())).as(edge.toString())
                    .contains(edge.to());
            assertThat(AccessAppStateMachine.require(edge.from(), edge.action())).as(edge.toString())
                    .isEqualTo(edge.to());
            assertThat(AccessAppStateMachine.allowed(edge.from(), edge.action())).as(edge.toString()).isTrue();
        }
    }

    @Test
    void 登记的转换正好是这五条() {
        List<Edge> registered = new ArrayList<>();
        AccessAppStateMachine.transitions()
                .forEach(t -> registered.add(new Edge(t.from(), t.action(), t.to())));
        assertThat(registered).containsExactlyInAnyOrderElementsOf(SM06);
    }

    @Test
    void 五条以外的每一种组合都不允许_报3841() {
        int refused = 0;
        for (AccessAppStatus from : AccessAppStatus.values()) {
            for (AccessAppAction action : AccessAppAction.values()) {
                boolean inSm06 = SM06.stream().anyMatch(edge -> edge.from() == from && edge.action() == action);
                if (inSm06) {
                    continue;
                }
                refused++;
                assertThat(AccessAppStateMachine.next(from, action)).as(from + " " + action).isEmpty();
                assertThat(AccessAppStateMachine.allowed(from, action)).as(from + " " + action).isFalse();
                assertThatThrownBy(() -> AccessAppStateMachine.require(from, action)).as(from + " " + action)
                        .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.errorCode())
                                .isEqualTo(AccessErrorCode.ACCESS_APP_TRANSITION_NOT_ALLOWED));
            }
        }
        // 三个状态乘四个动作是十二种，去掉五条允许的
        assertThat(refused).isEqualTo(7);
    }

    @Test
    void 不允许的几种_逐个点名() {
        // 轮换中不能再轮换；已停用不能轮换；启用的不用再启用；已停用的不能再停用；并行期结束只对轮换中有意义
        assertThat(AccessAppStateMachine.allowed(AccessAppStatus.ROTATING, AccessAppAction.ROTATE)).isFalse();
        assertThat(AccessAppStateMachine.allowed(AccessAppStatus.DISABLED, AccessAppAction.ROTATE)).isFalse();
        assertThat(AccessAppStateMachine.allowed(AccessAppStatus.ENABLED, AccessAppAction.ENABLE)).isFalse();
        assertThat(AccessAppStateMachine.allowed(AccessAppStatus.ROTATING, AccessAppAction.ENABLE)).isFalse();
        assertThat(AccessAppStateMachine.allowed(AccessAppStatus.DISABLED, AccessAppAction.DISABLE)).isFalse();
        assertThat(AccessAppStateMachine.allowed(AccessAppStatus.ENABLED, AccessAppAction.FINISH_ROTATION)).isFalse();
        assertThat(AccessAppStateMachine.allowed(AccessAppStatus.DISABLED, AccessAppAction.FINISH_ROTATION)).isFalse();
    }
}
