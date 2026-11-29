package com.sdp.app.biz.notify;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;

/**
 * 全部通知事件和它们的设置（契约的 NotifyEventList）。
 *
 * @param events 按 PRD 08 第 8 节的先后
 */
public record NotifyEventListView(@Schema(requiredMode = RequiredMode.REQUIRED) List<NotifyEventSettingView> events) {
}
