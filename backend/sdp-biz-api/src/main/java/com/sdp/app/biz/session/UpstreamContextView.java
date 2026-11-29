package com.sdp.app.biz.session;

/**
 * 上游身份才有的会话内容（契约的 UpstreamContext）。
 *
 * @param qualStatus    厂家资格的状态
 * @param hasSteelQual  资格大类里有没有钢材
 * @param priceGateOpen 上游价格功能闸口是否已开放
 */
public record UpstreamContextView(QualStatus qualStatus, boolean hasSteelQual, boolean priceGateOpen) {

    /** 什么都不知道时的取值：未申请、没有钢材、闸口关闭。 */
    public static UpstreamContextView mostRestrictive() {
        return new UpstreamContextView(QualStatus.NONE, false, false);
    }
}
