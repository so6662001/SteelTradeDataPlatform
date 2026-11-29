package com.sdp.common.audit;

import java.util.Set;

/**
 * 谁做的：审计行里“操作主体”那几列。
 *
 * @param type         登录的人、系统任务，还是没有登录
 * @param side         属于哪一方
 * @param userId       用户标识；系统任务和没有登录时为 null
 * @param enterpriseId 所属企业；平台人员、平台级的系统任务、没有登录时为 null
 * @param roles        当时的角色编码
 * @param name         账号名；系统任务是任务名。现在登录上下文里还没有账号名，登录的人这一项是空串
 */
public record AuditActor(AuditActorType type, AuditSide side, Long userId, Long enterpriseId, Set<String> roles,
        String name) {

    private static final int MAX_NAME = 64;

    public AuditActor {
        if (type == null || side == null) {
            throw new IllegalArgumentException("操作主体的类型和所属的一方不能为空");
        }
        if (type == AuditActorType.USER && userId == null) {
            throw new IllegalArgumentException("登录的人必须有用户标识");
        }
        if (type == AuditActorType.USER && side != AuditSide.PLATFORM && enterpriseId == null) {
            throw new IllegalArgumentException("企业端的用户必须有所属企业");
        }
        if (type == AuditActorType.USER && side == AuditSide.SYSTEM) {
            throw new IllegalArgumentException("登录的人不属于“系统”这一方");
        }
        if (type != AuditActorType.USER && userId != null) {
            throw new IllegalArgumentException("系统任务和没有登录的主体没有用户标识");
        }
        if (type == AuditActorType.SYSTEM && (name == null || name.isBlank())) {
            throw new IllegalArgumentException("系统任务要写明任务名");
        }
        roles = roles == null ? Set.of() : Set.copyOf(roles);
        name = name == null ? "" : name.trim();
        if (name.length() > MAX_NAME) {
            throw new IllegalArgumentException("操作主体的名字最长 " + MAX_NAME + " 个字符");
        }
    }

    /** 平台级的系统任务：定时任务、消息消费。任务名写清楚是哪个任务，例如 daily-aggregation。 */
    public static AuditActor system(String taskName) {
        return new AuditActor(AuditActorType.SYSTEM, AuditSide.SYSTEM, null, null, Set.of(), taskName);
    }

    /** 替某一家企业执行的系统任务（例如这家企业订的定时发送）：记在这家企业名下。 */
    public static AuditActor systemOnBehalfOf(long enterpriseId, String taskName) {
        return new AuditActor(AuditActorType.SYSTEM, AuditSide.SYSTEM, null, enterpriseId, Set.of(), taskName);
    }

    /** 没有登录。只用于登录失败这类还不知道是谁的操作；side 是在哪一端发生的。 */
    public static AuditActor anonymous(AuditSide side) {
        return new AuditActor(AuditActorType.ANONYMOUS, side, null, null, Set.of(), "");
    }
}
