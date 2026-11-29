package com.sdp.common.auth;

import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.RequestContext;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import java.util.EnumSet;
import java.util.Set;

/**
 * 在业务代码里按权限点判断当前登录的人，用的是请求上下文里的角色。
 *
 * <p>接口入口已经由 {@link RequirePermission} 检查过一次；一个接口里要按权限区别对待时
 * （例如有没有“查看价格与金额列”决定返回不返回价格），或者服务层要再确认一次时用这里的方法。
 */
public final class Permissions {

    private Permissions() {
    }

    /** 当前登录的人有没有这个权限点。没有登录时为 false。 */
    public static boolean has(Feature feature, AccessLevel level) {
        return has(feature, level, FeatureAction.ANY);
    }

    public static boolean has(Feature feature, AccessLevel level, FeatureAction action) {
        return RequestContext.currentUser().map(user -> permits(user, feature, level, action)).orElse(false);
    }

    /** 要求当前登录的人有这个权限点：没有登录报 1101，没有权限报 1102。 */
    public static CurrentUser require(Feature feature, AccessLevel level) {
        return require(feature, level, FeatureAction.ANY);
    }

    public static CurrentUser require(Feature feature, AccessLevel level, FeatureAction action) {
        CurrentUser user = RequestContext.requireUser();
        if (!permits(user, feature, level, action)) {
            throw new BizException(CommonErrorCode.FORBIDDEN);
        }
        return user;
    }

    /** 当前登录的人在当前这一端生效的角色。没有登录时为空集合。 */
    public static Set<Role> currentRoles() {
        return RequestContext.currentUser().map(Permissions::rolesOf).orElse(Set.of());
    }

    private static boolean permits(CurrentUser user, Feature feature, AccessLevel level, FeatureAction action) {
        return feature.side() == user.side() && RolePermissions.permits(rolesOf(user), feature, level, action);
    }

    private static Set<Role> rolesOf(CurrentUser user) {
        Set<Role> roles = EnumSet.noneOf(Role.class);
        for (String code : user.roles()) {
            Role.fromCode(code).filter(role -> role.side() == user.side()).ifPresent(roles::add);
        }
        return roles;
    }
}
