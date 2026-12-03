package com.sdp.params;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.params.event.ParamChangeEvent;
import com.sdp.common.params.event.ParamChangeEventType;
import com.sdp.testsupport.env.SdpTestEnv;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 领域事件：和 PRD 08 第 8 节的通知事件对得上；接收方出错不影响变更。 */
class ParamEventTest {

    private static String section8() throws IOException {
        String prd = Files.readString(SdpTestEnv.get().repoRoot().resolve("docs/prd/08-business-rules.md"),
                StandardCharsets.UTF_8);
        int from = prd.indexOf("\n## 8. 通知事件");
        int to = prd.indexOf("\n## 9. ", from);
        assertThat(from).isPositive();
        assertThat(to).isGreaterThan(from);
        return prd.substring(from, to);
    }

    @Test
    void 写着对应通知事件的几种_PRD08第8节里确实有这一行_收件人也对得上() throws IOException {
        String section = section8();
        String toPlatform = section.substring(section.indexOf("### 8.3 给平台人员"));
        String toDownstream = section.substring(section.indexOf("### 8.2 给下游企业"),
                section.indexOf("### 8.3 给平台人员"));

        assertThat(ParamChangeEventType.SUBMITTED.notification()).isEqualTo("8.3 参数变更待复核（给安全审计员）");
        // 撤销申请没有另外的通知事件，沿用“参数变更待复核”这一行，内容里写明是撤销申请
        assertThat(ParamChangeEventType.CANCEL_REQUESTED.notification())
                .isEqualTo("8.3 参数变更待复核（给安全审计员，内容写明是撤销申请）");
        assertThat(toPlatform.lines().filter(line -> line.contains("参数变更待复核")).toList())
                .hasSize(1).allSatisfy(line -> assertThat(line).contains("安全审计员"));

        assertThat(ParamChangeEventType.ANNOUNCED.notification())
                .isEqualTo("8.2 披露参数将调整（给全部下游的企业管理员，到发出日才发）");
        assertThat(toDownstream.lines().filter(line -> line.contains("披露参数将调整")).toList())
                .hasSize(1).allSatisfy(line -> assertThat(line).contains("生效前公告").contains("全部下游的企业管理员"));

        assertThat(ParamChangeEventType.ACTIVATED.notification())
                .isEqualTo("8.2 披露参数已调整（未提前公告）（只有关闭了提前公告的才通知）");
        assertThat(toDownstream.lines().filter(line -> line.contains("披露参数已调整（未提前公告）")).toList())
                .hasSize(1).allSatisfy(line -> assertThat(line).contains("生效时").contains("全部下游的企业管理员"));

        assertThat(ParamChangeEventType.CANCELLED.notification())
                .isEqualTo("8.2 披露参数调整公告作废（只有已经发过公告的才通知）");
        assertThat(toDownstream.lines().filter(line -> line.contains("披露参数调整公告作废")).toList())
                .hasSize(1).allSatisfy(line -> assertThat(line).contains("已发过公告").contains("生效前撤销")
                        .contains("全部下游的企业管理员"));
    }

    @Test
    void 没写对应通知事件的几种_PRD08第8节里确实没有() throws IOException {
        String section = section8();
        List<ParamChangeEventType> without = new ArrayList<>();
        for (ParamChangeEventType type : ParamChangeEventType.values()) {
            assertThat(type.label()).isNotBlank();
            if (type.notification() == null) {
                without.add(type);
            }
        }
        assertThat(without).containsExactly(ParamChangeEventType.APPROVED, ParamChangeEventType.REJECTED,
                ParamChangeEventType.WITHDRAWN, ParamChangeEventType.CANCEL_REJECTED);
        // 第 8 节的各张表里提到参数的只有上面那四行（“范围变更已复核、已生效”说的是可见品类范围，不是参数）
        assertThat(section.lines().filter(line -> line.startsWith("|")).filter(line -> line.contains("参数"))
                .toList()).hasSize(4);
    }

    @Test
    void 事件里不带变更的内容和原因_接收方出错不影响变更() {
        List<Object> received = new ArrayList<>();
        ParamTestKit kit = new ParamTestKit().withBackfillBatchHeadroom();
        long id = kit.as(ParamTestKit.AUDITOR, () -> kit.service.submit(
                kit.platform("disclosure.k", "6", kit.now().plusDays(2), 0))).change().changeId();
        ParamChange change = kit.changes.find(id).orElseThrow();

        new ParamEventPublisher(received::add).publish(ParamChangeEventType.SUBMITTED, change,
                ParamTestKit.AUDITOR.userId(), kit.now());
        assertThat(received).hasSize(1);
        ParamChangeEvent event = (ParamChangeEvent) received.get(0);
        assertThat(event.changeId()).isEqualTo(id);
        assertThat(event.changeNo()).isEqualTo(change.changeNo());
        assertThat(event.objectKey()).isEqualTo("disclosure.k");
        assertThat(event.submitterId()).isEqualTo(ParamTestKit.AUDITOR.userId());
        assertThat(event.effectiveAt()).isEqualTo(change.effectiveAt());
        assertThat(event.toString()).doesNotContain(change.reason());

        // 接收方抛异常：不往外抛
        new ParamEventPublisher(event2 -> {
            throw new IllegalStateException("通知组件出错");
        }).publish(ParamChangeEventType.REJECTED, change, ParamTestKit.SUPER.userId(), kit.now());
    }
}
