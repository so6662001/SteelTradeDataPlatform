package com.sdp.common.mq;

/**
 * 发消息。
 */
public interface MqProducer {

    /**
     * 同步发一条，消息服务收下才返回。
     *
     * @param orderKey 保序用的键：同一个键的消息落在同一个队列里，消费时先发的先到；不要求顺序给 null
     * @throws MqException 连不上、超时、主题不存在、消息服务拒收。连接中途断开时会换一条连接重发一次，
     *                     所以消费的一方要能认出重复的消息
     */
    MqSendReceipt send(MqMessage message, String orderKey);
}
