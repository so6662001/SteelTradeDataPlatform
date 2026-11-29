package com.sdp.app.biz.notify;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sdp.common.notify.NotifyLevel;
import com.sdp.notify.NotifyTime;
import com.sdp.notify.inbox.InboxMessage;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.time.OffsetDateTime;

/**
 * 一条站内信（契约的 NotifyInboxMessage）。
 *
 * @param messageId 消息标识，标已读时原样带回来
 * @param eventCode 通知事件编码
 * @param level     要人注意的程度
 * @param title     标题
 * @param body      正文
 * @param linkPage  点开以后去的页面；没有时不返回
 * @param read      读过没有
 * @param createdAt 什么时候发的
 * @param readAt    什么时候读的；没读过时不返回
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record NotifyInboxMessageView(
        @Schema(requiredMode = RequiredMode.REQUIRED) String messageId,
        @Schema(requiredMode = RequiredMode.REQUIRED) String eventCode,
        @Schema(requiredMode = RequiredMode.REQUIRED) NotifyLevel level,
        @Schema(requiredMode = RequiredMode.REQUIRED) String title,
        @Schema(requiredMode = RequiredMode.REQUIRED) String body,
        String linkPage,
        @Schema(requiredMode = RequiredMode.REQUIRED) boolean read,
        @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime createdAt,
        OffsetDateTime readAt) {

    static NotifyInboxMessageView of(InboxMessage message) {
        return new NotifyInboxMessageView(message.messageId(), message.eventCode(), levelOf(message.level()),
                message.title(), message.body(), message.linkPage(), message.read(),
                message.createdAt().atZone(NotifyTime.ZONE).toOffsetDateTime(),
                message.readAt() == null ? null : message.readAt().atZone(NotifyTime.ZONE).toOffsetDateTime());
    }

    /** 库里存的是投递那时候的级别。认不出来的（以后改了枚举）按知会显示，不让整页出错。 */
    private static NotifyLevel levelOf(String level) {
        for (NotifyLevel value : NotifyLevel.values()) {
            if (value.name().equals(level)) {
                return value;
            }
        }
        return NotifyLevel.INFO;
    }
}
