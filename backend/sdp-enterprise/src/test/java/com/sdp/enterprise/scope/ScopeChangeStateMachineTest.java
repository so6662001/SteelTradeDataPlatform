package com.sdp.enterprise.scope;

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
 * SM-02 的规则。前四组直接读 PRD 04 的原文来对：六个状态一个不多一个不少，状态图上的八条边一条不多一条不少，
 * 三个终点正好是图上画了终止边的三个。后面把每个状态、每条转换、每个触发方都走一遍：图上有的走得通，图上没有的各有错误码。
 */
class ScopeChangeStateMachineTest {

    /** 状态图里的别名对应哪个状态。 */
    private static final Map<String, ScopeChangeStatus> ALIAS = Map.of("qual", ScopeChangeStatus.PENDING_QUALIFICATION,
            "review", ScopeChangeStatus.PENDING_REVIEW, "pending", ScopeChangeStatus.PENDING_EFFECTIVE,
            "done", ScopeChangeStatus.EXECUTED, "rejected", ScopeChangeStatus.REJECTED,
            "withdrawn", ScopeChangeStatus.WITHDRAWN);

    private static final ScopeChangeActor MILL = ScopeChangeActor.ENTERPRISE_ADMIN;
    private static final ScopeChangeActor OPS = ScopeChangeActor.OPERATOR;
    private static final ScopeChangeActor JOB = ScopeChangeActor.SCHEDULER;

    @Test
    void 状态和PRD的状态表一个不多一个不少_叫法相同() {
        String table = sm02().substring(0, sm02().indexOf("```mermaid"));
        Matcher row = Pattern.compile("(?m)^\\| ([^|]+) \\| .+ \\|$").matcher(table);
        List<String> inPrd = new ArrayList<>();
        while (row.find()) {
            if (!row.group(1).equals("状态")) {
                inPrd.add(row.group(1));
            }
        }
        assertThat(inPrd).containsExactly("待资格审核", "待复核", "待生效", "已执行", "已驳回", "已撤回");
        assertThat(Arrays.stream(ScopeChangeStatus.values()).map(ScopeChangeStatus::label).toList())
                .containsExactlyElementsOf(inPrd);
    }

    @Test
    void 状态图里的别名和状态的叫法对得上() {
        Matcher alias = Pattern.compile("(?m)^\\s*state \"(.+)\" as ([a-z0-9]+)$").matcher(sm02());
        Map<String, String> inPrd = new LinkedHashMap<>();
        while (alias.find()) {
            inPrd.put(alias.group(2), alias.group(1));
        }
        assertThat(inPrd).hasSize(6);
        inPrd.forEach((name, label) -> assertThat(ALIAS.get(name).label()).as(name).isEqualTo(label));
    }

    @Test
    void 转换和PRD状态图上的边一条不多一条不少_说明相同() {
        Matcher edge = Pattern.compile("(?m)^\\s*(\\[\\*\\]|[a-z0-9]+) --> ([a-z0-9]+): (.+)$").matcher(sm02());
        List<String> inPrd = new ArrayList<>();
        while (edge.find()) {
            String from = edge.group(1).equals("[*]") ? "null" : String.valueOf(ALIAS.get(edge.group(1)));
            inPrd.add(from + " -> " + ALIAS.get(edge.group(2)) + "：" + edge.group(3).trim());
        }
        assertThat(inPrd).hasSize(8);
        assertThat(Arrays.stream(ScopeChangeTransition.values())
                .map(transition -> transition.from() + " -> " + transition.to() + "：" + transition.label()).toList())
                .containsExactlyInAnyOrderElementsOf(inPrd);
    }

    @Test
    void 终点正好是图上画了终止边的三个_从终点出发没有转换_没办完的是另外三个() {
        Matcher end = Pattern.compile("(?m)^\\s*([a-z0-9]+) --> \\[\\*\\]$").matcher(sm02());
        Set<ScopeChangeStatus> inPrd = EnumSet.noneOf(ScopeChangeStatus.class);
        while (end.find()) {
            inPrd.add(ALIAS.get(end.group(1)));
        }
        assertThat(inPrd).containsExactlyInAnyOrder(ScopeChangeStatus.EXECUTED, ScopeChangeStatus.REJECTED,
                ScopeChangeStatus.WITHDRAWN);
        for (ScopeChangeTransition transition : ScopeChangeTransition.values()) {
            assertThat(inPrd).as(transition.name()).doesNotContain(transition.from());
        }
        for (ScopeChangeStatus status : ScopeChangeStatus.values()) {
            assertThat(status.open()).as(status.name()).isEqualTo(!inPrd.contains(status));
        }
    }

