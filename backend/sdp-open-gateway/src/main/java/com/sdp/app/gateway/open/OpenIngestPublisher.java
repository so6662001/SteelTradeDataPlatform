package com.sdp.app.gateway.open;

/**
 * 受理以后把数据写进消息队列的入口，上传类的开放接口都走它。
 *
 * <p>发到哪个主题由调用方的环境决定，处理方法传不了主题名：沙箱的调用只会进沙箱的主题，正式的只会进正式的主题。
 * 同一家企业的消息落在同一个队列里，消费的一方按受理的顺序处理。
 */
public interface OpenIngestPublisher {

    /**
     * 同步发一条，消息队列收下才返回；所以返回以后才能告诉对方“已受理”。
     *
     * @param caller   验签通过后的调用方
     * @param dataType 数据种类，消费的一方按它分派，例如 SALES、INVENTORY；只能是大写字母、数字、下划线
     * @param batchNo  批次号，做消息的业务键
     * @param payload  消息体。价格这类不该进消息队列的字段，调用前就要去掉
     * @throws com.sdp.common.error.BizException 消息队列不可用或拒收时报 5002（服务暂不可用），对方可以重试
     */
    void publish(OpenCaller caller, String dataType, String batchNo, byte[] payload);
}
