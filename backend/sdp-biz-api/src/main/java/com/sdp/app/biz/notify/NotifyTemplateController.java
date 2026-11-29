package com.sdp.app.biz.notify;

import com.sdp.common.api.ApiResponse;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.LoginSession;
import com.sdp.common.auth.RequirePermission;
import com.sdp.notify.template.NotifyTemplateService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 平台运营后台配置通知模板和通道（OP-12）。
 *
 * <p>权限点用的是 PRD 01 第 3.4 节矩阵里“运营工作台”那一行（矩阵里没有单独的“通知模板”一行，不另加权限点）。
 * 那一行六个平台角色都能进，所以服务里再收紧到运营和超级管理员两个角色（{@link NotifyTemplateService}），看和改都是。
 */
@RestController
@Tag(name = "notify")
public class NotifyTemplateController {

    private final NotifyTemplateService templates;

    public NotifyTemplateController(NotifyTemplateService templates) {
        this.templates = templates;
    }

    @RequirePermission(feature = Feature.OP_WORKBENCH, level = AccessLevel.OPERATE)
    @GetMapping("/api/biz/admin/notify/events")
    @Operation(operationId = "listNotifyEvents", summary = "通知事件和它们的模板、通道设置")
    public ApiResponse<NotifyEventListView> listNotifyEvents(@Parameter(hidden = true) LoginSession session) {
        return ApiResponse.ok(new NotifyEventListView(
                templates.list(session).stream().map(NotifyEventSettingView::of).toList()));
    }

    @RequirePermission(feature = Feature.OP_WORKBENCH, level = AccessLevel.OPERATE)
    @PutMapping("/api/biz/admin/notify/events/{eventCode}/channels/{channel}")
    @Operation(operationId = "saveNotifyTemplate", summary = "保存一个通知事件在一个通道上的模板和开关")
    public ApiResponse<NotifyChannelSettingView> saveNotifyTemplate(@Parameter(hidden = true) LoginSession session,
            @PathVariable("eventCode") String eventCode, @PathVariable("channel") String channel,
            @Valid @RequestBody NotifySaveTemplateRequest request) {
        return ApiResponse.ok(NotifyChannelSettingView.of(templates.save(session, eventCode, channel,
                request.enabled(), request.title(), request.body(), request.channelTemplateCode(),
                request.expectedVersion())));
    }

    @RequirePermission(feature = Feature.OP_WORKBENCH, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/notify/events/{eventCode}/channels/{channel}/reset")
    @Operation(operationId = "resetNotifyTemplate", summary = "把一个通知事件在一个通道上的设置恢复成默认")
    public ApiResponse<NotifyChannelSettingView> resetNotifyTemplate(@Parameter(hidden = true) LoginSession session,
            @PathVariable("eventCode") String eventCode, @PathVariable("channel") String channel,
            @Valid @RequestBody NotifyResetTemplateRequest request) {
        return ApiResponse.ok(NotifyChannelSettingView.of(templates.reset(session, eventCode, channel,
                request.expectedVersion())));
    }
}
