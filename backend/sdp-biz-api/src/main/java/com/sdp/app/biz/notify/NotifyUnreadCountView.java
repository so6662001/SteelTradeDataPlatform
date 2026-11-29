package com.sdp.app.biz.notify;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;

/**
 * 未读数（契约的 NotifyUnreadCount）。
 *
 * @param count 未读条数，最多数到上限
 * @param more  实际比 count 还多
 */
public record NotifyUnreadCountView(@Schema(requiredMode = RequiredMode.REQUIRED) int count,
                                    @Schema(requiredMode = RequiredMode.REQUIRED) boolean more) {
}
