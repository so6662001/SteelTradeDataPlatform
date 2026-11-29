package com.sdp.common.auth;

import com.sdp.common.context.PortalSide;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * 登录态解析出来的账号：是谁、哪家企业、有哪几种身份、每种身份下带了哪些角色编码。
 *
 * <p>这是登录态里的原样内容，还没有决定“现在在哪一端”，角色编码也还没有核对过；
 * 业务代码不直接用它，用 {@link LoginSession} 和 {@code RequestContext}。
 *
 * @param userId       用户标识
 * @param account      登录账号
 * @param userName     显示用的姓名
 * @param enterpriseId 所属企业。平台运营人员不属于任何企业，为 null
 * @param orgName      企业全称；平台运营人员是所在部门的名称
 * @param orgShortName 企业简称，可以没有
 * @param rolesBySide  每种身份下的角色编码。有哪个键就是有哪种身份；值可以是空集合（有身份、没有角色）
 */
public record LoginAccount(long userId, String account, String userName, Long enterpriseId, String orgName,
                           String orgShortName, Map<PortalSide, Set<String>> rolesBySide) {

    public LoginAccount {
        if (userId <= 0) {
            throw new IllegalArgumentException("userId 必须是正数");
        }
        if (account == null || account.isBlank()) {
            throw new IllegalArgumentException("account 不能为空");
        }
        if (userName == null || userName.isBlank()) {
            throw new IllegalArgumentException("userName 不能为空");
        }
        if (orgName == null || orgName.isBlank()) {
            throw new IllegalArgumentException("orgName 不能为空");
        }
        if (enterpriseId != null && enterpriseId <= 0) {
            throw new IllegalArgumentException("enterpriseId 必须是正数");
        }
        Map<PortalSide, Set<String>> copy = new EnumMap<>(PortalSide.class);
        if (rolesBySide != null) {
            rolesBySide.forEach((side, roles) -> copy.put(side,
                    roles == null ? Set.of() : Collections.unmodifiableSet(new LinkedHashSet<>(roles))));
        }
        boolean platform = copy.containsKey(PortalSide.PLATFORM);
        boolean enterprise = copy.containsKey(PortalSide.UPSTREAM) || copy.containsKey(PortalSide.DOWNSTREAM);
        if (platform && enterprise) {
            throw new IllegalArgumentException("平台运营身份不能和企业身份出现在同一个账号上");
        }
        if (platform && enterpriseId != null) {
            throw new IllegalArgumentException("平台运营人员不属于任何企业");
        }
        if (enterprise && enterpriseId == null) {
            throw new IllegalArgumentException("企业端的账号必须有所属企业");
        }
        rolesBySide = Collections.unmodifiableMap(copy);
    }

    /** 这个账号有哪几种身份，按上游、下游、平台的顺序。 */
    public Set<PortalSide> sides() {
        return rolesBySide.keySet();
    }

    public boolean hasSide(PortalSide side) {
        return rolesBySide.containsKey(side);
    }

    /** 日志里只出现标识和账号，不带姓名和企业名称。 */
    @Override
    public String toString() {
        return "LoginAccount[userId=" + userId + ", account=" + account + ", enterpriseId=" + enterpriseId
                + ", sides=" + sides() + "]";
    }
}
