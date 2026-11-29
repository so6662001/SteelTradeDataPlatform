package com.sdp.enterprise.status;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCode;
import com.sdp.enterprise.EnterpriseErrorCode;
import com.sdp.enterprise.RepoFiles;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

/**
 * SM-04 的规则。前两组直接读 PRD 04 的原文来对：状态表逐格相同，状态图上的边一条不多一条不少。
 */
class SectorStateMachineTest {

    private static final long ENTERPRISE = 9_530_001L;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 29, 10, 0);
    private static final Duration COOLING_OFF = Duration.ofDays(7);

    private static final Map<String, SectorStatus> ALIASES = Map.of("onboarding", SectorStatus.ONBOARDING, "normal",
            SectorStatus.NORMAL, "paused", SectorStatus.PAUSED, "exiting", SectorStatus.EXITING, "exited",
            SectorStatus.EXITED);

    // ------------------------------------------------------------ 和 PRD 原文一致

    @Test
    void 状态表和PRD的SM04逐格相同() {
        List<String[]> rows = new ArrayList<>();
        for (String line : sm04().split("\n")) {
            String[] cells = line.split("\\|");
            // 状态表是五列的：状态、含义、接口、对订阅厂家、对带动厂家
            if (cells.length == 6 && !cells[1].contains("状态") && !cells[1].contains("---")) {
                rows.add(Arrays.stream(cells).map(String::trim).toArray(String[]::new));
            }
        }

        assertThat(rows).hasSize(SectorStatus.values().length);
        for (int i = 0; i < rows.size(); i++) {
            SectorStatus status = SectorStatus.values()[i];
            String[] row = rows.get(i);
            assertThat(status.label()).isEqualTo(row[1]);
            assertThat(status.uploadAccepted() ? "可用" : "拒收").as(status + " 的接口").isEqualTo(row[3]);
            assertThat(status.subscriberEffect().label()).as(status + " 对订阅厂家").isEqualTo(row[4]);
            assertThat(status.referrerDisplay().label()).as(status + " 对带动厂家").isEqualTo(row[5]);
        }
    }

    @Test
    void 转换和PRD的状态图一条不多一条不少() {
        Set<String> inPrd = new LinkedHashSet<>();
        Matcher edge = Pattern.compile("(?m)^\\s*(\\[\\*]|[a-z]+) --> ([a-z]+): (.+)$").matcher(sm04());
        while (edge.find()) {
            String from = edge.group(1).equals("[*]") ? "无" : ALIASES.get(edge.group(1)).name();
            inPrd.add(from + "->" + ALIASES.get(edge.group(2)).name());
        }

        Set<String> inCode = new LinkedHashSet<>();
        for (SectorTransition transition : SectorTransition.values()) {
            if (transition.from().isEmpty()) {
                inCode.add("无->" + transition.to().name());
            }
            for (SectorStatus from : transition.from()) {
                assertThat(inCode.add(from.name() + "->" + transition.to().name()))
                        .as("两条转换不能是同一条边：" + transition).isTrue();
            }
        }

        assertThat(inPrd).hasSize(10);
        assertThat(inCode).containsExactlyInAnyOrderElementsOf(inPrd);
    }

    @Test
    void 状态图上每条边的说明和转换的名字对得上() {
        Map<String, SectorTransition> byEdgeLabel = Map.of("准入通过", SectorTransition.ADMIT, "首次有效报送",
                SectorTransition.FIRST_VALID_REPORT, "企业管理员暂停", SectorTransition.PAUSE, "企业管理员恢复",
                SectorTransition.RESUME, "申请退出", SectorTransition.REQUEST_EXIT, "冷静期内撤回",
                SectorTransition.WITHDRAW_EXIT, "冷静期结束", SectorTransition.COMPLETE_EXIT, "重新认证、签约、联调",
                SectorTransition.READMIT);
        Matcher edge = Pattern.compile("(?m)^\\s*(\\[\\*]|[a-z]+) --> ([a-z]+): (.+)$").matcher(sm04());
        int edges = 0;
        while (edge.find()) {
            edges++;
            SectorTransition transition = byEdgeLabel.get(edge.group(3).trim());
            assertThat(transition).as("状态图上的“" + edge.group(3) + "”").isNotNull();
            assertThat(transition.to()).isEqualTo(ALIASES.get(edge.group(2)));
            if (edge.group(1).equals("[*]")) {
                assertThat(transition.from()).isEmpty();
            } else {
                assertThat(transition.from()).contains(ALIASES.get(edge.group(1)));
            }
        }
        assertThat(edges).isEqualTo(10);
        assertThat(byEdgeLabel.values()).containsExactlyInAnyOrder(SectorTransition.values());
    }

    @Test
    void 触发方和SM04的转换表一致_运营只多出暂停恢复和准入() {
        assertThat(SectorTransition.PAUSE.triggers())
                .containsExactlyInAnyOrder(StatusActorType.ENTERPRISE, StatusActorType.OPERATOR);
        assertThat(SectorTransition.RESUME.triggers())
                .containsExactlyInAnyOrder(StatusActorType.ENTERPRISE, StatusActorType.OPERATOR);
        assertThat(SectorTransition.REQUEST_EXIT.triggers()).containsExactly(StatusActorType.ENTERPRISE);
        assertThat(SectorTransition.WITHDRAW_EXIT.triggers()).containsExactly(StatusActorType.ENTERPRISE);
        assertThat(SectorTransition.COMPLETE_EXIT.triggers()).containsExactly(StatusActorType.SYSTEM);
        assertThat(SectorTransition.FIRST_VALID_REPORT.triggers()).containsExactly(StatusActorType.SYSTEM);
        assertThat(SectorTransition.ADMIT.triggers())
                .containsExactlyInAnyOrder(StatusActorType.OPERATOR, StatusActorType.SYSTEM);
        assertThat(SectorTransition.READMIT.triggers())
                .containsExactlyInAnyOrder(StatusActorType.OPERATOR, StatusActorType.SYSTEM);
    }

    // ------------------------------------------------------------ 每一种组合

    @Test
    void 每个状态乘每条转换乘每个触发方_只有表里的能走_其余各有明确的错误码() {
        List<SectorStatus> currents = new ArrayList<>(Arrays.asList(SectorStatus.values()));
        currents.add(null);
        int allowed = 0;
        int forbidden = 0;
        int notAllowed = 0;
        for (SectorStatus current : currents) {
            for (SectorTransition transition : SectorTransition.values()) {
                for (StatusActorType actor : StatusActorType.values()) {
                    boolean byActor = transition.triggers().contains(actor);
                    boolean byState = current == null ? transition.from().isEmpty()
                            : transition.from().contains(current);
                    if (byActor && byState) {
                        assertThat(SectorStateMachine.target(current, transition, actor)).isEqualTo(transition.to());
                        allowed++;
                    } else if (!byActor) {
                        assertError(() -> SectorStateMachine.target(current, transition, actor),
                                CommonErrorCode.FORBIDDEN);
                        forbidden++;
                    } else {
                        assertError(() -> SectorStateMachine.target(current, transition, actor),
                                EnterpriseErrorCode.SECTOR_TRANSITION_NOT_ALLOWED);
                        notAllowed++;
                    }
                }
            }
        }
        // 能走的：准入 2、首次报送 1、暂停 2、恢复 2、申请退出 3、撤回 1、办结 1、重新入驻 2
        assertThat(allowed).isEqualTo(14);
        assertThat(allowed + forbidden + notAllowed).isEqualTo(6 * 8 * 3);
        assertThat(notAllowed).isEqualTo(12 * 6 - 14);
    }

    @Test
    void 不允许的转换逐条点名() {
        // 入驻中不能暂停、不能恢复；正常不能恢复、不能撤回；已暂停不能再暂停；已退出只能重新入驻
        assertNotAllowed(SectorStatus.ONBOARDING, SectorTransition.PAUSE, StatusActorType.ENTERPRISE);
        assertNotAllowed(SectorStatus.ONBOARDING, SectorTransition.RESUME, StatusActorType.ENTERPRISE);
        assertNotAllowed(SectorStatus.NORMAL, SectorTransition.RESUME, StatusActorType.ENTERPRISE);
        assertNotAllowed(SectorStatus.NORMAL, SectorTransition.WITHDRAW_EXIT, StatusActorType.ENTERPRISE);
        assertNotAllowed(SectorStatus.NORMAL, SectorTransition.FIRST_VALID_REPORT, StatusActorType.SYSTEM);
        assertNotAllowed(SectorStatus.NORMAL, SectorTransition.COMPLETE_EXIT, StatusActorType.SYSTEM);
        assertNotAllowed(SectorStatus.PAUSED, SectorTransition.PAUSE, StatusActorType.OPERATOR);
        assertNotAllowed(SectorStatus.PAUSED, SectorTransition.FIRST_VALID_REPORT, StatusActorType.SYSTEM);
        assertNotAllowed(SectorStatus.EXITING, SectorTransition.REQUEST_EXIT, StatusActorType.ENTERPRISE);
        assertNotAllowed(SectorStatus.EXITING, SectorTransition.RESUME, StatusActorType.ENTERPRISE);
        assertNotAllowed(SectorStatus.EXITING, SectorTransition.PAUSE, StatusActorType.ENTERPRISE);
        assertNotAllowed(SectorStatus.EXITED, SectorTransition.REQUEST_EXIT, StatusActorType.ENTERPRISE);
        assertNotAllowed(SectorStatus.EXITED, SectorTransition.RESUME, StatusActorType.ENTERPRISE);
        assertNotAllowed(SectorStatus.EXITED, SectorTransition.WITHDRAW_EXIT, StatusActorType.ENTERPRISE);
        assertNotAllowed(SectorStatus.EXITED, SectorTransition.ADMIT, StatusActorType.OPERATOR);
        assertNotAllowed(SectorStatus.NORMAL, SectorTransition.READMIT, StatusActorType.OPERATOR);
        assertNotAllowed(SectorStatus.NORMAL, SectorTransition.ADMIT, StatusActorType.SYSTEM);
        // 还没有板块状态的企业只能走“准入通过”
        assertNotAllowed(null, SectorTransition.PAUSE, StatusActorType.ENTERPRISE);
        assertNotAllowed(null, SectorTransition.READMIT, StatusActorType.SYSTEM);
    }

    @Test
    void 触发方不对的逐条点名() {
        // 运营不能替企业申请退出、撤回；企业不能自己办结退出、不能自己给自己准入；系统不能暂停
        assertForbidden(SectorStatus.NORMAL, SectorTransition.REQUEST_EXIT, StatusActorType.OPERATOR);
        assertForbidden(SectorStatus.EXITING, SectorTransition.WITHDRAW_EXIT, StatusActorType.OPERATOR);
        assertForbidden(SectorStatus.EXITING, SectorTransition.COMPLETE_EXIT, StatusActorType.ENTERPRISE);
        assertForbidden(SectorStatus.EXITING, SectorTransition.COMPLETE_EXIT, StatusActorType.OPERATOR);
        assertForbidden(null, SectorTransition.ADMIT, StatusActorType.ENTERPRISE);
        assertForbidden(SectorStatus.EXITED, SectorTransition.READMIT, StatusActorType.ENTERPRISE);
        assertForbidden(SectorStatus.ONBOARDING, SectorTransition.FIRST_VALID_REPORT, StatusActorType.ENTERPRISE);
        assertForbidden(SectorStatus.ONBOARDING, SectorTransition.FIRST_VALID_REPORT, StatusActorType.OPERATOR);
        assertForbidden(SectorStatus.NORMAL, SectorTransition.PAUSE, StatusActorType.SYSTEM);
        assertForbidden(SectorStatus.PAUSED, SectorTransition.RESUME, StatusActorType.SYSTEM);
    }

    // ------------------------------------------------------------ 走完以后的样子和各条规则

    @Test
    void 准入通过_从没有状态到入驻中_版本号从1起() {
        DownstreamStatus next = next(null, SectorCommand.of(SectorTransition.ADMIT, StatusActorType.OPERATOR));

        assertThat(next).isEqualTo(new DownstreamStatus(ENTERPRISE, SectorStatus.ONBOARDING, 1, NOW, null, null,
                null));
    }

    @Test
    void 首次有效报送_入驻中到正常_版本号加1() {
        DownstreamStatus next = next(status(SectorStatus.ONBOARDING, 1),
                SectorCommand.of(SectorTransition.FIRST_VALID_REPORT, StatusActorType.SYSTEM));

        assertThat(next).isEqualTo(new DownstreamStatus(ENTERPRISE, SectorStatus.NORMAL, 2, NOW, null, null, null));
    }

    @Test
    void 企业管理员暂停_要已阅读影响提示() {
        DownstreamStatus normal = status(SectorStatus.NORMAL, 2);

        assertError(() -> next(normal, SectorCommand.enterprisePause(false)),
                EnterpriseErrorCode.PAUSE_IMPACT_NOT_ACKNOWLEDGED);
        assertThat(next(normal, SectorCommand.enterprisePause(true))).isEqualTo(
                new DownstreamStatus(ENTERPRISE, SectorStatus.PAUSED, 3, NOW, StatusActorType.ENTERPRISE, null, null));
    }

    @Test
    void 运营暂停和恢复_必须写依据() {
        DownstreamStatus normal = status(SectorStatus.NORMAL, 2);
        for (String blank : new String[] {null, "", "   "}) {
            assertError(() -> next(normal,
                    SectorCommand.withReason(SectorTransition.PAUSE, StatusActorType.OPERATOR, blank)),
                    EnterpriseErrorCode.OPERATOR_REASON_REQUIRED);
        }
        DownstreamStatus paused = next(normal,
                SectorCommand.withReason(SectorTransition.PAUSE, StatusActorType.OPERATOR, "连续上传异常数据，核实期间暂停"));
        assertThat(paused.status()).isEqualTo(SectorStatus.PAUSED);
        assertThat(paused.pausedBy()).isEqualTo(StatusActorType.OPERATOR);

        assertError(() -> next(paused, SectorCommand.of(SectorTransition.RESUME, StatusActorType.OPERATOR)),
                EnterpriseErrorCode.OPERATOR_REASON_REQUIRED);
        DownstreamStatus resumed = next(paused,
                SectorCommand.withReason(SectorTransition.RESUME, StatusActorType.OPERATOR, "已核实，恢复"));
        assertThat(resumed).isEqualTo(new DownstreamStatus(ENTERPRISE, SectorStatus.NORMAL, 4, NOW, null, null,
                null));
    }

    @Test
    void 谁暂停的谁恢复() {
        DownstreamStatus byOperator = paused(StatusActorType.OPERATOR);
        DownstreamStatus byEnterprise = paused(StatusActorType.ENTERPRISE);

        assertError(() -> next(byOperator, SectorCommand.of(SectorTransition.RESUME, StatusActorType.ENTERPRISE)),
                EnterpriseErrorCode.RESUME_BY_OTHER_PARTY);
        assertError(() -> next(byEnterprise,
                SectorCommand.withReason(SectorTransition.RESUME, StatusActorType.OPERATOR, "替企业恢复")),
                EnterpriseErrorCode.RESUME_BY_OTHER_PARTY);
        assertThat(next(byEnterprise, SectorCommand.of(SectorTransition.RESUME, StatusActorType.ENTERPRISE)).status())
                .isEqualTo(SectorStatus.NORMAL);
    }

    @Test
    void 申请退出_正常_已暂停_入驻中都可以_开始计冷静期() {
        for (SectorStatus from : List.of(SectorStatus.NORMAL, SectorStatus.ONBOARDING)) {
            DownstreamStatus next = next(status(from, 5),
                    SectorCommand.of(SectorTransition.REQUEST_EXIT, StatusActorType.ENTERPRISE));
            assertThat(next).as("从" + from.label()).isEqualTo(new DownstreamStatus(ENTERPRISE, SectorStatus.EXITING, 6,
                    NOW, null, NOW, NOW.plusDays(7)));
        }
        DownstreamStatus fromPaused = next(paused(StatusActorType.OPERATOR),
                SectorCommand.of(SectorTransition.REQUEST_EXIT, StatusActorType.ENTERPRISE));
        assertThat(fromPaused.status()).isEqualTo(SectorStatus.EXITING);
        assertThat(fromPaused.pausedBy()).as("记着原来是运营暂停的").isEqualTo(StatusActorType.OPERATOR);
        assertThat(fromPaused.coolingOffEndsAt()).isEqualTo(NOW.plusDays(7));
    }

    @Test
    void 冷静期的天数是参数() {
        DownstreamStatus next = SectorStateMachine.next(ENTERPRISE, status(SectorStatus.NORMAL, 2),
                SectorCommand.of(SectorTransition.REQUEST_EXIT, StatusActorType.ENTERPRISE), NOW, Duration.ofDays(3));

        assertThat(next.coolingOffEndsAt()).isEqualTo(NOW.plusDays(3));
    }

    @Test
    void 撤回退出_只在冷静期内_回到已暂停_不是直接回到正常() {
        DownstreamStatus exiting = new DownstreamStatus(ENTERPRISE, SectorStatus.EXITING, 6, NOW.minusDays(1), null,
                NOW.minusDays(1), NOW.plusDays(6));
        SectorCommand withdraw = SectorCommand.of(SectorTransition.WITHDRAW_EXIT, StatusActorType.ENTERPRISE);

        DownstreamStatus withdrawn = next(exiting, withdraw);
        assertThat(withdrawn).isEqualTo(new DownstreamStatus(ENTERPRISE, SectorStatus.PAUSED, 7, NOW,
                StatusActorType.ENTERPRISE, null, null));
        // 冷静期结束的那一刻起就不能撤回了
        assertError(() -> SectorStateMachine.next(ENTERPRISE, exiting, withdraw, exiting.coolingOffEndsAt(),
                COOLING_OFF), EnterpriseErrorCode.COOLING_OFF_ENDED);
        assertError(() -> SectorStateMachine.next(ENTERPRISE, exiting, withdraw, NOW.plusDays(30), COOLING_OFF),
                EnterpriseErrorCode.COOLING_OFF_ENDED);
        assertThat(SectorStateMachine.next(ENTERPRISE, exiting, withdraw,
                exiting.coolingOffEndsAt().minusNanos(1_000_000), COOLING_OFF).status())
                .isEqualTo(SectorStatus.PAUSED);
    }

    @Test
    void 运营暂停以后申请退出再撤回_还是回到运营的暂停上() {
        DownstreamStatus exiting = next(paused(StatusActorType.OPERATOR),
                SectorCommand.of(SectorTransition.REQUEST_EXIT, StatusActorType.ENTERPRISE));
        DownstreamStatus withdrawn = next(exiting,
                SectorCommand.of(SectorTransition.WITHDRAW_EXIT, StatusActorType.ENTERPRISE));

        assertThat(withdrawn.pausedBy()).isEqualTo(StatusActorType.OPERATOR);
        assertError(() -> next(withdrawn, SectorCommand.of(SectorTransition.RESUME, StatusActorType.ENTERPRISE)),
                EnterpriseErrorCode.RESUME_BY_OTHER_PARTY);
    }

    @Test
    void 冷静期结束才办结退出_退出以后留着申请时间和冷静期结束时间() {
        DownstreamStatus exiting = new DownstreamStatus(ENTERPRISE, SectorStatus.EXITING, 6, NOW.minusDays(7),
                StatusActorType.ENTERPRISE, NOW.minusDays(7), NOW);
        SectorCommand complete = SectorCommand.of(SectorTransition.COMPLETE_EXIT, StatusActorType.SYSTEM);

        assertError(() -> SectorStateMachine.next(ENTERPRISE, exiting, complete, NOW.minusSeconds(1), COOLING_OFF),
                EnterpriseErrorCode.COOLING_OFF_NOT_ENDED);
        assertThat(next(exiting, complete)).isEqualTo(new DownstreamStatus(ENTERPRISE, SectorStatus.EXITED, 7, NOW,
                null, NOW.minusDays(7), NOW));
    }

    @Test
    void 已退出的重新入驻_回到入驻中_清掉退出的时间() {
        DownstreamStatus exited = new DownstreamStatus(ENTERPRISE, SectorStatus.EXITED, 7, NOW.minusDays(30), null,
                NOW.minusDays(37), NOW.minusDays(30));

        assertThat(next(exited, SectorCommand.of(SectorTransition.READMIT, StatusActorType.SYSTEM)))
                .isEqualTo(new DownstreamStatus(ENTERPRISE, SectorStatus.ONBOARDING, 8, NOW, null, null, null));
    }

    @Test
    void 入驻中申请退出再撤回_照SM04回到已暂停_恢复以后是正常() {
        DownstreamStatus exiting = next(status(SectorStatus.ONBOARDING, 1),
                SectorCommand.of(SectorTransition.REQUEST_EXIT, StatusActorType.ENTERPRISE));
        DownstreamStatus paused = next(exiting,
                SectorCommand.of(SectorTransition.WITHDRAW_EXIT, StatusActorType.ENTERPRISE));
        DownstreamStatus resumed = next(paused, SectorCommand.of(SectorTransition.RESUME, StatusActorType.ENTERPRISE));

        assertThat(paused.status()).isEqualTo(SectorStatus.PAUSED);
        assertThat(resumed.status()).isEqualTo(SectorStatus.NORMAL);
        assertThat(resumed.statusVersion()).isEqualTo(4);
    }

    // ------------------------------------------------------------ 辅助

    private static String sm04() {
        String prd = RepoFiles.read("docs/prd/04-state-machines.md");
        int from = prd.indexOf("## SM-04 ");
        int to = prd.indexOf("\n## ", from + 1);
        assertThat(from).isPositive();
        return prd.substring(from, to);
    }

    private static DownstreamStatus next(DownstreamStatus current, SectorCommand command) {
        return SectorStateMachine.next(ENTERPRISE, current, command, NOW, COOLING_OFF);
    }

    private static DownstreamStatus status(SectorStatus status, long version) {
        return new DownstreamStatus(ENTERPRISE, status, version, NOW.minusDays(1), null, null, null);
    }

    private static DownstreamStatus paused(StatusActorType by) {
        return new DownstreamStatus(ENTERPRISE, SectorStatus.PAUSED, 3, NOW.minusDays(1), by, null, null);
    }

    private static void assertNotAllowed(SectorStatus current, SectorTransition transition, StatusActorType actor) {
        assertError(() -> SectorStateMachine.target(current, transition, actor),
                EnterpriseErrorCode.SECTOR_TRANSITION_NOT_ALLOWED);
    }

    private static void assertForbidden(SectorStatus current, SectorTransition transition, StatusActorType actor) {
        assertError(() -> SectorStateMachine.target(current, transition, actor), CommonErrorCode.FORBIDDEN);
    }

    private static void assertError(ThrowingCallable call, ErrorCode expected) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BizException.class,
                e -> assertThat(e.errorCode()).isEqualTo(expected));
    }
}
