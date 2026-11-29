package com.sdp.common.auth;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Optional;

/**
 * 从请求里解析登录态的接缝。
 *
 * <p>登录态是货袋子的（INT-01），解析它要走 sdp-ports 的身份端口；sdp-common 不能依赖 sdp-ports，
 * 所以这里只定义“我需要什么”，由 sdp-ports 提供实现（把请求带来的 Cookie、请求头交给身份端口）。
 * 有页面接口的应用启动时容器里必须有一个实现，没有就启动失败。
 */
public interface LoginAuthenticator {

    /**
     * @return 登录的账号。请求没有带登录凭据、凭据无效（伪造、被改、过期）时为空，一律当作没有登录
     */
    Optional<LoginAccount> authenticate(HttpServletRequest request);
}
