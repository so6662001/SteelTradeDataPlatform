package com.sdp.ports.identity;

/**
 * 【临时】上游企业在本板块里的三项状态，给“当前会话”接口在业务表建出来之前用。
 *
 * @param qualStatus    厂家资格状态的编码（none、wait1、more、wait2、rejected、ok、paused、expired、revoked）
 * @param hasSteelQual  有没有钢材大类的资格
 * @param priceGateOpen 价格闸口是否已经对这家企业开启
 * @see ProvisionalUpstreamProfileSource
 */
public record ProvisionalUpstreamProfile(String qualStatus, boolean hasSteelQual, boolean priceGateOpen) {
}
