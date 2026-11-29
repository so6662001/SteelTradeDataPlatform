package com.sdp.common.params;

/**
 * 读平台参数。读到的是“此刻生效的版本”：待复核、待生效的变更读不到；从来没有改过的参数是登记的默认值。
 * 实现在 sdp-params 模块，配置了业务库的应用自动有这个组件。
 *
 * <p>读得快：{@link #snapshot()} 走进程内的缓存，缓存的有效期很短（默认 5 秒，配置项 sdp.params.cache-ttl），
 * 所以一条变更生效以后，各个应用实例最晚在这个时间之后读到新值；这段时间里不同实例读到的可能不一样。
 * 不能容忍这一点的地方（聚合批次开始、达标评定开始）用 {@link #fresh()}。
 *
 * <p>读不到时不放宽：缓存过了有效期而库又读不到，抛 {@link ParamErrorCode#PARAMS_UNAVAILABLE}，
 * 不返回默认值，也不返回过期的缓存（过期的缓存里可能是已经被收紧掉的旧值）。
 * 调用的一方不要接住这个异常以后自己拿一个值继续算。
 */
public interface ParamReader {

    /** 此刻生效的整套参数。可能来自缓存，最多旧一个缓存有效期。 */
    ParamSnapshot snapshot();

    /** 不走缓存，直接读库。读到的同时更新缓存。 */
    ParamSnapshot fresh();
}
