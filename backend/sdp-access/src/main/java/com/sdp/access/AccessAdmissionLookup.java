package com.sdp.access;

/**
 * 问“这家企业的下游准入通过了没有”。创建应用排在运营审核通过之后（FL-02），正式环境和沙箱环境都一样。
 *
 * <p>准入在 sdp-enterprise 模块里，这个模块不依赖它，所以只定一个小接口，由应用里的适配器去问
 * （下游业务服务里是 com.sdp.app.downstream.access 的适配器）。应用里没有这个接口的实现，就没有创建应用的服务。
 */
@FunctionalInterface
public interface AccessAdmissionLookup {

    boolean admitted(long enterpriseId);
}
