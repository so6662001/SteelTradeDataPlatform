package com.sdp.access.price;

/**
 * 一家企业有没有“价格上传”这一项（SM-11：只经营非钢材的企业没有这个对象；DN-70、DN-130）。
 *
 * <p>企业经营什么在企业档案的模块里，sdp-access 不能引用它，所以定一个小接口，适配器放在应用里。
 * 应用里没有别的实现时，自动配置给的是“都有”。
 */
@FunctionalInterface
public interface PriceUploadEligibility {

    /** 都有。 */
    PriceUploadEligibility ALL = enterpriseId -> true;

    /** 这家企业有没有价格上传这一项；只经营非钢材的没有。 */
    boolean applicable(long enterpriseId);
}
