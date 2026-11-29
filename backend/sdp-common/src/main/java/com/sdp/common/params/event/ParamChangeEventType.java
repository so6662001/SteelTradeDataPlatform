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
    /** 复核通过以后、生效之前撤销。 */
    CANCELLED("生效前撤销", null),
    /** 要提前公告的变更已经定下来（复核通过，或者不须复核的已提交），该发公告了。 */
    ANNOUNCED("生效前公告", "8.2 披露参数将调整（给全部下游的企业管理员）"),
    /** 到了生效时间，已经生效。 */
    ACTIVATED("已生效", null);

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
