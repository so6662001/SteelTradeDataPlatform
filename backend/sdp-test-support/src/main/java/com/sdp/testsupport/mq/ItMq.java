package com.sdp.testsupport.mq;

import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.sdp.common.mq.RemotingChannel;
import com.sdp.common.mq.RemotingMqClient;
import com.sdp.common.mq.RemotingReply;
import com.sdp.testsupport.env.SdpTestEnv;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 集成测试用的消息队列辅助：连测试环境里真的 RocketMQ，建、删测试自己的主题和消费组。
 *
 * <p>测试自己的主题名一律以 IT_ 开头，消费组以 GID_IT_ 开头，用完删掉；别的主题、消费组这里不让动。
 * 测试环境的消息服务不允许发送时自动建主题，所以要先建。
 */
public final class ItMq implements AutoCloseable {

    public static final String TOPIC_PREFIX = "IT_";
    public static final String GROUP_PREFIX = "GID_IT_";

    private static final int UPDATE_AND_CREATE_TOPIC = 17;
    private static final int GET_ALL_TOPIC_CONFIG = 21;
    private static final int GET_ROUTE_BY_TOPIC = 105;
    private static final int GET_BROKER_CLUSTER_INFO = 106;
    private static final int GET_ALL_SUBSCRIPTION_GROUP = 201;
    private static final int DELETE_SUBSCRIPTION_GROUP = 207;
    private static final int DELETE_TOPIC_IN_BROKER = 215;
    private static final int DELETE_TOPIC_IN_NAMESRV = 216;
    private static final int TIMEOUT_MILLIS = 5000;
    private static final String RETRY_PREFIX = "%RETRY%";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final ObjectMapper LENIENT_JSON = JsonMapper.builder()
            .enable(JsonReadFeature.ALLOW_UNQUOTED_FIELD_NAMES).build();

    private final String nameServer;
    private final RemotingChannel nameServerChannel;
    private final RemotingChannel brokerChannel;

    private ItMq(String nameServer) throws IOException {
        this.nameServer = nameServer;
        this.nameServerChannel = RemotingChannel.connect(nameServer, TIMEOUT_MILLIS);
        RemotingReply cluster = nameServerChannel.call(GET_BROKER_CLUSTER_INFO, null, null, TIMEOUT_MILLIS);
        // 名称服务的这个应答是 fastjson 写的，节点编号这样的数字键不带引号
        JsonNode brokers = LENIENT_JSON.readTree(cluster.body()).path("brokerAddrTable");
        if (!cluster.ok() || brokers.size() != 1) {
            throw new IllegalStateException("测试环境应当正好有一个消息服务节点，名称服务里登记了 " + brokers.size()
                    + " 个。先运行 deploy/env.sh up");
        }
        String address = brokers.elements().next().path("brokerAddrs").path("0").asText();
        this.brokerChannel = RemotingChannel.connect(address, TIMEOUT_MILLIS);
    }

    /** 连测试环境的消息队列。没起来时抛异常，测试失败，不跳过。 */
    public static ItMq connect() {
        try {
            return new ItMq(nameServerAddress());
        } catch (IOException e) {
            throw new IllegalStateException("连不上测试环境的 RocketMQ。先运行 deploy/env.sh up", e);
        }
    }

    /** 测试环境名称服务的地址。 */
    public static String nameServerAddress() {
        SdpTestEnv env = SdpTestEnv.get();
        return env.host() + ":" + env.value("ROCKETMQ_NAMESRV_PORT");
    }

    /** 连测试环境的收发客户端。用完要关。 */
    public static RemotingMqClient client() {
        return new RemotingMqClient(nameServerAddress(), GROUP_PREFIX + "PRODUCER", Duration.ofSeconds(3),
                Duration.ofSeconds(5), 8);
    }

    /** 建一个测试用的主题，等名称服务里看得到再返回。 */
    public synchronized void createTopic(String topic, int queues) {
        requireItTopic(topic);
        Map<String, String> header = new LinkedHashMap<>();
        header.put("topic", topic);
        header.put("defaultTopic", "TBW102");
        header.put("readQueueNums", String.valueOf(queues));
        header.put("writeQueueNums", String.valueOf(queues));
        header.put("perm", "6");
        header.put("topicFilterType", "SINGLE_TAG");
        header.put("topicSysFlag", "0");
        header.put("order", "false");
        call(brokerChannel, UPDATE_AND_CREATE_TOPIC, header, "建主题 " + topic);
        for (int i = 0; i < 50; i++) {
            if (reply(nameServerChannel, GET_ROUTE_BY_TOPIC, Map.of("topic", topic)).ok()) {
                return;
            }
            sleep(100);
        }
        throw new IllegalStateException("主题 " + topic + " 建了以后名称服务里一直看不到");
    }

    /** 删掉一个测试用的主题，连同各消费组在它上面的重试主题。 */
    public synchronized void deleteTopic(String topic) {
        requireItTopic(topic);
        for (String existing : topics()) {
            if (existing.equals(topic) || existing.startsWith(RETRY_PREFIX) && existing.endsWith("_" + topic)) {
                reply(brokerChannel, DELETE_TOPIC_IN_BROKER, Map.of("topic", existing));
                reply(nameServerChannel, DELETE_TOPIC_IN_NAMESRV, Map.of("topic", existing));
            }
        }
    }

    /** 删掉一个测试用的消费组。 */
    public synchronized void deleteGroup(String group) {
        if (!group.startsWith(GROUP_PREFIX)) {
            throw new IllegalArgumentException("测试只能动 " + GROUP_PREFIX + " 开头的消费组，不能动 " + group);
        }
        Map<String, String> header = new LinkedHashMap<>();
        header.put("groupName", group);
        header.put("cleanOffset", "true");
        reply(brokerChannel, DELETE_SUBSCRIPTION_GROUP, header);
    }

    /** 消息服务上现有的全部主题名。 */
    public synchronized List<String> topics() {
        return names(GET_ALL_TOPIC_CONFIG, "topicConfigTable");
    }

    /** 消息服务上现有的全部消费组名。 */
    public synchronized List<String> groups() {
        return names(GET_ALL_SUBSCRIPTION_GROUP, "subscriptionGroupTable");
    }

    public String nameServer() {
        return nameServer;
    }

    @Override
    public void close() {
        nameServerChannel.close();
        brokerChannel.close();
    }

    private List<String> names(int code, String table) {
        RemotingReply reply = call(brokerChannel, code, null, "列出 " + table);
        try {
            JsonNode node = JSON.readTree(reply.body()).path(table);
            List<String> names = new ArrayList<>();
            node.fieldNames().forEachRemaining(names::add);
            return names;
        } catch (IOException e) {
            throw new IllegalStateException("消息服务返回的 " + table + " 读不懂", e);
        }
    }

    private static RemotingReply call(RemotingChannel channel, int code, Map<String, String> header, String what) {
        RemotingReply reply = reply(channel, code, header);
        if (!reply.ok()) {
            throw new IllegalStateException(what + " 被拒：" + reply.code() + " " + reply.remark());
        }
        return reply;
    }

    private static RemotingReply reply(RemotingChannel channel, int code, Map<String, String> header) {
        try {
            return channel.call(code, header, null, TIMEOUT_MILLIS);
        } catch (IOException e) {
            throw new IllegalStateException("和测试环境的 RocketMQ 通信出错", e);
        }
    }

    private static void requireItTopic(String topic) {
        if (topic == null || !topic.matches("IT_[A-Z0-9_]+")) {
            throw new IllegalArgumentException("测试只能动 " + TOPIC_PREFIX + " 开头的主题，不能动 " + topic);
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
