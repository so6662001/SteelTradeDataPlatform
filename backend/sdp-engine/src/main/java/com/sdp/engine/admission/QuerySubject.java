package com.sdp.engine.admission;

/**
 * 发起查询的主体。两项都取自登录态（页面是登录的账号，拉取接口是通过验签的接入应用，定时发送是方案的所有者），
 * 不取自请求体或查询参数：可见范围由服务端按它决定（AUTH-13、PV-118）。
 *
 * @param enterpriseId 账号所在的厂家企业
 * @param accountKey   账号的标识，记范围外请求时用：人是 U: 加用户标识，接口应用是 A: 加应用标识
 */
public record QuerySubject(long enterpriseId, String accountKey) {

    public QuerySubject {
        if (enterpriseId <= 0) {
            throw new IllegalArgumentException("企业标识取自登录态，不能为空");
        }
        if (accountKey == null || accountKey.isBlank()) {
            throw new IllegalArgumentException("账号标识取自登录态，不能为空");
        }
    }
}
