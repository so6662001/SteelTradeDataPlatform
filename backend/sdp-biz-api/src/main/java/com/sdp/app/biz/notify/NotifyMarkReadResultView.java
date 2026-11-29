package com.sdp.app.biz.notify;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;

/**
 * 标已读的结果（契约的 NotifyMarkReadResult）。
 *
 * @param updated 这一次标了几条
 */
public record NotifyMarkReadResultView(@Schema(requiredMode = RequiredMode.REQUIRED) int updated) {
}
