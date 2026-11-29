package com.sdp.app.biz.notify;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * 恢复默认的请求（契约的 NotifyResetTemplateRequest）。
 *
 * @param expectedVersion 页面上看到的版本号
 */
public record NotifyResetTemplateRequest(@NotNull @Min(0) Integer expectedVersion) {
}
