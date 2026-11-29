package com.sdp.common.auth;

import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.PortalSide;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 一个请求里的登录会话：账号，加上它现在在哪一端、在这一端里生效的角色。
 *
 * @param account         登录态解析出来的账号
 * @param side            当前所在的端，一定是账号已有的身份之一
 * @param roles           在这一端里生效的角色：认识的、属于这一端的、没有被互斥规则去掉的
 * @param suppressedRoles 因为互斥被去掉的角色（安全审计员与运营不能兼任，两个都不生效）；没有时为空
 */
public record LoginSession(LoginAccount account, PortalSide side, Set<Role> roles, Set<Role> suppressedRoles) {

    public LoginSession {
        if (account == null || side == null) {
            throw new IllegalArgumentException("account、side 不能为空");
        }
        if (!account.hasSide(side)) {
            throw new IllegalArgumentException("账号没有这种身份");
        }
        roles = immutable(roles);
        suppressedRoles = immutable(suppressedRoles);
        for (Role role : roles) {
            if (role.side() != side) {
                throw new IllegalArgumentException("角色 " + role + " 不属于当前所在的端");
            }
        }
    }

    private static Set<Role> immutable(Set<Role> roles) {
        return roles == null || roles.isEmpty() ? Set.of()
                : Collections.unmodifiableSet(EnumSet.copyOf(roles));
    }

    /** 放进请求上下文的那一份。 */
    public CurrentUser toCurrentUser() {
        return new CurrentUser(account.userId(), account.enterpriseId(), side,
                roles.stream().map(Role::code).collect(Collectors.toUnmodifiableSet()),
                account.account(), account.userName());
    }

    /** 够不够做一件事：功能在当前所在的端，并且生效的角色里有一个有这个权限点。 */
    public boolean permits(Feature feature, AccessLevel level, FeatureAction action) {
        return feature.side() == side && RolePermissions.permits(roles, feature, level, action);
    }
}
