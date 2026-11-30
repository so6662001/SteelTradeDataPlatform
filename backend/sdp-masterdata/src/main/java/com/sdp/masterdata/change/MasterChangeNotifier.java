package com.sdp.masterdata.change;

import com.sdp.common.notify.NotificationPublisher;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.masterdata.category.CategoryDirectory;
import com.sdp.masterdata.change.MasterChangeAudience.QualifiedMill;
import com.sdp.masterdata.change.MasterChangeImpact.MillScope;
import com.sdp.masterdata.change.persistence.biz.JdbcMasterChangeStore;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 主数据变更发的通知，都是通知组件里已经登记的事件（PRD 08 第 8 节），不自己加：
 * <ul>
 *   <li>提交：给主数据管理员“主数据有新的待办：主数据变更待复核”，和提交在同一个事务里。</li>
 *   <li>复核通过：大类变更给受影响的厂家“资格范围变更已复核”、给申报了这些大类的下游企业“大类调整后请确认经营大类申报”；
 *       分段发布新版本给有这个品名所在大类资格的厂家“披露粒度或分段变更公告”。</li>
 *   <li>生效：大类变更给受影响的厂家“资格范围变更已生效”。</li>
 * </ul>
 * 复核通过、生效以后的通知不在那个事务里发：变更单上有“还没发出去的通知”的标记，这里发完了去掉；中途失败的下一轮接着发，
 * 幂等键不变，已经发过的企业不会收到第二次。
 */
public class MasterChangeNotifier {

    private static final Logger log = LoggerFactory.getLogger(MasterChangeNotifier.class);
    private static final String ITEM_REVIEW = "主数据变更待复核";
    private static final int FETCH = 20;

    private final JdbcMasterChangeStore store;
    private final ChangeJson json;
    private final Supplier<NotificationPublisher> publisher;
    private final MasterChangeAudience audience;
    private final CategoryDirectory categories;
    private final ChangeClock clock;

    /** @param publisher 通知组件的发布入口；应用里没有时给出 null */
    public MasterChangeNotifier(JdbcMasterChangeStore store, ChangeJson json,
            Supplier<NotificationPublisher> publisher, MasterChangeAudience audience, CategoryDirectory categories,
            ChangeClock clock) {
        this.store = store;
        this.json = json;
        this.publisher = publisher;
        this.audience = audience;
        this.categories = categories;
        this.clock = clock;
    }

    /** 变更进入了待复核。在提交的事务里调用。 */
    public void pendingReview(MasterChange change) {
        NotificationPublisher target = publisher.get();
        if (target == null) {
            log.info("应用里没有通知组件，变更 {} 的待复核通知没有发出", change.changeNo());
            return;
        }
        target.publish(NotificationRequest.of(NotifyEvent.OP_MASTER_DATA_TASK_PENDING)
                .dedupKey("mdc-" + change.changeId() + "-review-" + change.revision())
                .variable("item", ITEM_REVIEW).build());
    }

    /** 复核通过以后有没有要发的通知。 */
    public boolean hasReviewedNotices(MasterChange change, List<ChangeOp> ops) {
        return change.permissionChange() || ops.stream().anyMatch(op -> op.kind() == ChangeOpKind.BAND_PUBLISH);
    }

    /** 生效以后有没有要发的通知。 */
    public boolean hasEffectiveNotices(MasterChange change) {
        return change.permissionChange();
    }

    /** 把还没发出去的通知发掉。出错的留到下一轮，不影响别的变更。返回发完了几张变更单的。 */
    public int dispatchPending() {
        int done = 0;
        for (Long changeId : store.withPendingNotice(FETCH)) {
            try {
                if (dispatch(changeId)) {
                    done++;
                }
            } catch (RuntimeException e) {
                log.error("主数据变更 {} 的通知没有发完，下一轮再试", changeId, e);
            }
        }
        return done;
    }

