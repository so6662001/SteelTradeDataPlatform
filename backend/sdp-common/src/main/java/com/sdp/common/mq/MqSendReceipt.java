package com.sdp.common.mq;

/**
 * 消息服务收下一条消息后的回执。
 *
 * @param messageId   消息服务给的消息标识
 * @param brokerName  收下它的消息服务节点
 * @param queueId     落在哪个队列
 * @param queueOffset 在队列里的位置
 */
public record MqSendReceipt(String messageId, String brokerName, int queueId, long queueOffset) {
}
