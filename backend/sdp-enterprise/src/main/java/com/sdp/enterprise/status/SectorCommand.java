package com.sdp.enterprise.status;

/**
 * 一次要求改变板块状态的请求。
 *
 * @param transition         要走的转换
 * @param actor              哪一方触发
 * @param impactAcknowledged 企业管理员暂停时：是否已经阅读影响提示
 * @param reason             运营暂停、恢复时的依据；其他情况可以为 null
 */
public record SectorCommand(SectorTransition transition, StatusActorType actor, boolean impactAcknowledged,
        String reason) {

    public static SectorCommand of(SectorTransition transition, StatusActorType actor) {
        return new SectorCommand(transition, actor, false, null);
    }

    public static SectorCommand withReason(SectorTransition transition, StatusActorType actor, String reason) {
        return new SectorCommand(transition, actor, false, reason);
    }

    public static SectorCommand enterprisePause(boolean impactAcknowledged) {
        return new SectorCommand(SectorTransition.PAUSE, StatusActorType.ENTERPRISE, impactAcknowledged, null);
    }
}
