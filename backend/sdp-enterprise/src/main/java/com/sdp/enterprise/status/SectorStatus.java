package com.sdp.enterprise.status;

/**
 * 下游企业的板块状态（PRD 04 的 SM-04）。每个状态带着 SM-04 状态表里的三列：
 * 上传接口收不收、对订阅它的厂家意味着什么、带动它的厂家看到什么。
 *
 * <p>这三列是定义，不是这个模块去执行的动作：网关拒收、名额冻结和释放、带动厂家的显示，
 * 由各自的任务读状态或订阅 {@link SectorStatusChangedEvent} 去做。
 * 名字会写进业务库和事件，定了以后不要改名。有测试对着 PRD 的状态表逐格核对。
 */
public enum SectorStatus {

    ONBOARDING("入驻中", true, SubscriberEffect.NOT_IN_POOL, ReferrerDisplay.NOT_CONNECTED),
    NORMAL("正常", true, SubscriberEffect.IN_POOL, ReferrerDisplay.CONNECTED),
    PAUSED("已暂停", false, SubscriberEffect.QUOTA_FROZEN, ReferrerDisplay.PAUSED),
    EXITING("退出冷静期", false, SubscriberEffect.QUOTA_FROZEN, ReferrerDisplay.PAUSED),
    EXITED("已退出", false, SubscriberEffect.QUOTA_RELEASED, ReferrerDisplay.EXITED);

    private final String label;
    private final boolean uploadAccepted;
    private final SubscriberEffect subscriberEffect;
    private final ReferrerDisplay referrerDisplay;

    SectorStatus(String label, boolean uploadAccepted, SubscriberEffect subscriberEffect,
            ReferrerDisplay referrerDisplay) {
        this.label = label;
        this.uploadAccepted = uploadAccepted;
        this.subscriberEffect = subscriberEffect;
        this.referrerDisplay = referrerDisplay;
    }

    public String label() {
        return label;
    }

    /** 上传接口是可用（true）还是拒收（false）。 */
    public boolean uploadAccepted() {
        return uploadAccepted;
    }

    public SubscriberEffect subscriberEffect() {
        return subscriberEffect;
    }

    public ReferrerDisplay referrerDisplay() {
        return referrerDisplay;
    }

    /** SM-04 状态表“对订阅厂家”一列。 */
    public enum SubscriberEffect {

        NOT_IN_POOL("未上架或未入池"),
        IN_POOL("在池"),
        QUOTA_FROZEN("名额冻结"),
        QUOTA_RELEASED("名额释放");

        private final String label;

        SubscriberEffect(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** SM-04 状态表“对带动厂家”一列。 */
    public enum ReferrerDisplay {

        NOT_CONNECTED("未接入或接入中"),
        CONNECTED("已接入"),
        PAUSED("已暂停"),
        EXITED("已退出");

        private final String label;

        ReferrerDisplay(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }
}
