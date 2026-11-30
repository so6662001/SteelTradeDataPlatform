package com.sdp.enterprise.listing;

/**
 * 现行的规模档（非钢材）分界值从哪里来。
 *
 * <p>模块自带的实现读业务库里的副本表（listing_scale_band），没有行就是默认值；下游业务服务用的就是它。
 * 业务后台读得到规则本身，在应用里另外登记一个直接读规则、顺手把副本抄新的实现。
 */
public interface ScaleBandSource {

    CurrentScaleBands current();
}
