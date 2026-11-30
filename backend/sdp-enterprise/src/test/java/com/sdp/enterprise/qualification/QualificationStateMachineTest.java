package com.sdp.enterprise.qualification;

import static com.sdp.enterprise.EnterpriseTestKit.assertError;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.error.CommonErrorCode;
import com.sdp.enterprise.RepoFiles;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * SM-01 的规则。前三组直接读 PRD 04 的原文来对：九个状态一个不多一个不少，状态图上的十七条边一条不多一条不少。
 * 后面把每个状态、每条转换、每个触发方都走一遍：图上有的走得通，图上没有的各有错误码。
 */
class QualificationStateMachineTest {

    /** 状态图里的别名对应哪个状态。 */
    private static final Map<String, QualificationStatus> ALIAS = Map.of("none", QualificationStatus.NONE,
            "wait1", QualificationStatus.PENDING_FIRST, "more", QualificationStatus.SUPPLEMENT,
            "wait2", QualificationStatus.PENDING_SECOND, "rejected", QualificationStatus.REJECTED,
            "ok", QualificationStatus.APPROVED, "paused", QualificationStatus.SUSPENDED,
            "expired", QualificationStatus.EXPIRED, "revoked", QualificationStatus.REVOKED);

    @Test
    void 状态和PRD的状态表一个不多一个不少_叫法相同() {
        String table = sm01().substring(0, sm01().indexOf("```mermaid"));
        Matcher row = Pattern.compile("(?m)^\\| ([^|]+) \\| .+ \\|$").matcher(table);
        List<String> inPrd = new ArrayList<>();
        while (row.find()) {
            if (!row.group(1).equals("状态")) {
                inPrd.add(row.group(1));
            }
        }
        assertThat(inPrd).containsExactly("未申请", "待初审", "待补充", "待复核", "已驳回", "已通过", "已暂停", "已到期",
                "已撤销");
        assertThat(Arrays.stream(QualificationStatus.values()).map(QualificationStatus::label).toList())
                .containsExactlyElementsOf(inPrd);
    }

    @Test
    void 状态图里的别名和状态的叫法对得上() {
        Matcher alias = Pattern.compile("(?m)^\\s*state \"(.+)\" as ([a-z0-9]+)$").matcher(sm01());
        Map<String, String> inPrd = new LinkedHashMap<>();
        while (alias.find()) {
            inPrd.put(alias.group(2), alias.group(1));
        }
        assertThat(inPrd).hasSize(9);
        inPrd.forEach((name, label) -> assertThat(ALIAS.get(name).label()).as(name).isEqualTo(label));
    }

    @Test
    void 转换和PRD状态图上的边一条不多一条不少_说明相同() {
        Matcher edge = Pattern.compile("(?m)^\\s*([a-z0-9]+) --> ([a-z0-9]+): (.+)$").matcher(sm01());
        List<String> inPrd = new ArrayList<>();
        while (edge.find()) {
            inPrd.add(ALIAS.get(edge.group(1)) + " -> " + ALIAS.get(edge.group(2)) + "：" + edge.group(3).trim());
        }
        assertThat(inPrd).hasSize(17);
        assertThat(Arrays.stream(QualificationTransition.values())
                .map(transition -> transition.from() + " -> " + transition.to() + "：" + transition.label()).toList())
                .containsExactlyInAnyOrderElementsOf(inPrd);
        // 图的起点是未申请
        assertThat(sm01()).contains("[*] --> none");
    }

    @Test
    void 每条转换由谁触发_企业提交_调度任务到期_其余都是运营() {
        Set<QualificationTransition> byEnterprise = EnumSet.of(QualificationTransition.SUBMIT,
                QualificationTransition.RESUBMIT, QualificationTransition.REAPPLY_AFTER_REJECTED,
                QualificationTransition.REAPPLY_AFTER_REVOKED);
        for (QualificationTransition transition : QualificationTransition.values()) {
            QualificationActor expected = byEnterprise.contains(transition) ? QualificationActor.ENTERPRISE_ADMIN
                    : transition == QualificationTransition.EXPIRE ? QualificationActor.SCHEDULER
                            : QualificationActor.OPERATOR;
            assertThat(transition.actor()).as(transition.name()).isEqualTo(expected);
        }
    }

