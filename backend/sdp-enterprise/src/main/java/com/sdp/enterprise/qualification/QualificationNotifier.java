package com.sdp.enterprise.qualification;

import com.sdp.common.notify.NotificationPublisher;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 资格认证要发的通知（PRD 08 第 8 节）。都在业务库事务里发布，和状态变更一起成败。
 *
 * <ul>
 *   <li>申请进入待初审、待复核 → 给运营的“待审核：资格初审、资格复核”；</li>
 *   <li>审核有了结论 → 给企业管理员的“资格审核结果：通过、驳回、要求补充”；</li>
 *   <li>到期前、暂停、撤销 → 给企业管理员的“资格即将到期、已暂停、已撤销”。</li>
 * </ul>
 *
 * <p>通知事件登记的词表里没有“已到期”“已恢复”，这两种变化不发通知。应用里没有通知组件时只写日志，不拦业务。
 */
public class QualificationNotifier {

    static final String RESULT_PASS = "通过";
    static final String RESULT_REJECT = "驳回";
    static final String RESULT_SUPPLEMENT = "要求补充";
    static final String STATUS_EXPIRING = "即将到期";
    static final String STATUS_SUSPENDED = "已暂停";
    static final String STATUS_REVOKED = "已撤销";

    private static final Logger log = LoggerFactory.getLogger(QualificationNotifier.class);
    private static final String ITEM_FIRST = "资格初审";
    private static final String ITEM_SECOND = "资格复核";

    private final NotificationPublisher publisher;

    /** @param publisher 通知组件的发布入口；应用里没有就传 null */
    public QualificationNotifier(NotificationPublisher publisher) {
        this.publisher = publisher;
    }

    /** 申请进入了待初审。application 是变更以后的样子。 */
    public void pendingFirstReview(QualificationApplication application) {
        publish(NotificationRequest.of(NotifyEvent.OP_PENDING_REVIEW).dedupKey(key(application, "first"))
                .variable("item", ITEM_FIRST).build());
    }

    /** 申请进入了待复核。application 是变更以后的样子。 */
    public void pendingSecondReview(QualificationApplication application) {
        publish(NotificationRequest.of(NotifyEvent.OP_PENDING_REVIEW).dedupKey(key(application, "second"))
                .variable("item", ITEM_SECOND).build());
    }

    /**
     * 审核有了要告诉企业的结论。application 是变更以后的样子。
     *
     * @param result 通过、驳回、要求补充之一
     */
    public void reviewResult(QualificationApplication application, String result) {
        publish(NotificationRequest.of(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT)
                .enterprise(application.enterpriseId()).dedupKey(key(application, "result"))
                .variable("result", result).build());
    }

    /** 资格被暂停、被撤销。qualification 是变更以后的样子。 */
    public void statusChanged(MillQualification qualification, String status) {
        publish(NotificationRequest.of(NotifyEvent.UP_QUALIFICATION_STATUS_CHANGED)
                .enterprise(qualification.enterpriseId())
                .dedupKey("qualification-" + qualification.qualificationId() + "-status-"
                        + qualification.statusVersion())
                .variable("status", status).build());
    }

    /** 资格即将到期。同一个有效期、同一档提醒只算一次。 */
    public void expiring(MillQualification qualification, int days) {
        publish(NotificationRequest.of(NotifyEvent.UP_QUALIFICATION_STATUS_CHANGED)
                .enterprise(qualification.enterpriseId())
                .dedupKey("qualification-" + qualification.qualificationId() + "-expiring-"
                        + qualification.validTo() + "-" + days)
                .variable("status", STATUS_EXPIRING).build());
    }

    /** 审核结论在通知里的说法，要在通知事件登记的词表里。退回初审是运营内部的事，不告诉企业。 */
    static String resultWord(ReviewResult result) {
        return switch (result) {
            case PASS -> RESULT_PASS;
            case REJECT -> RESULT_REJECT;
            case SUPPLEMENT -> RESULT_SUPPLEMENT;
            case RETURN -> null;
        };
    }

    /** 幂等键带状态版本号：同一次变更重复发布只算一次，下一次变更是新的一条。 */
    private static String key(QualificationApplication application, String what) {
        return "qualification-app-" + application.applicationId() + "-" + what + "-" + application.statusVersion();
    }

    private void publish(NotificationRequest request) {
        if (publisher == null) {
            log.info("应用里没有通知组件，这条通知没有发出。{}", request);
            return;
        }
        publisher.publish(request);
    }
}
