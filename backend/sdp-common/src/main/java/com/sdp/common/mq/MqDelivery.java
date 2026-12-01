package com.sdp.common.mq;

import java.util.Map;

/**
 * 取到的一条消息。一批处理完要 {@link MqConsumer#commit 提交}，没提交的下次还会取到。
 *
 * @param topic         主题
 * @param messageId     发送方给的消息标识
 * @param key           消息的业务键，可以没有
 * @param tag           标签，可以没有
 * @param properties    全部属性（含消息队列自己用的）
 * @param body          消息体
 * @param brokerName    所在的消息服务节点
 * @param brokerAddress 那个节点的地址，提交时回到同一个节点
 * @param queueId       所在队列
 * @param queueOffset   在队列里的位置
 */
public record MqDelivery(String topic, String messageId, String key, String tag, Map<String, String> properties,
                         byte[] body, String brokerName, String brokerAddress, int queueId, long queueOffset) {

    /** 不输出消息体。 */
    @Override
    public String toString() {
        return "MqDelivery{topic=" + topic + ", messageId=" + messageId + ", key=" + key + ", queueId=" + queueId
                + ", queueOffset=" + queueOffset + "}";
    }
}
