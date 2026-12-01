package com.sdp.app.gateway.it;

import com.sdp.access.AccessSecretVault;
import com.sdp.app.gateway.redis.ItRedis;
import com.sdp.common.crypto.LocalMasterKeyPort;
import com.sdp.common.mq.MqDelivery;
import com.sdp.common.mq.RemotingMqClient;
import com.sdp.testsupport.env.SdpTestEnv;
import com.sdp.testsupport.mq.ItMq;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import org.springframework.test.context.DynamicPropertyRegistry;

/**
 * 一个网关集成测试类用到的外部东西：测试环境的 TiDB（自己那一小段企业的行）、Redis（自己前缀下的键）、
 * RocketMQ（自己的三个 IT_GW_ 开头的主题和消费组，名字后面接着这个测试进程的记号，每次运行都不同）。
 * 开始时建，结束时删干净。
 */
public final class GatewayItStack implements AutoCloseable {

    public static final String SANDBOX_HOST = "sandbox-openapi.localhost";
    public static final String PROD_HOST = "openapi.localhost";

    private final String name;
    private final ItRedis redis;
    private final ItMq mq;
    private final RemotingMqClient mqClient;
    private final GatewayItData data;
    private final String ingestTopic;
    private final String sandboxTopic;
    private final String callLogTopic;

    /**
     * @param name  这个测试类的名字，大写字母和数字，用在主题名和键前缀里
     * @param first 用的企业标识从哪个开始
     * @param last  到哪个为止（含）
     */
    public GatewayItStack(String name, long first, long last) {
        if (!name.matches("[A-Z0-9]+")) {
            throw new IllegalArgumentException("名字只能是大写字母和数字：" + name);
        }
        this.name = name;
        this.ingestTopic = ItMq.topicName("IT_GW_" + name + "_INGEST");
        this.sandboxTopic = ItMq.topicName("IT_GW_" + name + "_INGEST_SBX");
        this.callLogTopic = ItMq.topicName("IT_GW_" + name + "_CALL_LOG");
        this.redis = ItRedis.open(name.toLowerCase(Locale.ROOT));
        this.mq = ItMq.connect();
        for (String topic : List.of(ingestTopic, sandboxTopic, callLogTopic)) {
            mq.createTopic(topic, 4);
        }
        this.mqClient = ItMq.client();
        this.data = new GatewayItData(first, last,
                new AccessSecretVault(new LocalMasterKeyPort(SdpTestEnv.get().localMasterKey())));
    }

    public String ingestTopic() {
        return ingestTopic;
    }

    public String sandboxTopic() {
        return sandboxTopic;
    }

    public String callLogTopic() {
        return callLogTopic;
    }

    public String group(String suffix) {
        return ItMq.groupName("GID_IT_GW_" + name + "_" + suffix);
    }

    public ItRedis redis() {
        return redis;
    }

    public GatewayItData data() {
        return data;
    }

    public RemotingMqClient mqClient() {
        return mqClient;
    }

    /** 把被测的网关指到这些东西上。 */
    public void register(DynamicPropertyRegistry registry) {
        registry.add("sdp.gateway.redis.address", ItRedis::address);
        registry.add("sdp.gateway.redis.password", ItRedis::password);
        registry.add("sdp.gateway.redis.key-prefix", redis::prefix);
        registry.add("sdp.mq.name-server", ItMq::nameServerAddress);
        registry.add("sdp.gateway.ingest.topic", this::ingestTopic);
        registry.add("sdp.gateway.ingest.sandbox-topic", this::sandboxTopic);
        registry.add("sdp.gateway.call-log.topic", this::callLogTopic);
        registry.add("sdp.gateway.sandbox-hosts", () -> SANDBOX_HOST);
    }

    /**
     * 从一个主题里取消息，直到取到 count 条符合条件的，或者等了 waitFor 还不够。取到的都提交，不符合条件的丢掉。
     */
    public List<MqDelivery> take(String topic, String groupSuffix, Predicate<MqDelivery> wanted, int count,
            Duration waitFor) {
        List<MqDelivery> found = new ArrayList<>();
        long deadline = System.nanoTime() + waitFor.toNanos();
        while (found.size() < count && System.nanoTime() < deadline) {
            List<MqDelivery> batch = mqClient.poll(topic, group(groupSuffix), 32, Duration.ofMillis(100));
            batch.stream().filter(wanted).forEach(found::add);
            if (!batch.isEmpty()) {
                mqClient.commit(group(groupSuffix), batch);
            }
        }
        return found;
    }

    @Override
    public void close() {
        try {
            data.close();
        } finally {
            try {
                redis.close();
            } finally {
                try {
                    mqClient.close();
                } finally {
                    for (String topic : List.of(ingestTopic, sandboxTopic, callLogTopic)) {
                        mq.deleteTopic(topic);
                    }
                    for (String group : mq.groups()) {
                        if (group.startsWith("GID_IT_GW_" + name + "_") && group.endsWith("_" + ItMq.runTag())) {
                            mq.deleteGroup(group);
                        }
                    }
                    mq.close();
                }
            }
        }
    }
}
