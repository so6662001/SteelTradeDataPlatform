package com.sdp.access.price;

/**
 * 把清除请求的消息交给数据处理服务的出口。
 *
 * <p>正式的实现是 {@link MqPricePurgePublisher}（写消息队列）。应用没有配清除请求的主题时用 {@link #NOT_CONNECTED}：
 * 消息交不出去，请求停在“已登记”，等接上以后由 {@link PricePurgeDispatcher#redispatch} 补发。
 */
@FunctionalInterface
public interface PricePurgePublisher {

    /** 没有接上：什么都不发，返回 false。 */
    PricePurgePublisher NOT_CONNECTED = message -> false;

    /**
     * @return 交出去了没有。false 是没有出口；发的时候出错抛异常
     */
    boolean publish(PricePurgeMessage message);
}
