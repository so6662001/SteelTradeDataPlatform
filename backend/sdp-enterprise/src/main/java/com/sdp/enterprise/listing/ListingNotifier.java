package com.sdp.enterprise.listing;

import com.sdp.common.notify.NotificationPublisher;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 上架和申报核对要发的三种通知（PRD 08 第 8 节）。都在业务库事务里发布，和状态变更一起成败。
 *
 * <ul>
 *   <li>上架申请进入待审核 → 给运营的“待审核：上架”；</li>
 *   <li>上架审核有了结论 → 给企业管理员的“上架审核结果”；</li>
 *   <li>运营提醒企业核对申报 → 给企业管理员的“经营大类申报与上传数据不符”。</li>
 * </ul>
 *
 * <p>运营把企业从名录下架、企业退出时自动下架，PRD 08 第 8 节没有对应的通知事件，这里不发；
 * 这两种情况有变更记录和领域事件（{@link ListingEventListener}）。应用里没有通知组件时只写日志，不拦业务。
 */
public class ListingNotifier {

    private static final Logger log = LoggerFactory.getLogger(ListingNotifier.class);
    private static final String ITEM_LISTING = "上架";

    private final NotificationPublisher publisher;

    /** @param publisher 通知组件的发布入口；应用里没有就传 null */
    public ListingNotifier(NotificationPublisher publisher) {
        this.publisher = publisher;
    }

    /** 上架申请进入了待审核。listing 是变更以后的样子。 */
    public void pendingReview(Listing listing) {
        publish(NotificationRequest.of(NotifyEvent.OP_PENDING_REVIEW).dedupKey(key(listing, "pending"))
                .variable("item", ITEM_LISTING).build());
    }

    /** 上架审核有了结论。listing 是变更以后的样子。 */
    public void reviewResult(Listing listing, ReviewConclusion conclusion) {
        publish(NotificationRequest.of(NotifyEvent.DN_ADMISSION_REVIEW_RESULT).enterprise(listing.enterpriseId())
                .dedupKey(key(listing, "review")).variable("item", ITEM_LISTING)
                .variable("result", conclusion.label()).build());
    }

    /** 提醒企业核对申报。check 是记下这次提醒以后的样子。 */
    public void declarationMismatch(DeclarationCheck check) {
        publish(NotificationRequest.of(NotifyEvent.DN_CATEGORY_DECLARATION_MISMATCH)
                .enterprise(check.enterpriseId())
                .dedupKey("declaration-check-" + check.enterpriseId() + "-remind-" + check.version()).build());
    }

    /** 幂等键带版本号：同一次变更重复发布只算一次，下一次变更是新的一条。 */
    private static String key(Listing listing, String what) {
        return "listing-" + listing.enterpriseId() + "-" + what + "-" + listing.version();
    }

    private void publish(NotificationRequest request) {
        if (publisher == null) {
            log.info("应用里没有通知组件，这条通知没有发出。{}", request);
            return;
        }
        publisher.publish(request);
    }
}