    /** 发一张变更单还没发出去的通知。没有通知组件时留着不动。 */
    public boolean dispatch(long changeId) {
        MasterChange change = store.find(changeId).orElse(null);
        NotificationPublisher target = publisher.get();
        if (change == null || change.noticePending() == 0 || target == null) {
            return false;
        }
        MasterChangeImpact impact = json.readImpact(change.impact());
        if ((change.noticePending() & MasterChange.NOTICE_REVIEWED) != 0) {
            reviewed(target, change, impact);
            store.clearNotice(changeId, MasterChange.NOTICE_REVIEWED, clock.now());
        }
        if ((change.noticePending() & MasterChange.NOTICE_EFFECTIVE) != 0) {
            scopeProgress(target, change, impact, "已生效", "effective");
            store.clearNotice(changeId, MasterChange.NOTICE_EFFECTIVE, clock.now());
        }
        return true;
    }

    private void reviewed(NotificationPublisher target, MasterChange change, MasterChangeImpact impact) {
        String effectiveDate = change.effectiveDate().toString();
        LocalDate occurredOn = change.reviewedAt().toLocalDate();
        if (change.permissionChange() && impact != null && impact.permission() != null) {
            scopeProgress(target, change, impact, "已复核", "reviewed");
            int[] total = {0};
            audience.forEachDownstreamDeclaring(impact.permission().categoryCodes(), NotificationPublisher.MAX_BATCH,
                    enterpriseIds -> {
                        target.publishAll(enterpriseIds.stream()
                                .map(enterpriseId -> NotificationRequest
                                        .of(NotifyEvent.DN_CATEGORY_TREE_CHANGE_CONFIRM).enterprise(enterpriseId)
                                        .dedupKey("mdc-" + change.changeId() + "-tree").occurredOn(occurredOn)
                                        .variable("effectiveDate", effectiveDate).build())
                                .toList());
                        total[0] += enterpriseIds.size();
                    });
            log.info("大类变更 {} 的经营大类申报确认通知已发布给 {} 家下游企业", change.changeNo(), total[0]);
        }
        Set<String> bandCategories = new LinkedHashSet<>();
        for (ChangeOp op : json.readOps(change.ops())) {
            if (op.kind() == ChangeOpKind.BAND_PUBLISH && op.longOf("productId") != null) {
                categories.product(op.longOf("productId")).ifPresent(info -> bandCategories.add(info.category().code()));
            }
        }
        if (!bandCategories.isEmpty()) {
            List<Long> mills = audience.millsQualifiedFor(bandCategories).stream().map(QualifiedMill::enterpriseId)
                    .toList();
            publishToAll(target, mills, enterpriseId -> NotificationRequest.of(NotifyEvent.UP_DISCLOSURE_GRAIN_NOTICE)
                    .enterprise(enterpriseId).dedupKey("mdc-" + change.changeId() + "-band").occurredOn(occurredOn)
                    .variable("effectiveDate", effectiveDate).build());
            log.info("变更 {} 的分段变更公告已发布给 {} 家厂家", change.changeNo(), mills.size());
        }
    }

    private void scopeProgress(NotificationPublisher target, MasterChange change, MasterChangeImpact impact,
            String status, String keyPart) {
        if (impact == null || impact.permission() == null) {
            return;
        }
        List<Long> mills = impact.permission().mills().stream().map(MillScope::enterpriseId).toList();
        publishToAll(target, mills, enterpriseId -> NotificationRequest.of(NotifyEvent.UP_SCOPE_CHANGE_PROGRESS)
                .enterprise(enterpriseId).dedupKey("mdc-" + change.changeId() + "-" + keyPart)
                .variable("status", status).build());
        log.info("大类变更 {} 的“资格范围变更{}”已发布给 {} 家厂家", change.changeNo(), status, mills.size());
    }

    private static void publishToAll(NotificationPublisher target, List<Long> enterpriseIds,
            java.util.function.LongFunction<NotificationRequest> request) {
        List<NotificationRequest> batch = new ArrayList<>();
        for (Long enterpriseId : enterpriseIds) {
            batch.add(request.apply(enterpriseId));
            if (batch.size() == NotificationPublisher.MAX_BATCH) {
                target.publishAll(List.copyOf(batch));
                batch.clear();
            }
        }
        if (!batch.isEmpty()) {
            target.publishAll(batch);
        }
    }
}
