package com.sdp.enterprise.admission;

import static com.sdp.enterprise.EnterpriseTestKit.assertError;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.error.CommonErrorCode;
import com.sdp.enterprise.RepoFiles;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * SM-03 的规则。前三组直接读 PRD 04 的原文来对：五个状态一个不多一个不少，状态图上的边一条不多一条不少，
 * “已通过”以后没有出去的边。后面把每个状态、每条转换、每个触发方都走一遍：图上有的走得通，图上没有的各有错误码。
 */
class AdmissionStateMachineTest {

    /** 状态图里的别名对应哪个状态。 */
    private static final Map<String, AdmissionStatus> ALIAS = Map.of("wait", AdmissionStatus.PENDING,
            "more", AdmissionStatus.RETURNED, "ok", AdmissionStatus.APPROVED, "intent", AdmissionStatus.INTENT,
            "hold", AdmissionStatus.DEFERRED);

    /** 包括“还没有申请”（null）在内的全部出发点。 */
    private static final List<AdmissionStatus> STARTS = starts();

    @Test
    void 状态和PRD的状态表一个不多一个不少_叫法相同() {
        Matcher row = Pattern.compile("(?m)^\\| ([^|]+) \\| .+ \\|$").matcher(sm03());
        List<String> inPrd = new ArrayList<>();
        while (row.find()) {
            if (!row.group(1).equals("状态")) {
                inPrd.add(row.group(1));
            }
        }
        assertThat(inPrd).containsExactly("待审核", "退回补充", "已通过", "登记意向", "暂缓");
        assertThat(Arrays.stream(AdmissionStatus.values()).map(AdmissionStatus::label).toList())
                .containsExactlyElementsOf(inPrd);
    }

    @Test
    void 状态图里的别名和状态的叫法对得上() {
        Matcher alias = Pattern.compile("(?m)^\\s*state \"(.+)\" as ([a-z]+)$").matcher(sm03());
        Map<String, String> inPrd = new LinkedHashMap<>();
        while (alias.find()) {
            inPrd.put(alias.group(2), alias.group(1));
        }
        assertThat(inPrd).hasSize(5);
        inPrd.forEach((name, label) -> assertThat(ALIAS.get(name).label()).as(name).isEqualTo(label));
    }

    @Test
    void 转换和PRD状态图上的边一条不多一条不少_说明相同() {
        Matcher edge = Pattern.compile("(?m)^\\s*(\\[\\*]|[a-z]+) --> ([a-z]+): (.+)$").matcher(sm03());
        List<String> inPrd = new ArrayList<>();
        while (edge.find()) {
            AdmissionStatus from = edge.group(1).equals("[*]") ? null : ALIAS.get(edge.group(1));
            inPrd.add(from + " -> " + ALIAS.get(edge.group(2)) + "：" + edge.group(3).trim());
        }
        assertThat(inPrd).hasSize(8);
        assertThat(Arrays.stream(AdmissionTransition.values())
                .map(transition -> transition.from() + " -> " + transition.to() + "：" + transition.label()).toList())
                .containsExactlyInAnyOrderElementsOf(inPrd);
    }

    @Test
    void 已通过是终点_PRD图上它只通向结束_没有任何转换从它出发() {
        assertThat(sm03()).contains("ok --> [*]");
        assertThat(Pattern.compile("(?m)^\\s*ok --> [a-z]+").matcher(sm03()).find()).isFalse();
        assertThat(AdmissionTransition.values()).noneMatch(t -> t.from() == AdmissionStatus.APPROVED);
    }

    @Test
    void 每条转换由谁触发_企业提交和重新提交_运营下结论和放回() {
        assertThat(AdmissionTransition.SUBMIT.actor()).isEqualTo(AdmissionActor.ENTERPRISE);
        assertThat(AdmissionTransition.RESUBMIT.actor()).isEqualTo(AdmissionActor.ENTERPRISE);
        assertThat(AdmissionTransition.RESUBMIT_AFTER_SCOPE_OPENED.actor()).isEqualTo(AdmissionActor.ENTERPRISE);
        assertThat(AdmissionTransition.RETURN.actor()).isEqualTo(AdmissionActor.OPERATOR);
        assertThat(AdmissionTransition.APPROVE.actor()).isEqualTo(AdmissionActor.OPERATOR);
        assertThat(AdmissionTransition.REGISTER_INTENT.actor()).isEqualTo(AdmissionActor.OPERATOR);
        assertThat(AdmissionTransition.DEFER.actor()).isEqualTo(AdmissionActor.OPERATOR);
        assertThat(AdmissionTransition.REOPEN.actor()).isEqualTo(AdmissionActor.OPERATOR);
    }

    @Test
    void 每个状态每条转换每个触发方都走一遍_图上有的走得通_没有的各有错误码() {
        int allowed = 0;
        int wrongActor = 0;
        int wrongStatus = 0;
        for (AdmissionStatus current : STARTS) {
            for (AdmissionTransition transition : AdmissionTransition.values()) {
                for (AdmissionActor actor : AdmissionActor.values()) {
                    String what = current + " " + transition + " " + actor;
                    if (transition.actor() != actor) {
                        assertError(() -> AdmissionStateMachine.target(current, transition, actor),
                                CommonErrorCode.FORBIDDEN);
                        wrongActor++;
                    } else if (transition.from() != current) {
                        assertError(() -> AdmissionStateMachine.target(current, transition, actor),
                                AdmissionErrorCode.ADMISSION_TRANSITION_NOT_ALLOWED);
                        wrongStatus++;
                    } else {
                        assertThat(AdmissionStateMachine.target(current, transition, actor)).as(what)
                                .isEqualTo(transition.to());
                        allowed++;
                    }
                }
            }
        }
        // 6 个出发点 × 8 条转换 × 2 个触发方 = 96 种；走得通的正好是图上的 8 条边
        assertThat(allowed).isEqualTo(8);
        assertThat(wrongActor).isEqualTo(48);
        assertThat(wrongStatus).isEqualTo(40);
    }

