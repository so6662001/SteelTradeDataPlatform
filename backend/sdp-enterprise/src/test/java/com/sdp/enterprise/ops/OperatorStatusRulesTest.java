package com.sdp.enterprise.ops;

import static com.sdp.enterprise.EnterpriseTestKit.assertError;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.error.ErrorCode;
import com.sdp.enterprise.EnterpriseErrorCode;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.status.DownstreamStatus;
import com.sdp.enterprise.status.SectorCommand;
import com.sdp.enterprise.status.SectorStateMachine;
import com.sdp.enterprise.status.SectorStatus;
import com.sdp.enterprise.status.SectorTransition;
import com.sdp.enterprise.status.StatusActorType;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * 运营的三个状态操作在 SM-04 上的规则：每个状态下每个操作允许还是不允许、不允许时是哪个错误码；
 * 以及页面上“现在能做哪些操作”和状态机的判断对得上。不连数据库。
 */
class OperatorStatusRulesTest {

    private static final long ENTERPRISE = 9_560_001L;
    private static final Duration COOLING_OFF = Duration.ofDays(7);
    private static final Instant NOW_INSTANT = Instant.parse("2026-11-30T02:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW_INSTANT, EnterpriseTime.ZONE);
    private static final LocalDateTime NOW = EnterpriseTime.now(CLOCK);

    private static SectorCommand pause(String reason) {
        return SectorCommand.withReason(SectorTransition.PAUSE, StatusActorType.OPERATOR, reason);
    }

    private static SectorCommand resume(String reason) {
        return SectorCommand.withReason(SectorTransition.RESUME, StatusActorType.OPERATOR, reason);
    }

    /** 运营办理退出发的命令，和 SectorStatusService.completeExitByOperator 里的一样。 */
    private static SectorCommand completeExit(String reason) {
        return SectorCommand.withReason(SectorTransition.COMPLETE_EXIT, StatusActorType.SYSTEM, reason);
    }

    private static DownstreamStatus status(SectorStatus status, StatusActorType pausedBy) {
        boolean exiting = status == SectorStatus.EXITING || status == SectorStatus.EXITED;
        // 退出冷静期的：八天前申请的，冷静期一天前已经结束
        return new DownstreamStatus(ENTERPRISE, status, 5, NOW.minusDays(8), pausedBy,
                exiting ? NOW.minusDays(8) : null, exiting ? NOW.minusDays(1) : null);
    }

    private static DownstreamStatus next(DownstreamStatus current, SectorCommand command) {
        return SectorStateMachine.next(ENTERPRISE, current, command, NOW, COOLING_OFF);
    }

    private static void assertRefused(DownstreamStatus current, SectorCommand command, ErrorCode expected) {
        assertError(() -> next(current, command), expected);
    }

    // ------------------------------------------------------------ 暂停

    @Test
    void 运营暂停_只有正常的企业能暂停_暂停以后记着是运营暂停的() {
        DownstreamStatus paused = next(status(SectorStatus.NORMAL, null), pause("连续断传"));

        assertThat(paused.status()).isEqualTo(SectorStatus.PAUSED);
        assertThat(paused.pausedBy()).isEqualTo(StatusActorType.OPERATOR);
        assertThat(paused.statusVersion()).isEqualTo(6);
    }

    @ParameterizedTest
    @EnumSource(value = SectorStatus.class, names = "NORMAL", mode = EnumSource.Mode.EXCLUDE)
    void 运营暂停_入驻中_已暂停_退出冷静期_已退出的都不能暂停(SectorStatus from) {
        assertRefused(status(from, null), pause("连续断传"), EnterpriseErrorCode.SECTOR_TRANSITION_NOT_ALLOWED);
    }

    @Test
    void 运营暂停_没写依据或者只写了空白_不允许() {
        assertRefused(status(SectorStatus.NORMAL, null), pause(null), EnterpriseErrorCode.OPERATOR_REASON_REQUIRED);
        assertRefused(status(SectorStatus.NORMAL, null), pause("  "), EnterpriseErrorCode.OPERATOR_REASON_REQUIRED);
    }

    // ------------------------------------------------------------ 恢复

    @Test
    void 运营恢复_运营暂停的可以恢复为正常() {
        DownstreamStatus resumed = next(status(SectorStatus.PAUSED, StatusActorType.OPERATOR), resume("已恢复报送"));

        assertThat(resumed.status()).isEqualTo(SectorStatus.NORMAL);
        assertThat(resumed.pausedBy()).isNull();
    }

    @Test
    void 运营恢复_企业自己暂停的_和撤回退出以后回到的已暂停_运营都不能恢复() {
        assertRefused(status(SectorStatus.PAUSED, StatusActorType.ENTERPRISE), resume("企业来电"),
                EnterpriseErrorCode.RESUME_BY_OTHER_PARTY);
        // 没有记是谁暂停的（企业从正常申请退出又撤回），算企业自己暂停的
        assertRefused(status(SectorStatus.PAUSED, null), resume("企业来电"),
                EnterpriseErrorCode.RESUME_BY_OTHER_PARTY);
    }

    @Test
    void 运营暂停的_企业管理员不能自己恢复() {
        assertRefused(status(SectorStatus.PAUSED, StatusActorType.OPERATOR),
                SectorCommand.of(SectorTransition.RESUME, StatusActorType.ENTERPRISE),
                EnterpriseErrorCode.RESUME_BY_OTHER_PARTY);
    }

    @ParameterizedTest
    @EnumSource(value = SectorStatus.class, names = "PAUSED", mode = EnumSource.Mode.EXCLUDE)
    void 运营恢复_不是已暂停的都不能恢复(SectorStatus from) {
        assertRefused(status(from, null), resume("依据"), EnterpriseErrorCode.SECTOR_TRANSITION_NOT_ALLOWED);
    }

    @Test
    void 运营恢复_没写依据_不允许() {
        assertRefused(status(SectorStatus.PAUSED, StatusActorType.OPERATOR), resume(""),
                EnterpriseErrorCode.OPERATOR_REASON_REQUIRED);
    }

    // ------------------------------------------------------------ 办理退出

    @Test
    void 办理退出_冷静期已满的可以办结_申请退出的时间和冷静期结束的时间留着() {
        DownstreamStatus exiting = status(SectorStatus.EXITING, null);

        DownstreamStatus exited = next(exiting, completeExit("企业已完成退出流程"));

        assertThat(exited.status()).isEqualTo(SectorStatus.EXITED);
        assertThat(exited.exitRequestedAt()).isEqualTo(exiting.exitRequestedAt());
        assertThat(exited.coolingOffEndsAt()).isEqualTo(exiting.coolingOffEndsAt());
    }

    @Test
    void 办理退出_冷静期还没结束_不允许_正好到结束的那一刻可以() {
        DownstreamStatus notYet = new DownstreamStatus(ENTERPRISE, SectorStatus.EXITING, 3, NOW.minusDays(6), null,
                NOW.minusDays(6), NOW.plusNanos(1_000_000));
        assertRefused(notYet, completeExit("企业要求尽快退出"), EnterpriseErrorCode.COOLING_OFF_NOT_ENDED);

        DownstreamStatus justEnded = new DownstreamStatus(ENTERPRISE, SectorStatus.EXITING, 3, NOW.minusDays(7), null,
                NOW.minusDays(7), NOW);
        assertThat(next(justEnded, completeExit("到期办结")).status()).isEqualTo(SectorStatus.EXITED);
    }

    @ParameterizedTest
    @EnumSource(value = SectorStatus.class, names = "EXITING", mode = EnumSource.Mode.EXCLUDE)
    void 办理退出_企业没有申请退出的_运营不能替它退出(SectorStatus from) {
        assertRefused(status(from, null), completeExit("依据"), EnterpriseErrorCode.SECTOR_TRANSITION_NOT_ALLOWED);
    }

    @ParameterizedTest
    @EnumSource(SectorStatus.class)
    void 运营不能发起申请退出_也不能替企业撤回退出(SectorStatus from) {
        // SM-04 里这两条转换只有企业管理员能触发；触发方不对，状态机按没有权限拒绝
        assertError(() -> next(status(from, null),
                SectorCommand.withReason(SectorTransition.REQUEST_EXIT, StatusActorType.OPERATOR, "依据")),
                com.sdp.common.error.CommonErrorCode.FORBIDDEN);
        assertError(() -> next(status(from, null),
                SectorCommand.withReason(SectorTransition.WITHDRAW_EXIT, StatusActorType.OPERATOR, "依据")),
                com.sdp.common.error.CommonErrorCode.FORBIDDEN);
    }

    // ------------------------------------------------------------ 页面上能做的操作

    private static OperatorStatusService service(boolean pauseEnabled) {
        return new OperatorStatusService(null, () -> pauseEnabled, CLOCK);
    }

    @Test
    void 能做的操作_正常的可以暂停_开关关着就没有() {
        assertThat(service(true).availableActions(status(SectorStatus.NORMAL, null)))
                .containsExactly(OperatorStatusAction.PAUSE);
        assertThat(service(false).availableActions(status(SectorStatus.NORMAL, null))).isEmpty();
    }

    @Test
    void 能做的操作_运营暂停的可以恢复_开关关着也可以_企业自己暂停的不行() {
        DownstreamStatus byOperator = status(SectorStatus.PAUSED, StatusActorType.OPERATOR);
        assertThat(service(true).availableActions(byOperator)).containsExactly(OperatorStatusAction.RESUME);
        assertThat(service(false).availableActions(byOperator)).containsExactly(OperatorStatusAction.RESUME);
        assertThat(service(true).availableActions(status(SectorStatus.PAUSED, StatusActorType.ENTERPRISE))).isEmpty();
        assertThat(service(true).availableActions(status(SectorStatus.PAUSED, null))).isEmpty();
    }

    @Test
    void 能做的操作_退出冷静期满了才能办理退出_开关关着也可以() {
        assertThat(service(false).availableActions(status(SectorStatus.EXITING, null)))
                .containsExactly(OperatorStatusAction.COMPLETE_EXIT);
        DownstreamStatus notYet = new DownstreamStatus(ENTERPRISE, SectorStatus.EXITING, 3, NOW.minusDays(6), null,
                NOW.minusDays(6), NOW.plusDays(1));
        assertThat(service(true).availableActions(notYet)).isEmpty();
        DownstreamStatus justEnded = new DownstreamStatus(ENTERPRISE, SectorStatus.EXITING, 3, NOW.minusDays(7), null,
                NOW.minusDays(7), NOW);
        assertThat(service(true).availableActions(justEnded)).containsExactly(OperatorStatusAction.COMPLETE_EXIT);
    }

    @Test
    void 能做的操作_入驻中和已退出的什么都不能做() {
        assertThat(service(true).availableActions(status(SectorStatus.ONBOARDING, null))).isEmpty();
        assertThat(service(true).availableActions(status(SectorStatus.EXITED, null))).isEmpty();
    }

    @Test
    void 能做的操作_列出来的每一个状态机都放行_没列出来的状态机都拒绝() {
        OperatorStatusService service = service(true);
        List<DownstreamStatus> all = List.of(status(SectorStatus.ONBOARDING, null), status(SectorStatus.NORMAL, null),
                status(SectorStatus.PAUSED, StatusActorType.OPERATOR),
                status(SectorStatus.PAUSED, StatusActorType.ENTERPRISE), status(SectorStatus.EXITING, null),
                status(SectorStatus.EXITED, null));
        for (DownstreamStatus current : all) {
            List<OperatorStatusAction> offered = service.availableActions(current);
            for (OperatorStatusAction action : OperatorStatusAction.values()) {
                SectorCommand command = switch (action) {
                    case PAUSE -> pause("依据");
                    case RESUME -> resume("依据");
                    case COMPLETE_EXIT -> completeExit("依据");
                };
                boolean allowed;
                try {
                    next(current, command);
                    allowed = true;
                } catch (com.sdp.common.error.BizException e) {
                    allowed = false;
                }
                assertThat(offered.contains(action)).as("%s 时 %s", current, action).isEqualTo(allowed);
            }
        }
    }

    @Test
    void 开关默认是关着的() {
        assertThat(new EnterpriseOpsProperties().isOperatorPauseEnabled()).isFalse();
    }
}
