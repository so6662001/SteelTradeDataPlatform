package com.sdp.app.biz.session;

/**
 * 会话里上游那三项（资格状态、有没有钢材资格、价格闸口是否开放）从哪里来。
 *
 * <p>这三项是本板块的业务数据。厂家资格的表（T-M1-08）和价格闸口的表（T-M4-08、T-M4-16）建出来以后，
 * 由那些任务提供正式的实现，替换掉 {@link ProvisionalUpstreamContextProvider}。
 */
public interface UpstreamContextProvider {

    /**
     * @param enterpriseId 当前登录的人所属的企业，来自登录态
     */
    UpstreamContextView resolve(long enterpriseId);
}
