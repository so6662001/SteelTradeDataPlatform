package com.sdp.common.id;

/**
 * 一个实例当前拿到的机器号，以及它可以使用的时间戳范围。
 *
 * @param workerId      机器号，0 到 1023
 * @param floorMillis   生成的时间戳必须大于它：这个机器号以前的持有者可能已经用到这里了
 * @param ceilingMillis 生成的时间戳不能超过它：已经登记到数据库的上限，超过之前要先续约
 */
public record WorkerGrant(int workerId, long floorMillis, long ceilingMillis) {

    public WorkerGrant {
        if (workerId < 0 || workerId > SnowflakeIdGenerator.MAX_WORKER_ID) {
            throw new IllegalArgumentException("机器号要在 0 到 " + SnowflakeIdGenerator.MAX_WORKER_ID + " 之间");
        }
    }
}