    @Test
    void 每条转换由谁触发_逐条点名() {
        Map<ScopeChangeTransition, Set<ScopeChangeActor>> expected = new LinkedHashMap<>();
        // 增加由厂家申请
        expected.put(ScopeChangeTransition.APPLY_ADD, EnumSet.of(MILL));
        // 减少：厂家自己发起，或者运营发起（PRD 转换表：“厂家发起的须先确认受影响内容”，OP-26 运营发起）
        expected.put(ScopeChangeTransition.INITIATE, EnumSet.of(MILL, OPS));
        // 资格审核、复核都是运营
        expected.put(ScopeChangeTransition.QUALIFICATION_PASS, EnumSet.of(OPS));
        expected.put(ScopeChangeTransition.QUALIFICATION_REJECT, EnumSet.of(OPS));
        expected.put(ScopeChangeTransition.REVIEW_APPROVE, EnumSet.of(OPS));
        expected.put(ScopeChangeTransition.REVIEW_REJECT, EnumSet.of(OPS));
        // 谁发起的谁撤回
        expected.put(ScopeChangeTransition.WITHDRAW, EnumSet.of(MILL, OPS));
        // 到生效日只有调度任务
        expected.put(ScopeChangeTransition.EXECUTE, EnumSet.of(JOB));
        assertThat(expected).hasSize(ScopeChangeTransition.values().length);
        expected.forEach((transition, actors) -> assertThat(transition.actors()).as(transition.name())
                .containsExactlyInAnyOrderElementsOf(actors));
    }

    @Test
    void 每个状态每条转换每个触发方都走一遍_图上有的走得通_没有的各有错误码() {
        List<ScopeChangeStatus> currents = new ArrayList<>(Arrays.asList(ScopeChangeStatus.values()));
        currents.add(null);
        int allowed = 0;
        int wrongActor = 0;
        int wrongStatus = 0;
        for (ScopeChangeStatus current : currents) {
            for (ScopeChangeTransition transition : ScopeChangeTransition.values()) {
                for (ScopeChangeActor actor : ScopeChangeActor.values()) {
                    String what = current + " " + transition + " " + actor;
                    if (!transition.actors().contains(actor)) {
                        assertError(() -> ScopeChangeStateMachine.target(current, transition, actor),
                                CommonErrorCode.FORBIDDEN);
                        wrongActor++;
                    } else if (transition.from() != current) {
                        assertError(() -> ScopeChangeStateMachine.target(current, transition, actor),
                                ScopeChangeErrorCode.SCOPE_CHANGE_TRANSITION_NOT_ALLOWED);
                        wrongStatus++;
                    } else {
                        assertThat(ScopeChangeStateMachine.target(current, transition, actor)).as(what)
                                .isEqualTo(transition.to());
                        allowed++;
                    }
                }
            }
        }
        // （6 个状态 + 还没有变更单）× 8 条转换 × 3 个触发方 = 168 种。走得通的 10 种：图上的八条边，
        // 其中“开始 → 待复核”“发起人撤回”各有厂家和运营两方
        assertThat(allowed).isEqualTo(10);
        assertThat(wrongActor).isEqualTo(7 * 14);
        assertThat(wrongStatus).isEqualTo(10 * 6);
        assertThat(allowed + wrongActor + wrongStatus).isEqualTo(7 * 8 * 3);
    }

