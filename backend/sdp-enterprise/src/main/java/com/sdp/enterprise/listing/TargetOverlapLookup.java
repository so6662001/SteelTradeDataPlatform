package com.sdp.enterprise.listing;

import java.util.Collection;
import java.util.Map;

/**
 * “只对指定厂家可见”选厂家时的提示从哪里来：这家厂家的资格大类和本企业的经营大类有没有重合
 * （没有重合的，放进名单它也看不到本企业）。
 *
 * <p>厂家的资格范围是厂家资格认证的事（T-M1-08），那边合并以后在应用里登记一个实现。
 * 没有登记时用 {@link #UNKNOWN}：都不知道，页面上不显示这个提示。它只是提示，不影响能不能选。
 */
public interface TargetOverlapLookup {

    TargetOverlapLookup UNKNOWN = (categoryCodes, buyerIds) -> Map.of();

    /**
     * @param categoryCodes 本企业申报的经营大类
     * @param buyerIds      要问的购买主体
     * @return 购买主体 → 有没有重合；不知道的不在结果里
     */
    Map<Long, Boolean> overlaps(Collection<String> categoryCodes, Collection<Long> buyerIds);
}
