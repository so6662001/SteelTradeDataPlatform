package com.sdp.common.mq;

import java.time.Duration;
import java.util.List;

/**
 * 按消费组取消息。
 *
 * <p>做法：消费的实例先在消息服务上给主题的队列加锁（同一个消费组里一个队列同一时刻只归一个实例），
 * 从消费组在消息服务上记的位置接着取，处理完把位置往前提交。所以：
 * <ul>
 *   <li>一批里同一个队列的消息按发出的顺序排；</li>
 *   <li>没提交就再取，取到的还是这一批（至少投一次，处理要能认出重复的消息）；</li>
 *   <li>同一个消费组起几个实例是安全的：队列被先加上锁的实例占着，别的实例取不到消息，
 *       占着的实例停了或者一分钟没续锁，别的实例接手。它不在实例之间平分队列。</li>
 * </ul>
 *
 * <p>为什么不用 RocketMQ 5 的弹出式消费：测试环境的消息服务只给了 128 MB 堆外内存，弹出式消费每取一次都要在
 * 消息服务里写一条记录，处理请求的线程各占 4 MB 多的缓冲，线程一多堆外内存就用完，之后取消息的请求得不到应答
 * （2026-12-01 实测）。拉取加提交位置不在消息服务里写消息，没有这个问题。
 */
public interface MqConsumer {

    /**
     * 取一批。这个实例占着的队列里都没有新消息，或者一个队列都没占到时，等 idleWait 这么久再返回空列表。
     *
     * @param maxMessages 最多取几条（1 到 32）
     * @throws MqException 连不上、主题不存在等
     */
    List<MqDelivery> poll(String topic, String group, int maxMessages, Duration idleWait);

    /** 这一批处理完了，把消费组的位置提交到它后面。要传 {@link #poll} 返回的那一批。 */
    void commit(String group, List<MqDelivery> batch);
}
