package com.sdp.common.auth.event;

/**
 * 身份和权限上需要留痕的事（SEC-04：审计日志覆盖登录、权限变更）。
 *
 * <p>角色的分配和回收是在货袋子的权限体系里做的（INT-03），本板块看不到那个动作，所以这里没有“角色变更”；
 * 以后如果走“板块内自建角色”的兜底，角色变更要加进来。
 */
public enum SecurityEventType {

    /** 登录成功。现在只有本地替身的登录页会发；货袋子的登录发生在货袋子那边 */
    LOGIN_SUCCEEDED(false),
    /** 登录被拒绝（替身登录页：账号不存在） */
    LOGIN_REJECTED(true),
    /** 退出登录（替身登录页） */
    LOGOUT(false),
    /** 请求带了登录凭据，但验证不过：伪造、被改、过期 */
    CREDENTIAL_REJECTED(true),
    /** 显式切换身份成功 */
    PORTAL_SWITCHED(false),
    /** 想切换到自己没有的身份，被拒绝 */
    PORTAL_SWITCH_DENIED(true),
    /** 已经登录，但不是这一端的人，或者角色没有这个权限点 */
    ACCESS_DENIED(true),
    /** 改数据的请求来自别的站点，被拒绝 */
    CROSS_SITE_REJECTED(true),
    /** 同一个账号同时带了安全审计员和运营两个角色，两个都没有生效 */
    ROLE_CONFLICT(true);

    private final boolean abnormal;

    SecurityEventType(boolean abnormal) {
        this.abnormal = abnormal;
    }

    /** 是不是不正常的情况（被拒绝、有冲突）。 */
    public boolean abnormal() {
        return abnormal;
    }
}
