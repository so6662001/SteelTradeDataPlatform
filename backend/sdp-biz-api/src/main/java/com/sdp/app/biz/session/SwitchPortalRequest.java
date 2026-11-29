package com.sdp.app.biz.session;

import jakarta.validation.constraints.NotNull;

/**
 * 切换身份的请求（契约的 SwitchPortalRequest）。只有“要切到哪一端”，企业和用户从登录态来。
 */
public record SwitchPortalRequest(@NotNull PortalCode portal) {
}
