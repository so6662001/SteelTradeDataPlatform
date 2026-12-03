package com.sdp.params;

/**
 * 一张生效前撤销申请走到哪了。名字写进库里（param_change.cancel_status），定了以后不要改。
 * 一条变更可以先后申请几次撤销（被驳回以后再申请），变更单上只留最近一次的。
 */
public enum ParamCancelStatus {

    APPLIED("待复核"),
    APPROVED("复核通过，变更已撤销"),
    REJECTED("已驳回，变更回到待生效"),
    /** 撤销还没复核，变更到了原定的生效时间照常生效，申请随之关闭（业务方 2026-12-01 确认，OQ-295）。 */
    CLOSED("变更已生效，申请关闭");

    /** 申请自动关闭时记在复核意见里的话，也写进审计。 */
    public static final String CLOSED_NOTE = "变更已按原定时间生效，撤销申请关闭";

    private final String label;

    ParamCancelStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
