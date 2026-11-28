package com.sdp.common.context;

import java.util.Set;

/**
 * 当前登录的人。
 *
 * @param userId       用户标识
 * @param enterpriseId 所属企业。平台运营人员不属于任何企业，为 null
 * @param side         属于哪一端
 * @param roles        角色
 */
public record CurrentUser(long userId, Long enterpriseId, PortalSide side, Set<String> roles) {

    public CurrentUser {
        if (side == null) {
            throw new IllegalArgumentException("side 不能为空");
        }
        if (side != PortalSide.PLATFORM && enterpriseId == null) {
            throw new IllegalArgumentException("企业端的用户必须有所属企业");
        }
        roles = roles == null ? Set.of() : Set.copyOf(roles);
    }

    public boolean hasRole(String role) {
        return roles.contains(role);
    }
}
