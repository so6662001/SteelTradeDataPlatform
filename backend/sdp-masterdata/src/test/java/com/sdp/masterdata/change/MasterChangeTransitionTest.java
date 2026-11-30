package com.sdp.masterdata.change;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.BizException;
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
 * 状态和转换对着 PRD 04 的 SM-25 原文核对：状态名、转换、由什么触发，一条不多一条不少。
 * PRD 的状态图改了而代码没跟着改，这里会失败。
 */
class MasterChangeTransitionTest {

    private record Edge(String from, String to, String trigger) {
    }

    @Test
    void 七个状态的名字和PRD的状态图一样() throws IOException {
        Map<String, String> states = states(sm25());
        assertThat(states.values()).containsExactly("草稿", "影响评估", "待复核", "待生效", "已生效", "已驳回", "已撤回");
        assertThat(Arrays.stream(MasterChangeStatus.values()).map(MasterChangeStatus::label))
                .containsExactlyElementsOf(states.values());
    }

    @Test
    void 十二条转换和PRD的状态图一样_一条不多一条不少() throws IOException {
        String diagram = sm25();
        Map<String, String> alias = states(diagram);
        List<Edge> inPrd = new ArrayList<>();
        Matcher edge = Pattern.compile("(?m)^\\s*(\\[\\*]|\\w+) --> (\\[\\*]|\\w+)(?:: (.+))?$").matcher(diagram);
        while (edge.find()) {
            inPrd.add(new Edge(edge.group(1).equals("[*]") ? null : alias.get(edge.group(1)),
                    edge.group(2).equals("[*]") ? null : alias.get(edge.group(2)),
                    edge.group(3) == null ? "" : edge.group(3).strip()));
        }
        assertThat(inPrd).hasSize(12);

        List<Edge> inCode = Arrays.stream(MasterChangeTransition.values())
                .map(transition -> new Edge(transition.from() == null ? null : transition.from().label(),
                        transition.to() == null ? null : transition.to().label(), transition.trigger()))
                .toList();
        assertThat(inCode).containsExactlyInAnyOrderElementsOf(inPrd);
    }

    @Test
    void 状态图以外的转换一条都找不到() {
        int allowed = 0;
        for (MasterChangeStatus from : MasterChangeStatus.values()) {
            for (MasterChangeStatus to : MasterChangeStatus.values()) {
                if (MasterChangeTransition.find(from, to).isPresent()) {
                    allowed++;
                }
            }
        }
        // 十二条里有三条的一头是“无”（建草稿、放弃、已生效以后到此为止），状态到状态的只有九条
        assertThat(allowed).isEqualTo(9);
        assertThat(MasterChangeTransition.find(MasterChangeStatus.DRAFT, MasterChangeStatus.IN_REVIEW)).isEmpty();
        assertThat(MasterChangeTransition.find(MasterChangeStatus.PENDING_EFFECTIVE, MasterChangeStatus.WITHDRAWN))
                .as("SM-25 没有生效前撤销").isEmpty();
        assertThat(MasterChangeTransition.find(MasterChangeStatus.PENDING_EFFECTIVE, MasterChangeStatus.DRAFT))
                .isEmpty();
        assertThat(MasterChangeTransition.find(MasterChangeStatus.EFFECTIVE, MasterChangeStatus.DRAFT)).isEmpty();
        assertThat(MasterChangeTransition.find(MasterChangeStatus.REJECTED, MasterChangeStatus.IN_REVIEW))
                .as("驳回以后要先退回草稿").isEmpty();
    }

    @Test
    void 每条转换只认自己的起点_别的状态一律按状态不对拒绝() {
        for (MasterChangeTransition transition : MasterChangeTransition.values()) {
            if (transition.from() == null) {
                continue;
            }
            transition.require(transition.from());
            for (MasterChangeStatus other : MasterChangeStatus.values()) {
                if (other != transition.from()) {
                    assertThatThrownBy(() -> transition.require(other)).as(transition + " 从 " + other)
                            .isInstanceOfSatisfying(BizException.class, e -> {
                                assertThat(e.errorCode()).isEqualTo(MasterChangeErrorCode.STATUS_INVALID);
                                assertThat(e.getMessage()).contains(other.label());
                            });
                }
            }
        }
    }

    @Test
    void 已生效是终点_只有草稿能改内容() {
        for (MasterChangeTransition transition : MasterChangeTransition.values()) {
            if (transition.from() == MasterChangeStatus.EFFECTIVE) {
                assertThat(transition.to()).isNull();
            }
        }
        assertThat(Arrays.stream(MasterChangeStatus.values()).filter(MasterChangeStatus::editable))
                .containsExactly(MasterChangeStatus.DRAFT);
    }

    private static Map<String, String> states(String diagram) {
        Map<String, String> states = new LinkedHashMap<>();
        Matcher matcher = Pattern.compile("state \"([^\"]+)\" as (\\w+)").matcher(diagram);
        while (matcher.find()) {
            states.put(matcher.group(2), matcher.group(1));
        }
        return states;
    }

    /** PRD 04 里 SM-25 那一节的状态图。 */
    static String sm25() throws IOException {
        Path dir = Path.of("").toAbsolutePath();
        while (dir != null && !Files.isDirectory(dir.resolve("docs/prd"))) {
            dir = dir.getParent();
        }
        assertThat(dir).as("找不到仓库根目录（含 docs/prd 的目录）").isNotNull();
        String prd = Files.readString(dir.resolve("docs/prd/04-state-machines.md"), StandardCharsets.UTF_8);
        int start = prd.indexOf("## SM-25 主数据变更");
        assertThat(start).as("PRD 04 应当有 SM-25").isPositive();
        int from = prd.indexOf("```mermaid", start);
        int to = prd.indexOf("```", from + 10);
        return prd.substring(from, to);
    }
}
