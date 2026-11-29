package com.sdp.common.context;

import java.util.Set;

/**
 * 当前登录的人，在当前所在的端里。
 *
 * <p>同时有上游和下游身份的账号，一个请求里只在一个端：{@code side} 是当前所在的端，
 * {@code roles} 只有这一端里生效的角色编码，另一端的角色不在里面。
 *
 * @param userId       用户标识
 * @param enterpriseId 所属企业。平台运营人员不属于任何企业，为 null
 * @param side         当前在哪一端
 * @param roles        在这一端里生效的角色编码
 * @param account      登录账号。留痕、水印用；老的构造方式没有给时为 null
 * @param userName     显示用的姓名。老的构造方式没有给时为 null
 */
public record CurrentUser(long userId, Long enterpriseId, PortalSide side, Set<String> roles, String account,
                          String userName) {

    public CurrentUser {
        if (side == null) {
            throw new IllegalArgumentException("side 不能为空");
        }
        if (side != PortalSide.PLATFORM && enterpriseId == null) {
            throw new IllegalArgumentException("企业端的用户必须有所属企业");
        }
        roles = roles == null ? Set.of() : Set.copyOf(roles);
    }

    public CurrentUser(long userId, Long enterpriseId, PortalSide side, Set<String> roles) {
        this(userId, enterpriseId, side, roles, null, null);
    }

    public boolean hasRole(String role) {
        return roles.contains(role);
    }
}
