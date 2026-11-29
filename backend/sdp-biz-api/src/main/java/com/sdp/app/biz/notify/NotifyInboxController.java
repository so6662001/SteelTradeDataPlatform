package com.sdp.app.biz.notify;

import com.sdp.common.api.ApiResponse;
import com.sdp.common.auth.LoginSession;
import com.sdp.common.auth.RequireLogin;
import com.sdp.common.paging.KeysetPage;
import com.sdp.notify.inbox.InboxMessage;
import com.sdp.notify.inbox.NotifyInboxService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 站内信：三个端的人看自己的、数未读、标已读。
 *
 * <p>只要登录：站内信是发给这个人的，和他有哪个功能的权限无关。是谁、哪家企业、在哪一端都从登录会话来
 * （{@link NotifyInboxService}），请求里没有这些参数，所以看不到别人的，也看不到自己在另一端的。
 */
@RestController
@Tag(name = "notify")
public class NotifyInboxController {

    private final NotifyInboxService inbox;

    public NotifyInboxController(NotifyInboxService inbox) {
        this.inbox = inbox;
    }

    @RequireLogin
    @GetMapping("/api/biz/notify/inbox")
    @Operation(operationId = "listNotifyInbox", summary = "我的站内信")
    public ApiResponse<NotifyInboxPageView> listNotifyInbox(@Parameter(hidden = true) LoginSession session,
            @RequestParam(name = "cursor", required = false) String cursor,
            @RequestParam(name = "limit", required = false) Integer limit,
            @RequestParam(name = "unreadOnly", required = false) Boolean unreadOnly) {
        KeysetPage<InboxMessage> page = inbox.list(session, cursor, limit, Boolean.TRUE.equals(unreadOnly));
        return ApiResponse.ok(new NotifyInboxPageView(
                page.items().stream().map(NotifyInboxMessageView::of).toList(), page.nextCursor()));
    }

    @RequireLogin
    @GetMapping("/api/biz/notify/inbox/unread-count")
    @Operation(operationId = "getNotifyInboxUnreadCount", summary = "我有多少条未读的站内信")
    public ApiResponse<NotifyUnreadCountView> getNotifyInboxUnreadCount(
            @Parameter(hidden = true) LoginSession session) {
        NotifyInboxService.UnreadCount unread = inbox.unreadCount(session);
        return ApiResponse.ok(new NotifyUnreadCountView(unread.count(), unread.more()));
    }

    @RequireLogin
    @PostMapping("/api/biz/notify/inbox/read")
    @Operation(operationId = "markNotifyInboxRead", summary = "把几条站内信标成已读")
    public ApiResponse<NotifyMarkReadResultView> markNotifyInboxRead(@Parameter(hidden = true) LoginSession session,
            @Valid @RequestBody NotifyMarkReadRequest request) {
        return ApiResponse.ok(new NotifyMarkReadResultView(inbox.markRead(session, request.messageIds())));
    }

    @RequireLogin
    @PostMapping("/api/biz/notify/inbox/read-all")
    @Operation(operationId = "markAllNotifyInboxRead", summary = "把我的站内信全部标成已读")
    public ApiResponse<NotifyMarkReadResultView> markAllNotifyInboxRead(
            @Parameter(hidden = true) LoginSession session) {
        return ApiResponse.ok(new NotifyMarkReadResultView(inbox.markAllRead(session)));
    }
}
