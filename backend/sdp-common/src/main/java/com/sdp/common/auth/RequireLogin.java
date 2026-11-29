package com.sdp.common.auth;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 页面接口声明“只要登录就能用，不看角色”。只给和具体功能无关的接口用（取当前会话、切换身份）。
 *
 * <p>页面接口必须在 {@link RequirePermission}、{@link RequireAnyPermission} 和这个注解里选一个声明，
 * 什么都不写的接口会让应用启动失败（默认拒绝）。业务功能的接口不要图省事用这个注解。
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RequireLogin {
}
