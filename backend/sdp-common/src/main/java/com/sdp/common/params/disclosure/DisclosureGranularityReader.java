package com.sdp.common.params.disclosure;

/**
 * 读各大类现行的披露粒度。给披露组件、查询引擎、查询服务用，只读。实现在 sdp-params 模块；
 * 哪个应用里有这个组件，跟着数据库账号读不读得到 disclosure_granularity 这张表走
 * （见 backend/README.md“披露参数与分品类披露粒度”）。
 *
 * <p>读到的是“此刻生效的版本”：待复核、待生效的变更读不到。{@link #snapshot()} 走进程内的短缓存
 * （和平台参数的缓存同一个有效期，默认 5 秒），一条变更生效以后各个应用实例最晚在这个时间之后读到新的；
 * 不能容忍这一点的地方（发布批次开始）用 {@link #fresh()}。
 *
 * <p>读不到时不放宽：缓存过了有效期而库又读不到，或者库里的内容不认识，抛错误码 5820，
 * 不返回起步值，也不返回过期的缓存。调用的一方不要接住这个异常以后自己拿一个值继续算。
 */
public interface DisclosureGranularityReader {

    /** 各大类此刻生效的披露粒度。可能来自缓存，最多旧一个缓存有效期。 */
    DisclosureGranularitySnapshot snapshot();

    /** 不走缓存，直接读库。读到的同时更新缓存。 */
    DisclosureGranularitySnapshot fresh();
}
