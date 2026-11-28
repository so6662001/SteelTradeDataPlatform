package com.sdp.common.id;

/**
 * 给每个运行中的实例分配一个互不相同的机器号。
 *
 * <p>正式的实现是在业务库里租机器号（com.sdp.common.id.persistence.biz）：同一时刻一个机器号只属于一个实例，
 * 并且每个持有者把自己用到的时间戳上限登记下来，下一个持有者从这之后开始，所以前后两个持有者也不会生成相同的标识。
 */
public interface WorkerIdProvider {

    /**
     * 取当前的机器号。
     *
     * @param neededMillis 调用方接下来要用的时间戳。超过已登记的上限时，实现要先续约
     * @return 能覆盖这个时间戳的授权；实在拿不到时抛 {@link IdGenerationException}
     */
    WorkerGrant grant(long neededMillis);

    /**
     * 归还机器号。
     *
     * @param lastUsedMillis 实际用到的最后一个时间戳，没有用过传 0
     */
    void release(long lastUsedMillis);
}
