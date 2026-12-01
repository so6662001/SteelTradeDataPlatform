package com.sdp.common.mq;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.mq.ItMq;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * 消息队列收发的最小实现，连测试环境里真的 RocketMQ 跑：发得出去、取得回来、提交了不再取到、没提交的下次还取到、
 * 同一个保序键落在同一个队列并且按顺序取到、大消息压缩后原样取回、同一个消费组两个实例不会各取一遍、
 * 主题不存在和连不上时报错而不是悄悄丢。
 *
 * <p>主题是 IT_GW_MQ_ 开头的，消费组是 GID_IT_GW_MQ_ 开头的，后面都接着这个测试进程的记号
 * （{@link ItMq#topicName}），每次运行的名字不同，跑完都删掉。名字不能写死：消息服务异常重启以后会把删掉的主题里的
 * 旧消息恢复出来，建同名主题就会取到前几次运行发的消息。
 */
@SdpIntegrationTest
class RemotingMqClientIT {

    private static final String TOPIC = ItMq.topicName("IT_GW_MQ_BASIC");
    private static final String ORDER_TOPIC = ItMq.topicName("IT_GW_MQ_ORDER");
    private static final String SHARED_TOPIC = ItMq.topicName("IT_GW_MQ_SHARED");
    private static final String GROUP = ItMq.groupName("GID_IT_GW_MQ_A");
    private static final String OTHER_GROUP = ItMq.groupName("GID_IT_GW_MQ_B");
    private static final String ORDER_GROUP = ItMq.groupName("GID_IT_GW_MQ_ORDER");
    private static final String BIG_GROUP = ItMq.groupName("GID_IT_GW_MQ_BIG");
    private static final String SHARED_GROUP = ItMq.groupName("GID_IT_GW_MQ_SHARED");
    private static final Duration IDLE = Duration.ofMillis(200);

    private static ItMq mq;
    private static RemotingMqClient client;

    @BeforeAll
    static void prepare() {
        mq = ItMq.connect();
        mq.createTopic(TOPIC, 4);
        mq.createTopic(ORDER_TOPIC, 4);
        mq.createTopic(SHARED_TOPIC, 2);
        client = ItMq.client();
    }

    @AfterAll
    static void tearDown() {
        if (client != null) {
            client.close();
        }
        if (mq != null) {
            cleanup();
            mq.close();
        }
    }

    private static void cleanup() {
        for (String topic : List.of(TOPIC, ORDER_TOPIC, SHARED_TOPIC)) {
            mq.deleteTopic(topic);
        }
        for (String group : List.of(GROUP, OTHER_GROUP, ORDER_GROUP, BIG_GROUP, SHARED_GROUP)) {
            mq.deleteGroup(group);
        }
    }

    /** 一批批地取并提交，直到取到键是 key 的那一条；它所在的那一批不提交，原样返回。 */
    private static List<MqDelivery> batchWithKey(RemotingMqClient consumer, String topic, String group, String key) {
        long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        while (System.nanoTime() < deadline) {
            List<MqDelivery> batch = consumer.poll(topic, group, 32, IDLE);
            if (batch.stream().anyMatch(delivery -> key.equals(delivery.key()))) {
                return batch;
            }
            consumer.commit(group, batch);
        }
        throw new AssertionError("20 秒里没有取到键是 " + key + " 的消息");
    }

    private static MqDelivery only(List<MqDelivery> batch, String key) {
        List<MqDelivery> matched = batch.stream().filter(delivery -> key.equals(delivery.key())).toList();
        assertThat(matched).hasSize(1);
        return matched.get(0);
    }

    private static List<MqDelivery> drain(RemotingMqClient consumer, String topic, String group) {
        List<MqDelivery> all = new ArrayList<>();
        int idleRounds = 0;
        while (idleRounds < 3) {
            List<MqDelivery> batch = consumer.poll(topic, group, 32, IDLE);
            if (batch.isEmpty()) {
                idleRounds++;
            } else {
                idleRounds = 0;
                all.addAll(batch);
                consumer.commit(group, batch);
                assertThat(all.size()).as("提交以后还在反复取到同样的消息").isLessThan(5000);
            }
        }
        return all;
    }

    @Test
    void 发出去的消息取得回来_键_标签_属性_消息体都原样_提交后不再取到() {
        MqSendReceipt receipt = client.send(new MqMessage(TOPIC, "batch-001", "SALES",
                Map.of("env", "SANDBOX", "enterpriseId", "9635001"), "{\"你好\":\"世界\"}".getBytes(StandardCharsets.UTF_8)),
                "9635001");
        assertThat(receipt.messageId()).isNotBlank();
        assertThat(receipt.queueOffset()).isGreaterThanOrEqualTo(0);

        List<MqDelivery> batch = batchWithKey(client, TOPIC, GROUP, "batch-001");
        MqDelivery delivery = only(batch, "batch-001");
        assertThat(delivery.tag()).isEqualTo("SALES");
        assertThat(delivery.properties()).containsEntry("env", "SANDBOX").containsEntry("enterpriseId", "9635001");
        assertThat(new String(delivery.body(), StandardCharsets.UTF_8)).isEqualTo("{\"你好\":\"世界\"}");
        assertThat(delivery.queueId()).isEqualTo(receipt.queueId());
        assertThat(delivery.queueOffset()).isEqualTo(receipt.queueOffset());
        assertThat(delivery.messageId()).isNotBlank();
        client.commit(GROUP, batch);

        assertThat(drain(client, TOPIC, GROUP).stream().filter(again -> "batch-001".equals(again.key()))).isEmpty();
    }

    @Test
    void 没提交的消息下次还取到_提交以后不再来_别的消费组各取各的() {
        String key = "k-redeliver";
        client.send(MqMessage.of(TOPIC, key, "redeliver".getBytes(StandardCharsets.UTF_8)), null);

        List<MqDelivery> first = batchWithKey(client, TOPIC, OTHER_GROUP, key);
        // 不提交，再取一次还是它
        List<MqDelivery> again = batchWithKey(client, TOPIC, OTHER_GROUP, key);
        assertThat(only(again, key).queueOffset()).isEqualTo(only(first, key).queueOffset());
        assertThat(new String(only(again, key).body(), StandardCharsets.UTF_8)).isEqualTo("redeliver");
        client.commit(OTHER_GROUP, again);
        assertThat(drain(client, TOPIC, OTHER_GROUP).stream().filter(delivery -> key.equals(delivery.key())))
                .as("提交以后不应当再取到").isEmpty();

        // 另一个消费组有自己的位置，照样取得到
        List<MqDelivery> other = batchWithKey(client, TOPIC, GROUP, key);
        client.commit(GROUP, other);
    }

    @Test
    void 同一个保序键的消息落在同一个队列里_按发出的顺序取到_不同的键会分到不同的队列() {
        Set<Integer> queuesOfOneKey = new HashSet<>();
        Set<Integer> queuesOfAllKeys = new HashSet<>();
        for (int i = 0; i < 40; i++) {
            MqSendReceipt receipt = client.send(MqMessage.of(ORDER_TOPIC, "o-" + i,
                    ("order-" + i).getBytes(StandardCharsets.UTF_8)), "9635002");
            queuesOfOneKey.add(receipt.queueId());
        }
        for (int i = 0; i < 40; i++) {
            queuesOfAllKeys.add(client.send(MqMessage.of(ORDER_TOPIC, "x-" + i,
                    "x".getBytes(StandardCharsets.UTF_8)), String.valueOf(9_635_100 + i)).queueId());
        }
        assertThat(queuesOfOneKey).hasSize(1);
        assertThat(queuesOfAllKeys.size()).isGreaterThan(1);

        List<String> ordered = drain(client, ORDER_TOPIC, ORDER_GROUP).stream()
                .map(delivery -> new String(delivery.body(), StandardCharsets.UTF_8))
                .filter(text -> text.startsWith("order-")).toList();
        List<String> expected = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            expected.add("order-" + i);
        }
        assertThat(ordered).containsExactlyElementsOf(expected);
    }

    @Test
    void 几兆的消息体压缩后发出去_取回来和原来一个字节不差() {
        StringBuilder text = new StringBuilder();
        for (int i = 0; text.length() < 4_800_000; i++) {
            text.append("{\"line\":").append(i).append(",\"品名\":\"螺纹钢\",\"qty\":").append(i % 97).append("},");
        }
        byte[] body = text.toString().getBytes(StandardCharsets.UTF_8);
        assertThat(body.length).isGreaterThan(5 * 1000 * 1000);
        client.send(MqMessage.of(TOPIC, "big", body), "big");
        List<MqDelivery> batch = batchWithKey(client, TOPIC, BIG_GROUP, "big");
        assertThat(only(batch, "big").body()).isEqualTo(body);
        client.commit(BIG_GROUP, batch);
    }

    @Test
    void 同一个消费组两个实例_队列只归先占到的那个_它关了另一个接手_消息不会被取两遍() {
        for (int i = 0; i < 10; i++) {
            client.send(MqMessage.of(SHARED_TOPIC, "s-" + i, ("s" + i).getBytes(StandardCharsets.UTF_8)),
                    String.valueOf(i));
        }
        RemotingMqClient first = ItMq.client();
        RemotingMqClient second = ItMq.client();
        try {
            List<MqDelivery> firstBatch = first.poll(SHARED_TOPIC, SHARED_GROUP, 4, IDLE);
            assertThat(firstBatch).isNotEmpty();
            // 第一个实例占着两个队列，第二个什么也取不到
            for (int i = 0; i < 3; i++) {
                assertThat(second.poll(SHARED_TOPIC, SHARED_GROUP, 32, IDLE)).isEmpty();
            }
            first.commit(SHARED_GROUP, firstBatch);
            first.close();

            // 第一个关了（放掉了锁），新起的实例从提交的位置接着取，前面提交过的不会再来
            RemotingMqClient third = ItMq.client();
            try {
                List<String> rest = drain(third, SHARED_TOPIC, SHARED_GROUP).stream().map(MqDelivery::key).toList();
                List<String> seen = new ArrayList<>(firstBatch.stream().map(MqDelivery::key).toList());
                seen.addAll(rest);
                assertThat(seen).hasSize(10).doesNotHaveDuplicates();
            } finally {
                third.close();
            }
        } finally {
            first.close();
            second.close();
        }
    }

    @Test
    void 主题不存在时发送和取消息都报错_不会悄悄丢() {
        assertThatThrownBy(() -> client.send(MqMessage.of("IT_GW_MQ_NO_SUCH_TOPIC", "k", new byte[] {1}), null))
                .isInstanceOf(MqException.class).hasMessageContaining("不存在");
        assertThatThrownBy(() -> client.poll("IT_GW_MQ_NO_SUCH_TOPIC", GROUP, 1, IDLE))
                .isInstanceOf(MqException.class).hasMessageContaining("不存在");
    }

    @Test
    void 名称服务连不上时很快报错() {
        try (RemotingMqClient broken = new RemotingMqClient("127.0.0.1:1", "GID_IT_GW_MQ_P", Duration.ofMillis(500),
                Duration.ofMillis(500), 2)) {
            long start = System.nanoTime();
            assertThatThrownBy(() -> broken.send(MqMessage.of(TOPIC, "k", new byte[] {1}), null))
                    .isInstanceOf(MqException.class).hasMessageContaining("连不上");
            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(3));
        }
    }

    @Test
    void 属性名和消息队列自己用的重名_或者带控制字符_不让发() {
        assertThatThrownBy(() -> client.send(new MqMessage(TOPIC, "k", null, Map.of("KEYS", "x"), new byte[] {1}),
                null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.send(new MqMessage(TOPIC, "k", null, Map.of("a", "b\u0002c"), new byte[] {1}),
                null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 测试辅助只让动测试自己的主题和消费组() {
        assertThatThrownBy(() -> mq.createTopic("SDP_INGEST", 4)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> mq.deleteTopic("broker-a")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> mq.deleteGroup("CID_ONSAPI_PULL")).isInstanceOf(IllegalArgumentException.class);
    }
}
