package com.sdp.app.biz.params;

import com.sdp.common.notify.NotificationPublisher;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyContentRules;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.common.params.event.ParamNotice;
import com.sdp.common.params.event.ParamNoticeHandler;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * 把参数与规则变更的通知接到通知组件上（PRD 08 第 8 节）：
 * <ul>
 *   <li>提交了须复核的变更：8.3“参数变更待复核”，发给安全审计员，一条；</li>
 *   <li>有人申请在生效前撤销一条须复核的变更：沿用 8.3 那一行，内容写明是撤销申请，发给安全审计员，一条；</li>
 *   <li>开着提前公告的变更到了公告的发出日：8.2“披露参数将调整”，发给全部下游企业的企业管理员，一家企业一条；</li>
 *   <li>关闭了提前公告的变更已经生效：8.2“披露参数已调整（未提前公告）”，一家企业一条；</li>
 *   <li>已经发过公告的变更在生效前撤销了：8.2“披露参数调整公告作废”，一家企业一条。</li>
 * </ul>
 *
 * <p>参数中心保证“至少调一次”（没正常返回的下一轮再调），这里保证重复调不会多发：幂等键只和变更有关
 * （撤销申请可以先后提几次，键里带上这一次申请的时刻），发生日期用通知自带的那一天，
 * 所以重发的和第一次发的是通知组件眼里的同一件事。
 * 给全部下游企业的三种分批发布，一批一个事务；发到一半出错，已经发布的不撤，下一轮整个重来，前面那些被去重。
 *
 * <p>通知里不带参数的取值。公告和生效时的通知只有日期；公告作废的通知另带原公告说的是哪一项（参数的名称）。
 */
@Component
public class ParamNotifications implements ParamNoticeHandler {

    /** 8.3 那一行里的情况，要和通知事件登记的取值一字不差。 */
    static final String REVIEW_ITEM = "参数变更待复核";
    static final String CANCEL_REVIEW_ITEM = "参数变更的撤销申请待复核";
    /** 公告作废的通知里说不出是哪一项时用的说法。 */
    static final String VOID_ITEM_FALLBACK = "披露参数";
    /** 变更单上几项的名称用顿号连着；太长的时候截到最后一个完整的名称，后面接这个字。 */
    static final String VOID_ITEM_SEPARATOR = "、";
    static final String VOID_ITEM_MORE = "等";

    private static final Logger log = LoggerFactory.getLogger(ParamNotifications.class);
    private static final DateTimeFormatter RAISED_AT = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");

    private final ObjectProvider<NotificationPublisher> publisher;
    private final ObjectProvider<DownstreamAudience> audience;

    public ParamNotifications(ObjectProvider<NotificationPublisher> publisher,
            ObjectProvider<DownstreamAudience> audience) {
        this.publisher = publisher;
        this.audience = audience;
    }

    @Override
    public void handle(ParamNotice notice) {
        switch (notice.kind()) {
            case REVIEW_PENDING -> toAuditors(notice, "param-review-" + notice.changeId(), REVIEW_ITEM);
            case CANCEL_REVIEW_PENDING -> cancelReviewPending(notice);
            case ANNOUNCEMENT -> toDownstream(notice, NotifyEvent.DN_DISCLOSURE_PARAM_NOTICE,
                    "param-announce-" + notice.changeId(), Map.of("effectiveDate", effectiveDate(notice)));
            case EFFECTIVE_NOTICE -> toDownstream(notice, NotifyEvent.DN_DISCLOSURE_PARAM_CHANGED,
                    "param-effective-" + notice.changeId(), Map.of("effectiveDate", activatedDate(notice)));
            case ANNOUNCE_VOID -> toDownstream(notice, NotifyEvent.DN_DISCLOSURE_PARAM_NOTICE_VOID,
                    "param-announce-void-" + notice.changeId(),
                    Map.of("item", voidItem(notice.objectName()), "effectiveDate", effectiveDate(notice)));
            default -> throw new IllegalStateException("不认识的通知种类：" + notice.kind());
        }
    }

    /** 同一条变更可以先后申请几次撤销（驳回以后再申请），每一次都要通知：幂等键带上这一次申请的时刻。 */
    private void cancelReviewPending(ParamNotice notice) {
        if (notice.raisedAt() == null) {
            throw new IllegalStateException("撤销申请没有申请的时刻：" + notice.changeNo());
        }
        toAuditors(notice, "param-cancel-review-" + notice.changeId() + "-" + notice.raisedAt().format(RAISED_AT),
                CANCEL_REVIEW_ITEM);
    }

    private void toAuditors(ParamNotice notice, String dedupKey, String item) {
        publisher.getObject().publish(NotificationRequest.of(NotifyEvent.OP_SECURITY_REVIEW_PENDING)
                .dedupKey(dedupKey)
                .occurredOn(notice.raisedOn())
                .variable("item", item)
                .build());
    }

    /** 原定的生效日期。要公告的变更、发过公告的变更一定有生效时间；万一没有，不发一条没有日期的通知。 */
    private static String effectiveDate(ParamNotice notice) {
        if (notice.effectiveAt() == null) {
            throw new IllegalStateException("变更没有生效时间：" + notice.changeNo());
        }
        return notice.effectiveAt().toLocalDate().toString();
    }

    /** 实际生效的那一天：生效时通知自带的发生日期就是它。 */
    private static String activatedDate(ParamNotice notice) {
        LocalDate date = notice.raisedOn();
        if (date == null) {
            throw new IllegalStateException("已生效的变更没有生效的日期：" + notice.changeNo());
        }
        return date.toString();
    }

    /**
     * 公告作废的通知里“原公告说的是哪一项”。通知组件里名称最长 64 个字符：超过的截到最后一个完整的名称、后面接“等”；
     * 连一个完整的名称都放不下、或者没有名称的，说“披露参数”。
     */
    static String voidItem(String objectName) {
        if (objectName == null || objectName.isBlank()) {
            return VOID_ITEM_FALLBACK;
        }
        String name = objectName.strip();
        if (name.length() <= NotifyContentRules.MAX_NAME_LENGTH) {
            return name;
        }
        int room = NotifyContentRules.MAX_NAME_LENGTH - VOID_ITEM_MORE.length();
        int cut = name.lastIndexOf(VOID_ITEM_SEPARATOR, room);
        return cut <= 0 ? VOID_ITEM_FALLBACK : name.substring(0, cut) + VOID_ITEM_MORE;
    }

    private void toDownstream(ParamNotice notice, NotifyEvent event, String dedupKey, Map<String, String> variables) {
        NotificationPublisher target = publisher.getObject();
        AtomicInteger total = new AtomicInteger();
        audience.getObject().forEachBatch(NotificationPublisher.MAX_BATCH, enterpriseIds -> {
            target.publishAll(enterpriseIds.stream()
                    .map(enterpriseId -> {
                        NotificationRequest.Builder request = NotificationRequest.of(event)
                                .enterprise(enterpriseId)
                                .dedupKey(dedupKey)
                                .occurredOn(notice.raisedOn());
                        variables.forEach(request::variable);
                        return request.build();
                    })
                    .toList());
            total.addAndGet(enterpriseIds.size());
        });
        log.info("变更 {} 的{}通知已发布给 {} 家下游企业", notice.changeNo(), notice.kind().label(), total.get());
    }
}
