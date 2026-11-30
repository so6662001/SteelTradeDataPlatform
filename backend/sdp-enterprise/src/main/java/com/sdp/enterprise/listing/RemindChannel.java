package com.sdp.enterprise.listing;

/** 运营提醒企业核对申报的方式（PG-O05，可以多选）。枚举名会写进数据库，定了以后不要改。 */
public enum RemindChannel {

    /** 站内信：经通知组件发给企业管理员。 */
    SITE_MESSAGE("站内信"),

    /** 短信：经通知组件发给企业管理员；实际发不发短信由通知模板的通道设置决定。 */
    SMS("短信"),

    /** 电话回访：运营在平台外打的电话，这里只记一笔。 */
    PHONE("电话回访");

    private final String label;

    RemindChannel(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** 这种方式要不要经通知组件发通知。 */
    public boolean notifies() {
        return this != PHONE;
    }
}
