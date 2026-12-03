package com.sdp.access.price;

import com.sdp.common.mq.MqMessage;
import com.sdp.common.mq.MqProducer;
import java.util.Map;

/**
 * 清除请求写消息队列。消息的键是请求的标识（执行方按它认重复），标签是 {@value #TAG}，
 * 同一家企业的请求进同一个队列（先提交的先到）。
 */
public final class MqPricePurgePublisher implements PricePurgePublisher {

    public static final String TAG = "PRICE_PURGE";
    public static final String PROPERTY_ENTERPRISE_ID = "enterpriseId";

    private final MqProducer producer;
    private final String topic;

    public MqPricePurgePublisher(MqProducer producer, String topic) {
        if (topic == null || topic.isBlank()) {
            throw new IllegalArgumentException("清除请求的主题要配");
        }
        this.producer = producer;
        this.topic = topic;
    }

    @Override
    public boolean publish(PricePurgeMessage message) {
        String enterprise = String.valueOf(message.enterpriseId());
        producer.send(new MqMessage(topic, String.valueOf(message.requestId()), TAG,
                Map.of(PROPERTY_ENTERPRISE_ID, enterprise), message.encode()), enterprise);
        return true;
    }
}
