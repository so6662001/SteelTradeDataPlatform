package com.sdp.access.setting;

/**
 * 对一次粒度切换能做的动作，和由谁来做（PRD 04 的 SM-10）。
 */
public enum UploadGrainSwitchAction {

    /** 企业管理员提交，指定生效业务日期。 */
    SUBMIT("提交", Trigger.ENTERPRISE_ADMIN),

    /** 到生效业务日期，系统把它标成已生效。 */
    ACTIVATE("到生效业务日期", Trigger.SYSTEM),

    /** 生效前取消。SM-10 没有写谁来取消；能改上传粒度的只有企业管理员（PRD 01 第 3.4 节），所以是企业管理员。 */
    CANCEL("生效前取消", Trigger.ENTERPRISE_ADMIN);

    /** 谁触发。 */
    public enum Trigger {
        ENTERPRISE_ADMIN,
        SYSTEM
    }

    private final String label;
    private final Trigger trigger;

    UploadGrainSwitchAction(String label, Trigger trigger) {
        this.label = label;
        this.trigger = trigger;
    }

    public String label() {
        return label;
    }

    public Trigger trigger() {
        return trigger;
    }
}
