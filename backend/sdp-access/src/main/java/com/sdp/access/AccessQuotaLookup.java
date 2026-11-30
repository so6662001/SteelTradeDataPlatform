package com.sdp.access;

/**
 * 问一家企业的限流配额。配额表在 sdp-enterprise 模块里，这个模块不依赖它，由应用里的适配器去读。
 *
 * <p>应用里没有适配器时用平台默认值（参数中心的“限流”和“单次批量上限”），见 {@link SdpAccessAutoConfiguration}。
 */
@FunctionalInterface
public interface AccessQuotaLookup {

    AccessQuota quotaOf(long enterpriseId);
}
