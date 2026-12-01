package com.sdp.app.gateway.pipeline;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;

import com.sdp.access.AccessEnv;
import com.sdp.app.gateway.open.OpenCaller;
import com.sdp.common.context.RequestContext;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.mq.MqException;
import com.sdp.common.mq.MqMessage;
import com.sdp.common.mq.MqProducer;
import com.sdp.common.mq.MqSendReceipt;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * 受理后写消息队列的入口：沙箱的进沙箱的主题、正式的进正式的主题；同一家企业进同一个队列；发不出去报 5002。
 * 消息队列用的是内存里的替身；连真的消息队列的是 GatewayOpenApiIT。
 */
class MqIngestPublisherTest {

    private static final OpenCaller PROD = new OpenCaller(9_635_030L, 71L, "hyUnitApp0001", AccessEnv.PROD, "ERP-NC");
    private static final OpenCaller SANDBOX = new OpenCaller(9_635_030L, 72L, "sbxUnitApp001", AccessEnv.SANDBOX,
            "ERP-NC");

    private final List<MqMessage> sent = new ArrayList<>();
    private final List<String> orderKeys = new ArrayList<>();
    private boolean failing;
    private final MqProducer producer = (message, orderKey) -> {
        if (failing) {
            throw new MqException("主题不存在（测试里假装的）");
        }
        sent.add(message);
        orderKeys.add(orderKey);
        return new MqSendReceipt("id", "broker-a", 0, 1);
    };
    private final MqIngestPublisher publisher = new MqIngestPublisher(producer, "T_PROD", "T_SANDBOX");

    @AfterEach
    void clear() {
        RequestContext.clear();
    }

    @Test
    void 正式的应用进正式的主题_沙箱的应用进沙箱的主题_处理方法指定不了() {
        publisher.publish(PROD, "SALES", "B1", "{}".getBytes(StandardCharsets.UTF_8));
        publisher.publish(SANDBOX, "SALES", "B1", "{}".getBytes(StandardCharsets.UTF_8));

        assertThat(sent).extracting(MqMessage::topic).containsExactly("T_PROD", "T_SANDBOX");
        assertThat(sent.get(0).properties()).containsEntry("env", "PROD");
        assertThat(sent.get(1).properties()).containsEntry("env", "SANDBOX");
        assertThat(publisher.topicOf(PROD)).isEqualTo("T_PROD");
        assertThat(publisher.topicOf(SANDBOX)).isEqualTo("T_SANDBOX");
    }

    @Test
    void 消息带着调用方_数据种类_批次号_请求追踪号_同一家企业用同一个保序键() {
        RequestContext.setRequestId("req-0123456789abcdef");

        publisher.publish(PROD, "INVENTORY", "B20261201-01", "{\"a\":1}".getBytes(StandardCharsets.UTF_8));

        MqMessage message = sent.get(0);
        assertThat(message.key()).isEqualTo("B20261201-01");
        assertThat(message.tag()).isEqualTo("INVENTORY");
        assertThat(new String(message.body(), StandardCharsets.UTF_8)).isEqualTo("{\"a\":1}");
        assertThat(message.properties()).containsOnly(
                entry("env", "PROD"),
                entry("enterpriseId", "9635030"),
                entry("appId", "71"),
                entry("sourceSystem", "ERP-NC"),
                entry("dataType", "INVENTORY"),
                entry("requestId", "req-0123456789abcdef"));
        assertThat(orderKeys).containsExactly("9635030");
    }

    @Test
    void 消息队列发不出去_报5002_不把内部原因带给对方() {
        failing = true;

        assertThatThrownBy(() -> publisher.publish(PROD, "SALES", "B1", "{}".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOfSatisfying(BizException.class, e -> {
                    assertThat(e.errorCode()).isEqualTo(CommonErrorCode.SERVICE_UNAVAILABLE);
                    assertThat(e.getMessage()).isEqualTo("服务暂不可用");
                });
    }

    @Test
    void 两个主题必须都配_而且不能是同一个() {
        assertThatThrownBy(() -> new MqIngestPublisher(producer, "T", "T")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MqIngestPublisher(producer, "T", " ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MqIngestPublisher(producer, null, "T"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 数据种类和批次号写得不对_直接报错_不发() {
        for (String bad : new String[] {"sales", "SALES DAILY", "", null, "销售"}) {
            assertThatThrownBy(() -> publisher.publish(PROD, bad, "B1", "{}".getBytes(StandardCharsets.UTF_8)))
                    .as("数据种类 [%s]", bad).isInstanceOf(IllegalArgumentException.class);
        }
        for (String bad : new String[] {"", null, "B 1", "B\n1", "批次", "B".repeat(65)}) {
            assertThatThrownBy(() -> publisher.publish(PROD, "SALES", bad, "{}".getBytes(StandardCharsets.UTF_8)))
                    .as("批次号 [%s]", bad).isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(sent).isEmpty();
    }
}
