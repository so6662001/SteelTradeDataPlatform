package com.sdp.notify.inbox;

import com.sdp.common.auth.LoginSession;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.paging.KeysetCursor;
import com.sdp.common.paging.KeysetPage;
import com.sdp.notify.NotifyProperties;
import com.sdp.notify.NotifyTime;
import com.sdp.notify.persistence.biz.JdbcNotifyInboxStore;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 站内信：一个人看自己的消息、未读数，把自己的消息标成已读。
 *
 * <p><b>只能动自己的。</b>企业、用户、所在的端都从登录会话里取（平台人员的企业记 0），方法的参数里没有这三样；
 * 别人的消息、自己在另一端的消息，查不到也标不了。同时有上游和下游身份的账号，切换身份以后看到的是另一端的消息。
 *
 * <p>只看最近 sdp.notify.inbox.visible-days 天的消息：更早的不在列表里，也不计入未读数。
 */
public final class NotifyInboxService {

    public static final int DEFAULT_PAGE_SIZE = 20;
    public static final int MAX_PAGE_SIZE = 100;
    /** 一次最多标多少条。 */
    public static final int MAX_MARK_BATCH = 100;

    private static final int MARK_ALL_BATCH = 500;
    private static final int MARK_ALL_MAX_ROUNDS = 20;

    private final JdbcNotifyInboxStore inbox;
    private final Clock clock;
    private final NotifyProperties properties;

    public NotifyInboxService(JdbcNotifyInboxStore inbox, Clock clock, NotifyProperties properties) {
        this.inbox = inbox;
        this.clock = clock;
        this.properties = properties;
    }

    /**
     * 我的消息，新的在前。
     *
     * @param cursor     上一页给的游标；第一页为 null
     * @param limit      一页多少条，1 到 {@value #MAX_PAGE_SIZE}；null 用默认的 {@value #DEFAULT_PAGE_SIZE}
     * @param unreadOnly 只要未读的
     */
    public KeysetPage<InboxMessage> list(LoginSession session, String cursor, Integer limit, boolean unreadOnly) {
        int pageSize = limit == null ? DEFAULT_PAGE_SIZE : limit;
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new BizException(CommonErrorCode.INVALID_FIELD_FORMAT, "一页的条数要在 1 到 " + MAX_PAGE_SIZE + " 之间");
        }
        Owner owner = Owner.of(session);
        Window window = window();
        List<Object> after = cursor == null || cursor.isEmpty() ? null
                : KeysetCursor.decode(cursor, LocalDate.class, Long.class);
        List<JdbcNotifyInboxStore.Row> rows = inbox.list(owner.enterpriseKey(), owner.userId(), owner.side(),
                window.from(), window.to(), after, unreadOnly, JdbcNotifyInboxStore.ORDER.fetchSize(pageSize));
        KeysetPage<JdbcNotifyInboxStore.Row> page = JdbcNotifyInboxStore.ORDER.page(rows, pageSize,
                row -> List.of(row.msgDate(), row.messageId()));
        return new KeysetPage<>(page.items().stream().map(InboxMessage::of).toList(), page.nextCursor());
    }

    /** 我有多少条未读，最多数到 sdp.notify.inbox.unread-cap。 */
    public UnreadCount unreadCount(LoginSession session) {
        Owner owner = Owner.of(session);
        Window window = window();
        int cap = properties.getInbox().getUnreadCap();
        int counted = inbox.countUnread(owner.enterpriseKey(), owner.userId(), owner.side(), window.from(),
                window.to(), cap + 1);
        return new UnreadCount(Math.min(counted, cap), counted > cap);
    }

    /**
     * 把几条消息标成已读。
     *
     * @return 这一次标了几条。不是自己的、已经读过的、不存在的不算，也不报错：
     *         报错会让人能试出别人的消息标识存不存在
     */
    public int markRead(LoginSession session, List<String> messageIds) {
        if (messageIds == null || messageIds.isEmpty() || messageIds.size() > MAX_MARK_BATCH) {
            throw new BizException(CommonErrorCode.INVALID_FIELD_FORMAT,
                    "一次标 1 到 " + MAX_MARK_BATCH + " 条消息");
        }
        Set<InboxMessage.Key> keys = new LinkedHashSet<>();
        for (String messageId : messageIds) {
            Optional<InboxMessage.Key> key = InboxMessage.parse(messageId);
            if (key.isEmpty()) {
                throw new BizException(CommonErrorCode.INVALID_FIELD_FORMAT, "消息标识的写法不对");
            }
            keys.add(key.get());
        }
        Owner owner = Owner.of(session);
        Window window = window();
        LocalDateTime now = NotifyTime.now(clock);
        int marked = 0;
        for (InboxMessage.Key key : keys) {
            if (key.msgDate().isBefore(window.from()) || key.msgDate().isAfter(window.to())) {
                continue;
            }
            if (inbox.markRead(owner.enterpriseKey(), owner.userId(), owner.side(), key.msgDate(), key.messageId(),
                    now)) {
                marked++;
            }
        }
        return marked;
    }

    /**
     * 把我在这一端的未读消息全部标成已读。分批标，一批一个事务。
     *
     * @return 标了几条
     */
    public int markAllRead(LoginSession session) {
        Owner owner = Owner.of(session);
        Window window = window();
        LocalDateTime now = NotifyTime.now(clock);
        int marked = 0;
        for (int round = 0; round < MARK_ALL_MAX_ROUNDS; round++) {
            int changed = inbox.markAllRead(owner.enterpriseKey(), owner.userId(), owner.side(), window.from(),
                    window.to(), now, MARK_ALL_BATCH);
            marked += changed;
            if (changed < MARK_ALL_BATCH) {
                break;
            }
        }
        return marked;
    }

    private Window window() {
        LocalDate today = NotifyTime.today(clock);
        // 结束日多留一天：投递的实例和读的实例时钟可能差一点，跨零点时消息日期会是“明天”
        return new Window(today.minusDays(properties.getInbox().getVisibleDays() - 1L), today.plusDays(1));
    }

    /**
     * 未读数。
     *
     * @param count 未读条数，最多是上限
     * @param more  实际比上限还多
     */
    public record UnreadCount(int count, boolean more) {
    }

    private record Window(LocalDate from, LocalDate to) {
    }

    /** 这个登录会话是谁：站内信按这三样找。 */
    private record Owner(long enterpriseKey, long userId, String side) {

        static Owner of(LoginSession session) {
            if (session == null) {
                throw new BizException(CommonErrorCode.UNAUTHENTICATED);
            }
            Long enterpriseId = session.account().enterpriseId();
            return new Owner(enterpriseId == null ? 0L : enterpriseId, session.account().userId(),
                    session.side().name());
        }
    }
}
