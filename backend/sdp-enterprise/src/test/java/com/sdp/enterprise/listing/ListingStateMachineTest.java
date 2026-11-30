package com.sdp.enterprise.listing;

import static com.sdp.enterprise.EnterpriseTestKit.assertError;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.error.CommonErrorCode;
import com.sdp.enterprise.RepoFiles;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * SM-05 的规则。前两组直接读 PRD 04 的原文来对：四个状态一个不多一个不少，状态图上的边一条不多一条不少；
 * 后面把“状态 × 转换 × 谁触发”的每一种组合都走一遍，图上有的才允许。
 */
class ListingStateMachineTest {

    private static final Map<String, ListingStatus> ALIAS = Map.of("off", ListingStatus.NOT_LISTED, "wait",
            ListingStatus.PENDING, "on", ListingStatus.LISTED, "down", ListingStatus.DELISTED);

    @Test
    void 状态和PRD的状态表一个不多一个不少_叫法相同() {
        Matcher row = Pattern.compile("(?m)^\\| (未上架|待审核|已上架|已下架) \\|").matcher(sm05());
        List<String> labels = new ArrayList<>();
        while (row.find()) {
            labels.add(row.group(1));
        }

        assertThat(labels).hasSize(4);
        assertThat(java.util.Arrays.stream(ListingStatus.values()).map(ListingStatus::label).toList())
                .containsExactlyElementsOf(labels);
        Matcher alias = Pattern.compile("(?m)^\\s*state \"(.+)\" as ([a-z]+)$").matcher(sm05());
        Map<String, String> declared = new LinkedHashMap<>();
        while (alias.find()) {
            declared.put(alias.group(2), alias.group(1));
        }
        assertThat(declared).hasSize(4);
        declared.forEach((name, label) -> assertThat(ALIAS.get(name).label()).isEqualTo(label));
    }

    @Test
    void 转换和PRD状态图上的边一条不多一条不少_说明相同() {
        Matcher edge = Pattern.compile("(?m)^\\s*([a-z]+) --> ([a-z]+): (.+)$").matcher(sm05());
        List<String> edges = new ArrayList<>();
        while (edge.find()) {
            edges.add(ALIAS.get(edge.group(1)) + ">" + ALIAS.get(edge.group(2)) + ":" + edge.group(3).strip());
        }

        assertThat(edges).hasSize(6);
        assertThat(java.util.Arrays.stream(ListingTransition.values())
                .map(transition -> transition.from() + ">" + transition.to() + ":" + transition.label()).toList())
                .containsExactlyInAnyOrderElementsOf(edges);
        assertThat(sm05()).as("图的起点是未上架").contains("[*] --> off");
    }

    @Test
    void 每一种状态_转换_触发方的组合_图上有的才允许_别的都拒绝() {
        int allowed = 0;
        for (ListingStatus status : ListingStatus.values()) {
            for (ListingTransition transition : ListingTransition.values()) {
                for (ListingActor actor : ListingActor.values()) {
                    String what = status + " " + transition + " " + actor;
                    if (!transition.actors().contains(actor)) {
                        assertError(() -> ListingStateMachine.target(status, transition, actor),
                                CommonErrorCode.FORBIDDEN);
                    } else if (transition.from() != status) {
                        assertError(() -> ListingStateMachine.target(status, transition, actor),
                                ListingErrorCode.LISTING_TRANSITION_NOT_ALLOWED);
                    } else {
                        assertThat(ListingStateMachine.target(status, transition, actor)).as(what)
                                .isEqualTo(transition.to());
                        allowed++;
                    }
                }
            }
        }
        // 六条边里“已上架 → 已下架”有三方能触发，别的各一方
        assertThat(allowed).isEqualTo(8);
    }

    @Test
    void 谁能触发哪条转换() {
        assertThat(ListingTransition.APPLY.actors()).containsExactly(ListingActor.ENTERPRISE);
        assertThat(ListingTransition.REAPPLY.actors()).containsExactly(ListingActor.ENTERPRISE);
        assertThat(ListingTransition.CHANGE.actors()).containsExactly(ListingActor.ENTERPRISE);
        assertThat(ListingTransition.APPROVE.actors()).containsExactly(ListingActor.OPERATOR);
        assertThat(ListingTransition.REJECT.actors()).containsExactly(ListingActor.OPERATOR);
        assertThat(ListingTransition.DELIST.actors()).containsExactlyInAnyOrder(ListingActor.ENTERPRISE,
                ListingActor.OPERATOR, ListingActor.SYSTEM);
    }

