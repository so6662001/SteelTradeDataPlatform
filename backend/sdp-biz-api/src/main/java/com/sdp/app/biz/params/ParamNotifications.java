package com.sdp.app.biz.params;

import com.sdp.common.notify.NotificationPublisher;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.common.params.event.ParamNotice;
import com.sdp.common.params.event.ParamNoticeHandler;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * 把参数与规则变更的通知接到通知组件上（PRD 08 第 8 节）：
 * <ul>
 *   <li>提交了须复核的变更：8.3“参数变更待复核”，发给安全审计员，一条；</li>
 *   <li>要公告的变更进入待生效：8.2“披露参数将调整”，发给全部下游企业的企业管理员，一家企业一条。</li>
 * </ul>
 *
 * <p>参数中心保证“至少调一次”（没正常返回的下一轮再调），这里保证重复调不会多发：幂等键只和变更有关，
 * 发生日期用通知自带的那一天，所以重发的和第一次发的是通知组件眼里的同一件事。
 * 给全部下游企业的那一种分批发布，一批一个事务；发到一半出错，已经发布的不撤，下一轮整个重来，前面那些被去重。
 *
 * <p>通知里只有生效日期，不带参数的名称和取值。
 */
@Component
public class ParamNotifications implements ParamNoticeHandler {

    /** 8.3 那一行里的三种情况之一，要和通知事件登记的取值一字不差。 */
    static final String REVIEW_ITEM = "参数变更待复核";

    private static final Logger log = LoggerFactory.getLogger(ParamNotifications.class);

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
            case REVIEW_PENDING -> reviewPending(notice);
            case ANNOUNCEMENT -> announce(notice);
            default -> throw new IllegalStateException("不认识的通知种类：" + notice.kind());
        }
    }

    private void reviewPending(ParamNotice notice) {
        publisher.getObject().publish(NotificationRequest.of(NotifyEvent.OP_SECURITY_REVIEW_PENDING)
                .dedupKey("param-review-" + notice.changeId())
                .occurredOn(notice.raisedOn())
                .variable("item", REVIEW_ITEM)
                .build());
    }

    private void announce(ParamNotice notice) {
        if (notice.effectiveAt() == null) {
            throw new IllegalStateException("待生效的变更没有生效时间：" + notice.changeNo());
        }
        String effectiveDate = notice.effectiveAt().toLocalDate().toString();
        String dedupKey = "param-announce-" + notice.changeId();
        NotificationPublisher target = publisher.getObject();
        AtomicInteger total = new AtomicInteger();
        audience.getObject().forEachBatch(NotificationPublisher.MAX_BATCH, enterpriseIds -> {
            target.publishAll(enterpriseIds.stream()
                    .map(enterpriseId -> NotificationRequest.of(NotifyEvent.DN_DISCLOSURE_PARAM_NOTICE)
                            .enterprise(enterpriseId)
                            .dedupKey(dedupKey)
                            .occurredOn(notice.raisedOn())
                            .variable("effectiveDate", effectiveDate)
                            .build())
                    .toList());
            total.addAndGet(enterpriseIds.size());
        });
        log.info("变更 {} 的生效前公告已发布给 {} 家下游企业", notice.changeNo(), total.get());
    }
}