    @Test
    void 每个状态每条转换每个触发方都走一遍_图上有的走得通_没有的各有错误码() {
        int allowed = 0;
        int wrongActor = 0;
        int wrongStatus = 0;
        for (QualificationStatus current : QualificationStatus.values()) {
            for (QualificationTransition transition : QualificationTransition.values()) {
                for (QualificationActor actor : QualificationActor.values()) {
                    String what = current + " " + transition + " " + actor;
                    if (transition.actor() != actor) {
                        assertError(() -> QualificationStateMachine.target(current, transition, actor),
                                CommonErrorCode.FORBIDDEN);
                        wrongActor++;
                    } else if (transition.from() != current) {
                        assertError(() -> QualificationStateMachine.target(current, transition, actor),
                                QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED);
                        wrongStatus++;
                    } else {
                        assertThat(QualificationStateMachine.target(current, transition, actor)).as(what)
                                .isEqualTo(transition.to());
                        allowed++;
                    }
                }
            }
        }
        // 9 个状态 × 17 条转换 × 3 个触发方 = 459 种；走得通的正好是图上的 17 条边
        assertThat(allowed).isEqualTo(17);
        assertThat(wrongActor).isEqualTo(9 * 17 * 2);
        assertThat(wrongStatus).isEqualTo(9 * 17 - 17);
        // 没有申请过（null）当未申请
        assertThat(QualificationStateMachine.target(null, QualificationTransition.SUBMIT,
                QualificationActor.ENTERPRISE_ADMIN)).isEqualTo(QualificationStatus.PENDING_FIRST);
    }

    @Test
    void 不允许的转换_逐条点名() {
        QualificationActor ops = QualificationActor.OPERATOR;
        // 待初审不能直接通过，要先初审通过再由另一人复核
        assertNotAllowed(QualificationStatus.PENDING_FIRST, QualificationTransition.SECOND_PASS, ops);
        // 待补充的不能审，要等企业重新提交
        for (QualificationTransition transition : List.of(QualificationTransition.FIRST_PASS,
                QualificationTransition.FIRST_REJECT, QualificationTransition.REQUEST_SUPPLEMENT)) {
            assertNotAllowed(QualificationStatus.SUPPLEMENT, transition, ops);
        }
        // 待复核不能要求补充，只能退回初审、驳回、通过
        assertNotAllowed(QualificationStatus.PENDING_SECOND, QualificationTransition.REQUEST_SUPPLEMENT, ops);
        // 已驳回不能再审，只能企业重新申请
        assertNotAllowed(QualificationStatus.REJECTED, QualificationTransition.FIRST_PASS, ops);
        // 暂停只对已通过的；已到期、已撤销、还在审的都不能暂停
        for (QualificationStatus status : List.of(QualificationStatus.NONE, QualificationStatus.PENDING_FIRST,
                QualificationStatus.SUPPLEMENT, QualificationStatus.PENDING_SECOND, QualificationStatus.REJECTED,
                QualificationStatus.SUSPENDED, QualificationStatus.EXPIRED, QualificationStatus.REVOKED)) {
            assertNotAllowed(status, QualificationTransition.SUSPEND, ops);
        }
        // 恢复只对已暂停的；已到期的要走复核，已撤销的要重新申请
        assertNotAllowed(QualificationStatus.EXPIRED, QualificationTransition.RESUME, ops);
        assertNotAllowed(QualificationStatus.REVOKED, QualificationTransition.RESUME, ops);
        // 已到期的不能撤销（图上撤销只从已通过、已暂停出发）
        assertNotAllowed(QualificationStatus.EXPIRED, QualificationTransition.REVOKE, ops);
        assertNotAllowed(QualificationStatus.EXPIRED, QualificationTransition.REVOKE_SUSPENDED, ops);
        // 已暂停的不会到期
        assertNotAllowed(QualificationStatus.SUSPENDED, QualificationTransition.EXPIRE, QualificationActor.SCHEDULER);
        // 已撤销的不能恢复成已通过，只能重新申请
        assertNotAllowed(QualificationStatus.REVOKED, QualificationTransition.REINSTATE_AFTER_EXPIRED, ops);
        // 已通过、已暂停、已到期的企业不能“重新申请”
        for (QualificationStatus status : List.of(QualificationStatus.APPROVED, QualificationStatus.SUSPENDED,
                QualificationStatus.EXPIRED)) {
            assertNotAllowed(status, QualificationTransition.REAPPLY_AFTER_REJECTED,
                    QualificationActor.ENTERPRISE_ADMIN);
            assertNotAllowed(status, QualificationTransition.SUBMIT, QualificationActor.ENTERPRISE_ADMIN);
        }
        // 企业不能自己下结论，运营不能替企业提交，到期只能由调度任务触发
        assertError(() -> QualificationStateMachine.target(QualificationStatus.PENDING_FIRST,
                QualificationTransition.FIRST_PASS, QualificationActor.ENTERPRISE_ADMIN), CommonErrorCode.FORBIDDEN);
        assertError(() -> QualificationStateMachine.target(QualificationStatus.NONE, QualificationTransition.SUBMIT,
                ops), CommonErrorCode.FORBIDDEN);
        assertError(() -> QualificationStateMachine.target(QualificationStatus.APPROVED,
                QualificationTransition.EXPIRE, ops), CommonErrorCode.FORBIDDEN);
    }