    @Test
    void 图上没有的几种走法都不允许() {
        // 待审核期间企业不能改、不能下架
        assertError(() -> ListingStateMachine.target(ListingStatus.PENDING, ListingTransition.CHANGE,
                ListingActor.ENTERPRISE), ListingErrorCode.LISTING_TRANSITION_NOT_ALLOWED);
        assertError(() -> ListingStateMachine.target(ListingStatus.PENDING, ListingTransition.DELIST,
                ListingActor.ENTERPRISE), ListingErrorCode.LISTING_TRANSITION_NOT_ALLOWED);
        // 未上架、已下架的不能直接审核通过
        assertError(() -> ListingStateMachine.target(ListingStatus.NOT_LISTED, ListingTransition.APPROVE,
                ListingActor.OPERATOR), ListingErrorCode.LISTING_TRANSITION_NOT_ALLOWED);
        assertError(() -> ListingStateMachine.target(ListingStatus.DELISTED, ListingTransition.APPROVE,
                ListingActor.OPERATOR), ListingErrorCode.LISTING_TRANSITION_NOT_ALLOWED);
        // 已下架的不能再下架一次
        assertError(() -> ListingStateMachine.target(ListingStatus.DELISTED, ListingTransition.DELIST,
                ListingActor.SYSTEM), ListingErrorCode.LISTING_TRANSITION_NOT_ALLOWED);
        // 运营不能替企业申请、替企业改
        assertError(() -> ListingStateMachine.target(ListingStatus.NOT_LISTED, ListingTransition.APPLY,
                ListingActor.OPERATOR), CommonErrorCode.FORBIDDEN);
        assertError(() -> ListingStateMachine.target(ListingStatus.LISTED, ListingTransition.CHANGE,
                ListingActor.OPERATOR), CommonErrorCode.FORBIDDEN);
        // 企业不能自己审核
        assertError(() -> ListingStateMachine.target(ListingStatus.PENDING, ListingTransition.APPROVE,
                ListingActor.ENTERPRISE), CommonErrorCode.FORBIDDEN);
    }

    @Test
    void 申请上架时走哪条转换_未上架是第一次申请_已下架是重新申请_待审核和已上架不能申请() {
        assertThat(ListingStateMachine.applicationFrom(ListingStatus.NOT_LISTED)).isEqualTo(ListingTransition.APPLY);
        assertThat(ListingStateMachine.applicationFrom(ListingStatus.DELISTED)).isEqualTo(ListingTransition.REAPPLY);
        assertError(() -> ListingStateMachine.applicationFrom(ListingStatus.PENDING),
                ListingErrorCode.LISTING_TRANSITION_NOT_ALLOWED);
        assertError(() -> ListingStateMachine.applicationFrom(ListingStatus.LISTED),
                ListingErrorCode.LISTING_TRANSITION_NOT_ALLOWED);
    }

    @Test
    void 审核的两个结论各对应一条从待审核出发的转换() {
        assertThat(ReviewConclusion.APPROVE.transition()).isEqualTo(ListingTransition.APPROVE);
        assertThat(ReviewConclusion.REJECT.transition()).isEqualTo(ListingTransition.REJECT);
        assertThat(ReviewConclusion.APPROVE.label()).isEqualTo("通过");
        assertThat(ReviewConclusion.REJECT.label()).isEqualTo("驳回");
    }

    @Test
    void 下架的三种原因各是谁触发的() {
        assertThat(DelistReason.ENTERPRISE.actor()).isEqualTo(ListingActor.ENTERPRISE);
        assertThat(DelistReason.OPERATOR.actor()).isEqualTo(ListingActor.OPERATOR);
        assertThat(DelistReason.EXIT.actor()).isEqualTo(ListingActor.SYSTEM);
    }

    private static String sm05() {
        String prd = RepoFiles.read("docs/prd/04-state-machines.md");
        int from = prd.indexOf("## SM-05 ");
        int to = prd.indexOf("\n## ", from + 1);
        assertThat(from).isGreaterThan(0);
        assertThat(to).isGreaterThan(from);
        return prd.substring(from, to);
    }
}
