package com.sdp.ports.identity;

/**
 * 账号与登录的端口（INT-01、INT-02、INT-03）：把请求带来的登录凭据交给货袋子，解析出登录的是谁。
 *
 * <p>解析出来的内容：用户、所属企业、有哪几种身份（上游、下游、平台）、每种身份下的板块角色编码。
 * 本板块不存账号和密码，不发登录凭据，也不改货袋子那边的角色分配；登录、退出、角色的授予都在货袋子做。
 *
 * <p>业务代码不直接调这个端口：有页面接口的应用在每个请求开始时调一次，结果放进请求上下文
 * （{@code RequestContext}），业务代码从那里取。
 *
 * <p>货袋子连不上、超时的时候抛 {@code PortErrorCode.UPSTREAM_UNAVAILABLE} 或 {@code UPSTREAM_TIMEOUT}，
 * 这个请求按出错处理；<b>不能</b>当成“已登录”，也不沿用上一次的结果。
 */
public interface IdentityPort {

    /**
     * @param credentials 请求带来的 Cookie 和请求头，原样传入；用哪一个、怎么验证是实现的事
     * @return 三种结果之一：没有带凭据、凭据无效、验证通过
     */
    AuthenticationResult authenticate(LoginCredentials credentials);
}