    @Test
    void 企业按提交时走哪条转换_在审的和已通过已暂停已到期的不走资格的转换() {
        assertThat(QualificationStateMachine.submissionFrom(null)).isEqualTo(QualificationTransition.SUBMIT);
        assertThat(QualificationStateMachine.submissionFrom(QualificationStatus.NONE))
                .isEqualTo(QualificationTransition.SUBMIT);
        assertThat(QualificationStateMachine.submissionFrom(QualificationStatus.SUPPLEMENT))
                .isEqualTo(QualificationTransition.RESUBMIT);
        assertThat(QualificationStateMachine.submissionFrom(QualificationStatus.REJECTED))
                .isEqualTo(QualificationTransition.REAPPLY_AFTER_REJECTED);
        assertThat(QualificationStateMachine.submissionFrom(QualificationStatus.REVOKED))
                .isEqualTo(QualificationTransition.REAPPLY_AFTER_REVOKED);
        for (QualificationStatus status : List.of(QualificationStatus.PENDING_FIRST,
                QualificationStatus.PENDING_SECOND, QualificationStatus.APPROVED, QualificationStatus.SUSPENDED,
                QualificationStatus.EXPIRED)) {
            assertError(() -> QualificationStateMachine.submissionFrom(status),
                    QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED);
        }
    }

    @Test
    void 到期复核通过和撤销各从哪两个状态出发() {
        assertThat(QualificationStateMachine.renewalPassFrom(QualificationStatus.APPROVED))
                .isEqualTo(QualificationTransition.RENEW);
        assertThat(QualificationStateMachine.renewalPassFrom(QualificationStatus.EXPIRED))
                .isEqualTo(QualificationTransition.REINSTATE_AFTER_EXPIRED);
        assertThat(QualificationStateMachine.revocationFrom(QualificationStatus.APPROVED))
                .isEqualTo(QualificationTransition.REVOKE);
        assertThat(QualificationStateMachine.revocationFrom(QualificationStatus.SUSPENDED))
                .isEqualTo(QualificationTransition.REVOKE_SUSPENDED);
        for (QualificationStatus status : QualificationStatus.values()) {
            if (status != QualificationStatus.APPROVED && status != QualificationStatus.EXPIRED) {
                assertError(() -> QualificationStateMachine.renewalPassFrom(status),
                        QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED);
            }
            if (status != QualificationStatus.APPROVED && status != QualificationStatus.SUSPENDED) {
                assertError(() -> QualificationStateMachine.revocationFrom(status),
                        QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED);
            }
        }
    }

    @Test
    void 一份申请的步骤只按审核过程里的七条转换走() {
        assertThat(QualificationStateMachine.REVIEW_STEPS).hasSize(7);
        int allowed = 0;
        for (ApplicationStatus current : ApplicationStatus.values()) {
            for (QualificationTransition step : QualificationTransition.values()) {
                boolean ok = QualificationStateMachine.REVIEW_STEPS.contains(step)
                        && step.from() == current.sameAs();
                if (ok) {
                    assertThat(QualificationStateMachine.applicationTarget(current, step, step.actor()).sameAs())
                            .as(current + " " + step).isEqualTo(step.to());
                    allowed++;
                } else {
                    assertError(() -> QualificationStateMachine.applicationTarget(current, step, step.actor()),
                            QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED);
                }
            }
        }
        assertThat(allowed).isEqualTo(7);
        // 已通过、已驳回的申请没有下一步
        for (QualificationTransition step : QualificationStateMachine.REVIEW_STEPS) {
            assertError(() -> QualificationStateMachine.applicationTarget(ApplicationStatus.APPROVED, step,
                    step.actor()), QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED);
            assertError(() -> QualificationStateMachine.applicationTarget(ApplicationStatus.REJECTED, step,
                    step.actor()), QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED);
        }
        assertError(() -> QualificationStateMachine.applicationTarget(ApplicationStatus.PENDING_FIRST,
                QualificationTransition.FIRST_PASS, QualificationActor.ENTERPRISE_ADMIN), CommonErrorCode.FORBIDDEN);
    }

    @Test
    void 只有已通过能用资格认证和演示看板以外的功能() {
        for (QualificationStatus status : QualificationStatus.values()) {
            assertThat(QualificationStateMachine.grantsAccess(status)).as(status.name())
                    .isEqualTo(status == QualificationStatus.APPROVED);
        }
    }

    private static void assertNotAllowed(QualificationStatus from, QualificationTransition transition,
            QualificationActor actor) {
        assertError(() -> QualificationStateMachine.target(from, transition, actor),
                QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED);
    }

    private static String sm01() {
        String prd = RepoFiles.read("docs/prd/04-state-machines.md");
        int from = prd.indexOf("## SM-01 ");
        int to = prd.indexOf("\n## ", from + 1);
        assertThat(from).isGreaterThan(0);
        assertThat(to).isGreaterThan(from);
        return prd.substring(from, to);
    }
}