    @Test
    void 不允许的转换_逐条点名() {
        // 已通过以后什么都不能做
        for (AdmissionTransition transition : AdmissionTransition.values()) {
            assertError(() -> AdmissionStateMachine.target(AdmissionStatus.APPROVED, transition, transition.actor()),
                    AdmissionErrorCode.ADMISSION_TRANSITION_NOT_ALLOWED);
        }
        // 退回补充、登记意向、暂缓的申请不能直接通过，要先回到待审核
        for (AdmissionStatus status : List.of(AdmissionStatus.RETURNED, AdmissionStatus.INTENT,
                AdmissionStatus.DEFERRED)) {
            assertError(() -> AdmissionStateMachine.target(status, AdmissionTransition.APPROVE,
                    AdmissionActor.OPERATOR), AdmissionErrorCode.ADMISSION_TRANSITION_NOT_ALLOWED);
        }
        // 登记意向和暂缓之间不能互相转
        assertError(() -> AdmissionStateMachine.target(AdmissionStatus.INTENT, AdmissionTransition.DEFER,
                AdmissionActor.OPERATOR), AdmissionErrorCode.ADMISSION_TRANSITION_NOT_ALLOWED);
        assertError(() -> AdmissionStateMachine.target(AdmissionStatus.DEFERRED, AdmissionTransition.REGISTER_INTENT,
                AdmissionActor.OPERATOR), AdmissionErrorCode.ADMISSION_TRANSITION_NOT_ALLOWED);
        // 放回待审核只对暂缓的申请
        assertError(() -> AdmissionStateMachine.target(AdmissionStatus.INTENT, AdmissionTransition.REOPEN,
                AdmissionActor.OPERATOR), AdmissionErrorCode.ADMISSION_TRANSITION_NOT_ALLOWED);
        // 企业不能自己下结论，运营不能替企业提交
        assertError(() -> AdmissionStateMachine.target(AdmissionStatus.PENDING, AdmissionTransition.APPROVE,
                AdmissionActor.ENTERPRISE), CommonErrorCode.FORBIDDEN);
        assertError(() -> AdmissionStateMachine.target(AdmissionStatus.DEFERRED, AdmissionTransition.REOPEN,
                AdmissionActor.ENTERPRISE), CommonErrorCode.FORBIDDEN);
        assertError(() -> AdmissionStateMachine.target(AdmissionStatus.RETURNED, AdmissionTransition.RESUBMIT,
                AdmissionActor.OPERATOR), CommonErrorCode.FORBIDDEN);
    }

    @Test
    void 企业按提交时走哪条转换_待审核已通过暂缓的不能提交() {
        assertThat(AdmissionStateMachine.submissionFrom(null)).isEqualTo(AdmissionTransition.SUBMIT);
        assertThat(AdmissionStateMachine.submissionFrom(AdmissionStatus.RETURNED))
                .isEqualTo(AdmissionTransition.RESUBMIT);
        assertThat(AdmissionStateMachine.submissionFrom(AdmissionStatus.INTENT))
                .isEqualTo(AdmissionTransition.RESUBMIT_AFTER_SCOPE_OPENED);
        for (AdmissionStatus status : List.of(AdmissionStatus.PENDING, AdmissionStatus.APPROVED,
                AdmissionStatus.DEFERRED)) {
            assertError(() -> AdmissionStateMachine.submissionFrom(status),
                    AdmissionErrorCode.ADMISSION_TRANSITION_NOT_ALLOWED);
        }
        for (AdmissionStatus status : STARTS) {
            boolean can = AdmissionApplicationService.canSubmit(status);
            assertThat(can).as(String.valueOf(status)).isEqualTo(status == null
                    || status == AdmissionStatus.RETURNED || status == AdmissionStatus.INTENT);
        }
    }

    @Test
    void 运营的四种结论各对应一条从待审核出发的转换() {
        assertThat(AdmissionConclusion.APPROVE.transition()).isEqualTo(AdmissionTransition.APPROVE);
        assertThat(AdmissionConclusion.RETURN.transition()).isEqualTo(AdmissionTransition.RETURN);
        assertThat(AdmissionConclusion.REGISTER_INTENT.transition()).isEqualTo(AdmissionTransition.REGISTER_INTENT);
        assertThat(AdmissionConclusion.DEFER.transition()).isEqualTo(AdmissionTransition.DEFER);
        for (AdmissionConclusion conclusion : AdmissionConclusion.values()) {
            assertThat(conclusion.transition().from()).isEqualTo(AdmissionStatus.PENDING);
            assertThat(conclusion.transition().actor()).isEqualTo(AdmissionActor.OPERATOR);
        }
    }

    private static List<AdmissionStatus> starts() {
        List<AdmissionStatus> starts = new ArrayList<>();
        starts.add(null);
        starts.addAll(Arrays.asList(AdmissionStatus.values()));
        return starts;
    }

    private static String sm03() {
        String prd = RepoFiles.read("docs/prd/04-state-machines.md");
        int from = prd.indexOf("## SM-03 ");
        int to = prd.indexOf("\n## ", from + 1);
        assertThat(from).isGreaterThan(0);
        assertThat(to).isGreaterThan(from);
        return prd.substring(from, to);
    }
}
