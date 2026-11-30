package com.sdp.enterprise.admission;

import com.sdp.common.notify.NotificationPublisher;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 准入要发的三种通知（PRD 08 第 8 节）。都在业务库事务里发布，和申请的状态变更一起成败。
 *
 * <ul>
 *   <li>申请进入待审核 → 给运营的“待审核：准入”；</li>
 *   <li>审核有了结论 → 给企业管理员的“准入审核结果”；</li>
 *   <li>登记意向的企业申报的大类开始受理 → 给登记的联系人（提交申请的人）的“受理范围扩大，可以接入”。</li>
 * </ul>
 *
 * <p>应用里没有通知组件时只写日志，不拦业务。
 */
public class AdmissionNotifier {

    private static final Logger log = LoggerFactory.getLogger(AdmissionNotifier.class);

    private static final String ITEM_ADMISSION = "准入";

    private final NotificationPublisher publisher;

    /** @param publisher 通知组件的发布入口；应用里没有就传 null */
    public AdmissionNotifier(NotificationPublisher publisher) {
        this.publisher = publisher;
    }

    /** 申请进入了待审核。application 是变更以后的样子。 */
    public void pendingReview(AdmissionApplication application) {
        publish(NotificationRequest.of(NotifyEvent.OP_PENDING_REVIEW)
                .dedupKey(key(application, "pending"))
                .variable("item", ITEM_ADMISSION).build());
    }

    /** 审核有了结论。application 是变更以后的样子。 */
    public void reviewResult(AdmissionApplication application, AdmissionConclusion conclusion) {
        publish(NotificationRequest.of(NotifyEvent.DN_ADMISSION_REVIEW_RESULT)
                .enterprise(application.enterpriseId())
                .dedupKey(key(application, "review"))
                .variable("item", ITEM_ADMISSION)
                .variable("result", resultWord(conclusion)).build());
    }

    /** 登记意向的企业申报的大类开始受理了，通知登记的联系人可以重新提交。 */
    public void scopeOpened(AdmissionApplication application) {
        publish(NotificationRequest.of(NotifyEvent.DN_ACCEPTANCE_SCOPE_OPENED)
                .enterprise(application.enterpriseId())
                .toUser(application.submittedBy())
                .dedupKey(key(application, "scope")).build());
    }

    /** 审核结果在通知里的说法，要在通知事件登记的词表里。 */
    static String resultWord(AdmissionConclusion conclusion) {
        return switch (conclusion) {
            case APPROVE -> "通过";
            case RETURN -> "要求补充";
            case REGISTER_INTENT -> "登记意向";
            case DEFER -> "暂缓";
        };
    }

    /** 幂等键带状态版本号：同一次状态变更重复发布只算一次，下一次变更是新的一条。 */
    private static String key(AdmissionApplication application, String what) {
        return "admission-" + application.applicationId() + "-" + what + "-" + application.statusVersion();
    }

    private void publish(NotificationRequest request) {
        if (publisher == null) {
            log.info("应用里没有通知组件，这条通知没有发出。{}", request);
            return;
        }
        publisher.publish(request);
    }
}
