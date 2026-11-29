package com.sdp.common.notify;

import com.sdp.common.context.PortalSide;
import com.sdp.common.error.BizException;
import java.time.LocalDate;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * 要发布的一个通知事件。用 {@link #of(NotifyEvent)} 开始写：
 *
 * <pre>
 * NotificationRequest.of(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT)
 *         .enterprise(enterpriseId)
 *         .dedupKey("qual-" + applicationId + "-review")
 *         .variable("result", "通过")
 *         .build();
 * </pre>
 *
 * 内容在 {@code build()} 时就检查，不合规抛 {@link NotifyErrorCode#PUBLISH_REJECTED}。
 *
 * @param event            哪个通知事件
 * @param enterpriseId     接收企业。给平台人员的事件没有接收企业，为 null；发给联系人的事件是替哪家企业发的，平台发起的为 null
 * @param dedupKey         幂等键，1 到 64 个字符，只有字母、数字和 _ . : -
 * @param occurredOn       事情发生的日期，也是去重的范围；不给就是发布当天
 * @param variables        变量，要和事件登记的一个不多、一个不少
 * @param recipientUserIds 发布方指定的接收人。事件的接收人是“发布方指定的用户”时必填；是“联系人”时和手机号二选一；按角色找的事件不许给
 * @param externalMobile   还没有注册的联系人的手机号，11 位。只有发给联系人的事件能给
 */
public record NotificationRequest(NotifyEvent event, Long enterpriseId, String dedupKey, LocalDate occurredOn,
                                  Map<String, String> variables, Set<Long> recipientUserIds,
                                  String externalMobile) {

    /** 一个事件最多指定多少个接收人。 */
    public static final int MAX_SPECIFIED_USERS = 100;

    public NotificationRequest {
        if (event == null) {
            throw rejected("没有写明是哪个通知事件");
        }
        variables = variables == null ? Map.of() : Collections.unmodifiableMap(new TreeMap<>(variables));
        recipientUserIds = recipientUserIds == null ? Set.of()
                : Collections.unmodifiableSet(new TreeSet<>(recipientUserIds));
        if (dedupKey == null || !NotifyContentRules.DEDUP_KEY.matcher(dedupKey).matches()) {
            throw rejected("幂等键要有 1 到 64 个字符，只有字母、数字和 _ . : -");
        }
        boolean platform = event.side() == PortalSide.PLATFORM;
        boolean contact = event.recipientKind() == NotifyRecipientKind.CONTACT;
        if (enterpriseId != null && enterpriseId <= 0) {
            throw rejected("接收企业的标识必须是正数");
        }
        if (platform && enterpriseId != null) {
            throw rejected("给平台人员的事件没有接收企业");
        }
        if (!platform && !contact && enterpriseId == null) {
            throw rejected("没有写明接收企业");
        }
        for (Long userId : recipientUserIds) {
            if (userId == null || userId <= 0) {
                throw rejected("指定的接收人标识必须是正数");
            }
        }
        if (recipientUserIds.size() > MAX_SPECIFIED_USERS) {
            throw rejected("一个事件最多指定 " + MAX_SPECIFIED_USERS + " 个接收人");
        }
        switch (event.recipientKind()) {
            case ROLES:
                if (!recipientUserIds.isEmpty() || externalMobile != null) {
                    throw rejected("这个事件按角色找接收人，不能指定接收人");
                }
                break;
            case SPECIFIED_USERS:
                if (recipientUserIds.isEmpty() || externalMobile != null) {
                    throw rejected("这个事件要由发布方指定接收的用户");
                }
                break;
            default:
                if (recipientUserIds.isEmpty() == (externalMobile == null)) {
                    throw rejected("发给联系人的事件要么指定已注册的用户，要么给未注册联系人的手机号，二选一");
                }
                if (!recipientUserIds.isEmpty() && enterpriseId == null) {
                    throw rejected("指定已注册的用户时要写明他所在的企业");
                }
                break;
        }
        if (externalMobile != null && !externalMobile.matches("1[0-9]{10}")) {
            throw rejected("手机号不是 11 位的写法");
        }
        NotifyContentRules.checkVariables(event, variables).ifPresent(problem -> {
            throw rejected(problem);
        });
    }

    public static Builder of(NotifyEvent event) {
        return new Builder(event);
    }

    /** 接收企业在库里记的值：没有接收企业的记 0。 */
    public long enterpriseKey() {
        return enterpriseId == null ? 0L : enterpriseId;
    }

    /** 变量和手机号不进日志。 */
    @Override
    public String toString() {
        return "NotificationRequest[" + event + ", enterpriseId=" + enterpriseId + ", dedupKey=" + dedupKey + "]";
    }

    /** 说明只进日志和异常，不返回给页面：对外的提示是错误码的固定提示。 */
    private static BizException rejected(String problem) {
        return new BizException(NotifyErrorCode.PUBLISH_REJECTED, NotifyErrorCode.PUBLISH_REJECTED.message(),
                new IllegalArgumentException(problem));
    }

    public static final class Builder {

        private final NotifyEvent event;
        private Long enterpriseId;
        private String dedupKey;
        private LocalDate occurredOn;
        private final Map<String, String> variables = new LinkedHashMap<>();
        private final Set<Long> recipientUserIds = new LinkedHashSet<>();
        private String externalMobile;

        private Builder(NotifyEvent event) {
            this.event = event;
        }

        /** 接收企业。给平台人员的事件不用写。 */
        public Builder enterprise(long enterpriseId) {
            this.enterpriseId = enterpriseId;
            return this;
        }

        public Builder dedupKey(String dedupKey) {
            this.dedupKey = dedupKey;
            return this;
        }

        public Builder occurredOn(LocalDate occurredOn) {
            this.occurredOn = occurredOn;
            return this;
        }

        public Builder variable(String name, String value) {
            this.variables.put(name, value);
            return this;
        }

        /** 指定一个已注册的接收人（提交人、订阅人、推送设置里选的人、已注册的联系人）。可以调多次。 */
        public Builder toUser(long userId) {
            this.recipientUserIds.add(userId);
            return this;
        }

        /** 发给还没有注册的联系人。 */
        public Builder toMobile(String mobile) {
            this.externalMobile = mobile;
            return this;
        }

        public NotificationRequest build() {
            return new NotificationRequest(event, enterpriseId, dedupKey, occurredOn, variables, recipientUserIds,
                    externalMobile);
        }
    }
}
