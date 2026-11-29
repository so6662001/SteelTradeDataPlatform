package com.sdp.common.auth;

import com.sdp.common.context.PortalSide;
import java.util.Optional;

/**
 * 板块内的 15 个角色（PRD 01 第 3.2 节）。枚举名就是角色编码，前端、接口、货袋子的权限体系里用的都是它。
 *
 * <p>一个角色只属于一端。货袋子带进来的角色编码不在这 15 个之内的，一律不认（不给任何权限）。
 */
public enum Role {

    UP_ADMIN(PortalSide.UPSTREAM, "企业管理员"),
    UP_ANALYST(PortalSide.UPSTREAM, "数据分析员"),
    UP_READONLY(PortalSide.UPSTREAM, "只读成员"),
    UP_FINANCE(PortalSide.UPSTREAM, "财务"),
    UP_CHANNEL(PortalSide.UPSTREAM, "渠道管理员"),

    DN_ADMIN(PortalSide.DOWNSTREAM, "企业管理员"),
    DN_DATA(PortalSide.DOWNSTREAM, "数据管理员"),
    DN_INTEGRATOR(PortalSide.DOWNSTREAM, "接口对接员"),
    DN_READONLY(PortalSide.DOWNSTREAM, "只读成员"),

    OP_OPERATOR(PortalSide.PLATFORM, "运营"),
    OP_MASTER(PortalSide.PLATFORM, "主数据管理员"),
    OP_QUALITY(PortalSide.PLATFORM, "数据质量专员"),
    OP_FINANCE(PortalSide.PLATFORM, "财务"),
    OP_AUDITOR(PortalSide.PLATFORM, "安全审计员"),
    OP_SUPER(PortalSide.PLATFORM, "超级管理员");

    private final PortalSide side;
    private final String displayName;

    Role(PortalSide side, String displayName) {
        this.side = side;
        this.displayName = displayName;
    }

    /** 角色编码。 */
    public String code() {
        return name();
    }

    /** 这个角色属于哪一端。 */
    public PortalSide side() {
        return side;
    }

    /** PRD 里的角色名称。不同端有同名的角色（企业管理员、只读成员、财务），所以名称不能当编码用。 */
    public String displayName() {
        return displayName;
    }

    /** 按编码找，区分大小写；不认识的返回空。 */
    public static Optional<Role> fromCode(String code) {
        if (code == null) {
            return Optional.empty();
        }
        for (Role role : values()) {
            if (role.name().equals(code)) {
                return Optional.of(role);
            }
        }
        return Optional.empty();
    }
}
