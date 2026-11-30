package com.sdp.access;

/**
 * 问一家企业现在生效的限流配额：运营单独调过的用调过的值，没调过的用平台默认值。
 * 配额表在 sdp-enterprise 模块里，这个模块不依赖它，由应用里的适配器去读（下游业务服务里有，
 * 见 sdp-downstream-api 的 AccessWiringConfiguration）。
 *
 * <p>应用里没有适配器时只能给平台默认值（参数中心的“限流”和“单次批量上限”），见 {@link SdpAccessAutoConfiguration}；
 * 给企业看配额的应用必须提供适配器，否则调过配额的企业看到的不是实际生效的值。
 */
@FunctionalInterface
public interface AccessQuotaLookup {

    AccessQuota quotaOf(long enterpriseId);
}