    @Test
    void 不允许的转换_逐条点名() {
        // 待资格审核：不能复核、不能撤回、不能执行，只能等资格审核的结论
        for (ScopeChangeTransition transition : List.of(ScopeChangeTransition.REVIEW_APPROVE,
                ScopeChangeTransition.REVIEW_REJECT, ScopeChangeTransition.WITHDRAW)) {
            assertNotAllowed(ScopeChangeStatus.PENDING_QUALIFICATION, transition, OPS);
        }
        assertNotAllowed(ScopeChangeStatus.PENDING_QUALIFICATION, ScopeChangeTransition.WITHDRAW, MILL);
        assertNotAllowed(ScopeChangeStatus.PENDING_QUALIFICATION, ScopeChangeTransition.EXECUTE, JOB);
        // 待复核：不能跳过复核直接执行；资格审核的结论不能再来一次
        assertNotAllowed(ScopeChangeStatus.PENDING_REVIEW, ScopeChangeTransition.EXECUTE, JOB);
        assertNotAllowed(ScopeChangeStatus.PENDING_REVIEW, ScopeChangeTransition.QUALIFICATION_PASS, OPS);
        assertNotAllowed(ScopeChangeStatus.PENDING_REVIEW, ScopeChangeTransition.QUALIFICATION_REJECT, OPS);
        // 待生效：不能撤回、不能再复核、不能驳回，只等生效日（原型里“撤销待生效的范围变更”SM-02 没有这条边）
        for (ScopeChangeTransition transition : List.of(ScopeChangeTransition.WITHDRAW,
                ScopeChangeTransition.REVIEW_APPROVE, ScopeChangeTransition.REVIEW_REJECT)) {
            assertNotAllowed(ScopeChangeStatus.PENDING_EFFECTIVE, transition, OPS);
        }
        assertNotAllowed(ScopeChangeStatus.PENDING_EFFECTIVE, ScopeChangeTransition.WITHDRAW, MILL);
        // 三个终点：什么都不能再做
        for (ScopeChangeStatus status : List.of(ScopeChangeStatus.EXECUTED, ScopeChangeStatus.REJECTED,
                ScopeChangeStatus.WITHDRAWN)) {
            for (ScopeChangeTransition transition : ScopeChangeTransition.values()) {
                for (ScopeChangeActor actor : transition.actors()) {
                    assertNotAllowed(status, transition, actor);
                }
            }
        }
        // 已经有的变更单不能再“发起”一次；还没有的变更单不能复核、撤回、执行
        assertNotAllowed(ScopeChangeStatus.PENDING_REVIEW, ScopeChangeTransition.INITIATE, OPS);
        assertNotAllowed(ScopeChangeStatus.PENDING_QUALIFICATION, ScopeChangeTransition.APPLY_ADD, MILL);
        assertNotAllowed(null, ScopeChangeTransition.REVIEW_APPROVE, OPS);
        assertNotAllowed(null, ScopeChangeTransition.WITHDRAW, MILL);
        assertNotAllowed(null, ScopeChangeTransition.EXECUTE, JOB);
    }

    @Test
    void 触发的人不对_逐条点名_报没有权限() {
        // 厂家不能自己审资格、不能自己复核、不能执行
        for (ScopeChangeTransition transition : List.of(ScopeChangeTransition.QUALIFICATION_PASS,
                ScopeChangeTransition.QUALIFICATION_REJECT, ScopeChangeTransition.REVIEW_APPROVE,
                ScopeChangeTransition.REVIEW_REJECT, ScopeChangeTransition.EXECUTE)) {
            assertError(() -> ScopeChangeStateMachine.target(transition.from(), transition, MILL),
                    CommonErrorCode.FORBIDDEN);
        }
        // 运营不能替厂家申请增加、不能手工执行
        assertError(() -> ScopeChangeStateMachine.target(null, ScopeChangeTransition.APPLY_ADD, OPS),
                CommonErrorCode.FORBIDDEN);
        assertError(() -> ScopeChangeStateMachine.target(ScopeChangeStatus.PENDING_EFFECTIVE,
                ScopeChangeTransition.EXECUTE, OPS), CommonErrorCode.FORBIDDEN);
        // 调度任务只能执行
        for (ScopeChangeTransition transition : ScopeChangeTransition.values()) {
            if (transition != ScopeChangeTransition.EXECUTE) {
                assertError(() -> ScopeChangeStateMachine.target(transition.from(), transition, JOB),
                        CommonErrorCode.FORBIDDEN);
            }
        }
    }

    private static void assertNotAllowed(ScopeChangeStatus current, ScopeChangeTransition transition,
            ScopeChangeActor actor) {
        assertError(() -> ScopeChangeStateMachine.target(current, transition, actor),
                ScopeChangeErrorCode.SCOPE_CHANGE_TRANSITION_NOT_ALLOWED);
    }

    private static String sm02() {
        String all = RepoFiles.read("docs/prd/04-state-machines.md");
        return all.substring(all.indexOf("## SM-02"), all.indexOf("## SM-03"));
    }
}
