package com.sdp.app.biz.notify;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sdp.app.biz.session.PortalCode;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.common.notify.NotifyLevel;
import com.sdp.notify.template.NotifyTemplateService;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;

/**
 * 一个通知事件和它在各通道上的设置（契约的 NotifyEventSetting）。
 *
 * @param eventCode  事件编码
 * @param portal     发给哪一端的人
 * @param name       事件的名称（PRD 08 第 8 节的写法）
 * @param trigger    什么时候发；给平台人员的事件 PRD 没有写，是空串
 * @param recipients 发给谁（PRD 的写法）
 * @param level      要人注意的程度
 * @param linkPage   点开以后去的页面；没有时不返回
 * @param variables  模板里能用的变量
 * @param channels   能配的通道，各一项
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record NotifyEventSettingView(
        @Schema(requiredMode = RequiredMode.REQUIRED) String eventCode,
        @Schema(requiredMode = RequiredMode.REQUIRED) PortalCode portal,
        @Schema(requiredMode = RequiredMode.REQUIRED) String name,
        @Schema(requiredMode = RequiredMode.REQUIRED) String trigger,
        @Schema(requiredMode = RequiredMode.REQUIRED) String recipients,
        @Schema(requiredMode = RequiredMode.REQUIRED) NotifyLevel level,
        String linkPage,
        @Schema(requiredMode = RequiredMode.REQUIRED) List<NotifyVariableView> variables,
        @Schema(requiredMode = RequiredMode.REQUIRED) List<NotifyChannelSettingView> channels) {

    static NotifyEventSettingView of(NotifyTemplateService.EventSettings settings) {
        NotifyEvent event = settings.event();
        return new NotifyEventSettingView(event.code(), PortalCode.of(event.side()), event.prdName(),
                event.prdTrigger(), event.prdRecipients(), event.level(),
                event.page().isEmpty() ? null : event.page(),
                event.variables().stream().map(NotifyVariableView::of).toList(),
                settings.channels().stream().map(NotifyChannelSettingView::of).toList());
    }
}
