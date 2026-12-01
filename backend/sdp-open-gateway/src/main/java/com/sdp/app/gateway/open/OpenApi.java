package com.sdp.app.gateway.open;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标在开放接口（/openapi/v1/ 下）的处理方法上，声明网关替它做哪些检查。
 *
 * <p>/openapi/ 下的处理方法都要标，没标的应用启动失败：免得新加的接口忘了声明，悄悄地不验签。
 * 验签、时间戳、随机串、IP 白名单、应用和环境的核对对每个开放接口都做，不用声明也关不掉。
 * 怎么加一个开放接口见 backend/README.md“开放接入网关”。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface OpenApi {

    /**
     * 是不是收数据的接口（上传、对账申报）。收数据的接口在企业已暂停、退出冷静期、已退出时拒收（3002）；
     * 不收数据的接口（查询、连通性检查）只在企业已退出时拒绝。
     */
    boolean acceptsData() default false;

    /**
     * 要不要幂等键（请求头 X-Idempotency-Key）。要的话：没带报 2002；同一个应用、同一个接口、同一个键已经受理过，
     * 原样返回第一次受理的响应，不再进处理方法。
     */
    boolean idempotent() default false;

    /** 算不算限流。连通性检查不算，别的都算。 */
    boolean rateLimited() default true;

    /**
     * 请求体最多多少字节。不写（-1）时：收数据的接口用平台参数“单次批量上限（大小）”，别的接口用 64 KB。
     * 超了报 2001（HTTP 413）。
     */
    long maxBodyBytes() default -1;

    /**
     * 请求体里装明细行的那个数组的字段名（顶层字段），例如 "items"。写了就数行数，
     * 超过这家企业的单批最大行数（运营单独定的值，没定用平台参数）报 2001。不写不数。
     */
    String rowsField() default "";
}
