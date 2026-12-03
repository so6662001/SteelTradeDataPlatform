package com.sdp.common.params.event;

/**
 * 参数与规则变更的领域事件。每种事件对应 PRD 08 第 8 节的哪个通知事件写在 {@link #notification()} 里；
 * PRD 没有对应事件的是 null，事件照发，要不要通知由通知组件接入时定。
 */
public enum ParamChangeEventType {

    /** 提交了一条须复核的变更，等另一个人复核。 */
    SUBMITTED("有变更待复核", "8.3 参数变更待复核（给安全审计员）"),
    /** 复核通过，进入待生效。 */
    APPROVED("复核通过", null),
    /** 复核驳回。 */
    REJECTED("复核驳回", null),
    /** 提交人在复核之前撤回。 */
    WITHDRAWN("提交人撤回", null),
    /** 有人申请在生效前撤销一条须复核的变更，等另一人复核。变更仍会按原定时间生效。 */
    CANCEL_REQUESTED("申请生效前撤销", "8.3 参数变更待复核（给安全审计员，内容写明是撤销申请）"),
    /** 撤销申请被驳回，变更回到待生效。 */
    CANCEL_REJECTED("撤销被驳回", null),
    /** 生效前撤销成了：须复核的变更是另一人复核通过撤销，不须复核的是一个人撤销。 */
    CANCELLED("生效前撤销", "8.2 披露参数调整公告作废（只有已经发过公告的才通知）"),
    /**
     * 开着提前公告的变更已经定下来（复核通过，或者不须复核的已提交），公告排上了。
     * 给下游的公告到发出日（生效时间减提前天数）才由定时任务发出，不是这个事件发出的那一刻。
     */
    ANNOUNCED("生效前公告已排定", "8.2 披露参数将调整（给全部下游的企业管理员，到发出日才发）"),
    /** 到了生效时间，已经生效。 */
    ACTIVATED("已生效", "8.2 披露参数已调整（未提前公告）（只有关闭了提前公告的才通知）");

    private final String label;
    private final String notification;

    ParamChangeEventType(String label, String notification) {
        this.label = label;
        this.notification = notification;
    }

    public String label() {
        return label;
    }

    /** 对应 PRD 08 第 8 节的哪个通知事件；没有对应的为 null。 */
    public String notification() {
        return notification;
    }
}
