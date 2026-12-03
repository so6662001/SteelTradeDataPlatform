package com.sdp.params;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * 状态和转换对着 PRD 04 的 SM-26 原文核对：状态名、转换、由什么触发，一条不多一条不少。
 * PRD 的状态图改了而代码没跟着改，这里会失败。
 */
class ParamTransitionTest {

    private record Edge(String from, String to, String trigger) {
    }

    @Test
    void 七个状态的名字和PRD的状态图一样() throws IOException {
        Map<String, String> states = new LinkedHashMap<>();
        Matcher matcher = Pattern.compile("state \"([^\"]+)\" as (\\w+)").matcher(sm26());
        while (matcher.find()) {
            states.put(matcher.group(2), matcher.group(1));
        }
        assertThat(states.values()).containsExactly("待复核", "待生效", "撤销待复核", "已生效", "已驳回", "已撤回", "已被取代");
        assertThat(Arrays.stream(ParamChangeStatus.values()).map(ParamChangeStatus::label))
                .containsExactlyInAnyOrderElementsOf(states.values());
    }

    @Test
    void 十条转换和PRD的状态图一样_一条不多一条不少() throws IOException {
        String diagram = sm26();
        Map<String, String> alias = new LinkedHashMap<>();
        Matcher state = Pattern.compile("state \"([^\"]+)\" as (\\w+)").matcher(diagram);
        while (state.find()) {
            alias.put(state.group(2), state.group(1));
        }
        List<Edge> inPrd = new ArrayList<>();
        Matcher edge = Pattern.compile("(?m)^\\s*(\\[\\*]|\\w+) --> (\\w+): (.+)$").matcher(diagram);
        while (edge.find()) {
            inPrd.add(new Edge(edge.group(1).equals("[*]") ? null : alias.get(edge.group(1)),
                    alias.get(edge.group(2)), edge.group(3).strip()));
        }
        assertThat(inPrd).hasSize(10);

        List<Edge> inCode = Arrays.stream(ParamTransition.values()).filter(ParamTransition::inSm26)
                .map(transition -> new Edge(transition.from() == null ? null : transition.from().label(),
                        transition.to().label(), transition.trigger()))
                .toList();
        assertThat(inCode).containsExactlyInAnyOrderElementsOf(inPrd);
    }

    @Test
    void 已驳回_已撤回_已被取代是终点_没有从它们出去的转换() throws IOException {
        Matcher end = Pattern.compile("(?m)^\\s*(\\w+) --> \\[\\*]").matcher(sm26());
        List<String> terminal = new ArrayList<>();
        while (end.find()) {
            terminal.add(end.group(1));
        }
        assertThat(terminal).containsExactly("rejected", "withdrawn", "superseded");
        for (ParamTransition transition : ParamTransition.values()) {
            assertThat(transition.from()).as(transition.name()).isNotIn(ParamChangeStatus.REJECTED,
                    ParamChangeStatus.WITHDRAWN, ParamChangeStatus.SUPERSEDED);
        }
    }

    @Test
    void SM26以外只多了两条_不须复核的变更提交后直接待生效_生效前一个人就能撤销() {
        List<ParamTransition> extra = Arrays.stream(ParamTransition.values())
                .filter(transition -> !transition.inSm26()).toList();
        assertThat(extra).containsExactly(ParamTransition.SUBMIT_WITHOUT_REVIEW,
                ParamTransition.CANCEL_WITHOUT_REVIEW);
        assertThat(ParamTransition.SUBMIT_WITHOUT_REVIEW.from()).isNull();
        assertThat(ParamTransition.SUBMIT_WITHOUT_REVIEW.to()).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
        assertThat(ParamTransition.CANCEL_WITHOUT_REVIEW.from()).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
        assertThat(ParamTransition.CANCEL_WITHOUT_REVIEW.to()).isEqualTo(ParamChangeStatus.WITHDRAWN);
    }

    @Test
    void 须复核的变更在生效前撤销_状态图里只有经过撤销待复核这一条路() throws IOException {
        // V1.7：待生效不能直接到已撤回。代码里从待生效直接到已撤回的只有 SM-26 以外、不须复核的那一条
        assertThat(sm26()).doesNotContain("pending --> withdrawn");
        assertThat(Arrays.stream(ParamTransition.values())
                .filter(transition -> transition.from() == ParamChangeStatus.PENDING_EFFECTIVE
                        && transition.to() == ParamChangeStatus.WITHDRAWN))
                .containsExactly(ParamTransition.CANCEL_WITHOUT_REVIEW);
    }

    @Test
    void 在途的状态是待复核_待生效_撤销待复核_后两个到了生效时间都生效() {
        assertThat(Arrays.stream(ParamChangeStatus.values()).filter(ParamChangeStatus::inFlight))
                .containsExactly(ParamChangeStatus.IN_REVIEW, ParamChangeStatus.PENDING_EFFECTIVE,
                        ParamChangeStatus.CANCEL_REVIEW);
        assertThat(Arrays.stream(ParamChangeStatus.values()).filter(ParamChangeStatus::awaitingEffect))
                .containsExactly(ParamChangeStatus.PENDING_EFFECTIVE, ParamChangeStatus.CANCEL_REVIEW);
        assertThat(Arrays.stream(ParamTransition.values())
                .filter(transition -> transition.to() == ParamChangeStatus.EFFECTIVE).map(ParamTransition::from))
                .containsExactly(ParamChangeStatus.PENDING_EFFECTIVE, ParamChangeStatus.CANCEL_REVIEW);
    }

    /** PRD 04 里 SM-26 那一节的状态图。 */
    static String sm26() throws IOException {
        Path dir = Path.of("").toAbsolutePath();
        while (dir != null && !Files.isDirectory(dir.resolve("docs/prd"))) {
            dir = dir.getParent();
        }
        assertThat(dir).as("找不到仓库根目录（含 docs/prd 的目录）").isNotNull();
        String prd = Files.readString(dir.resolve("docs/prd/04-state-machines.md"), StandardCharsets.UTF_8);
        int start = prd.indexOf("## SM-26 需双人复核的参数与规则变更");
        assertThat(start).as("PRD 04 应当有 SM-26").isPositive();
        int from = prd.indexOf("```mermaid", start);
        int to = prd.indexOf("```", from + 10);
        return prd.substring(from, to);
    }
}
