package com.sdp.common.auth.web;

import com.sdp.common.auth.FeatureAction;
import com.sdp.common.auth.LoginSession;
import com.sdp.common.auth.RequirePermission;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 一个接口声明的访问要求：只要登录，或者要若干权限点里的一个。
 *
 * @param permissions 要求的权限点，满足一个就行；空表示只要登录
 */
public record AccessRequirement(List<RequirePermission> permissions) {

    public AccessRequirement {
        permissions = List.copyOf(permissions);
    }

    static AccessRequirement ofLogin() {
        return new AccessRequirement(List.of());
    }

    public boolean loginOnly() {
        return permissions.isEmpty();
    }

    boolean satisfiedBy(LoginSession session) {
        if (permissions.isEmpty()) {
            return true;
        }
        for (RequirePermission permission : permissions) {
            if (session.permits(permission.feature(), permission.level(), permission.action())) {
                return true;
            }
        }
        return false;
    }

    /** 留痕和日志里用的写法，例如 UP_DASHBOARD:READ。 */
    String describe() {
        if (permissions.isEmpty()) {
            return "LOGIN";
        }
        return permissions.stream()
                .map(permission -> permission.feature() + ":" + permission.level()
                        + (permission.action() == FeatureAction.ANY ? ""
                        : ":" + permission.action()))
                .collect(Collectors.joining("|"));
    }
}
