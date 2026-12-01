package com.sdp.common.mq;

import java.util.Map;

/**
 * 要发的一条消息。
 *
 * @param topic      主题
 * @param key        消息的业务键（查消息用），可以没有
 * @param tag        标签，可以没有
 * @param properties 自定义属性，名字和值里不能有控制字符；名字不能和消息队列自己用的属性重名
 * @param body       消息体
 */
public record MqMessage(String topic, String key, String tag, Map<String, String> properties, byte[] body) {

    public MqMessage {
        if (topic == null || topic.isBlank()) {
            throw new IllegalArgumentException("主题不能为空");
        }
        if (body == null || body.length == 0) {
            throw new IllegalArgumentException("消息体不能为空");
        }
        properties = properties == null ? Map.of() : Map.copyOf(properties);
    }

    public static MqMessage of(String topic, String key, byte[] body) {
        return new MqMessage(topic, key, null, Map.of(), body);
    }

    /** 不输出消息体。 */
    @Override
    public String toString() {
        return "MqMessage{topic=" + topic + ", key=" + key + ", tag=" + tag + ", bytes=" + body.length + "}";
    }
}
