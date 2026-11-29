package com.sdp.app.biz.notify;

import jakarta.validation.constraints.NotNull;
import java.util.List;

/**
 * 标已读的请求（契约的 NotifyMarkReadRequest）。只有消息标识；是谁的消息从登录态来。
 *
 * @param messageIds 消息标识，1 到 100 个
 */
public record NotifyMarkReadRequest(@NotNull List<String> messageIds) {
}
