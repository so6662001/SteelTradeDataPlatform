package com.sdp.notify.inbox;

import com.sdp.notify.persistence.biz.JdbcNotifyInboxStore;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 给页面的一条站内信。
 *
 * @param messageId 对外的消息标识，见 {@link #externalId}
 * @param eventCode 通知事件编码
 * @param level     级别：INFO、WARN、ERROR
 * @param title     标题
 * @param body      正文
 * @param linkPage  点开以后去哪个页面（PRD 07 的页面编号）；没有为 null
 * @param read      读过没有
 * @param createdAt 什么时候发的
 * @param readAt    什么时候读的；没读过为 null
 */
public record InboxMessage(String messageId, String eventCode, String level, String title, String body,
                           String linkPage, boolean read, LocalDateTime createdAt, LocalDateTime readAt) {

    private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE;
    private static final Pattern EXTERNAL_ID = Pattern.compile("([0-9]{8})-([1-9][0-9]{0,18})");

    static InboxMessage of(JdbcNotifyInboxStore.Row row) {
        return new InboxMessage(externalId(row.msgDate(), row.messageId()), row.eventCode(), row.level(),
                row.title(), row.body(), row.linkPage().isEmpty() ? null : row.linkPage(), row.read(),
                row.createdAt(), row.readAt());
    }

    /**
     * 对外的消息标识：消息日期加消息标识，例如 20261129-7300000000000001。带着日期，是因为站内信按月分区，
     * 按标识找一条消息要先知道它在哪个月。对页面来说它就是一个不透明的字符串。
     */
    static String externalId(LocalDate msgDate, long messageId) {
        return DAY.format(msgDate) + "-" + messageId;
    }

    /** 拆开对外的消息标识；写法不对为空。 */
    static Optional<Key> parse(String externalId) {
        if (externalId == null) {
            return Optional.empty();
        }
        Matcher matcher = EXTERNAL_ID.matcher(externalId);
        if (!matcher.matches()) {
            return Optional.empty();
        }
        try {
            return Optional.of(new Key(LocalDate.parse(matcher.group(1), DAY), Long.parseLong(matcher.group(2))));
        } catch (DateTimeParseException | NumberFormatException e) {
            return Optional.empty();
        }
    }

    record Key(LocalDate msgDate, long messageId) {
    }
}
