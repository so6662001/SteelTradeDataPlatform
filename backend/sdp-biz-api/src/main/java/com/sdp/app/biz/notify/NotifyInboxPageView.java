package com.sdp.app.biz.notify;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;

/**
 * 站内信的一页（契约的 NotifyInboxPage）。
 *
 * @param items      这一页的消息，新的在前
 * @param nextCursor 取下一页时带上；没有下一页时不返回
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record NotifyInboxPageView(@Schema(requiredMode = RequiredMode.REQUIRED) List<NotifyInboxMessageView> items,
                                  String nextCursor) {
}
