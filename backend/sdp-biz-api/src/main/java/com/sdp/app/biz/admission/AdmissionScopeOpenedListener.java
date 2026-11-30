package com.sdp.app.biz.admission;

import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditActors;
import com.sdp.enterprise.admission.AcceptedCategoryLookup;
import com.sdp.enterprise.admission.AdmissionReviewService;
import com.sdp.enterprise.admission.CategoryAcceptance;
import com.sdp.masterdata.category.CategoryEvent;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 品类树的受理范围扩大以后，通知登记意向的企业“可以重新提交”（PRD 08 第 8.2 节，SM-03 登记意向 → 待审核）。
 *
 * <p>品类树的事件是进程内的，只在变更生效的那个应用里发，现在是业务后台，所以这个监听器只放在业务后台。
 * 事件不保证送达；没送到的，运营可以在后台按大类手工补发（{@code POST /api/biz/admin/admission-scope-notices}）。
 * 通知不成不能影响品类变更本身，所以这里出错只记日志。操作主体记系统任务。
 */
@Component
class AdmissionScopeOpenedListener {

    static final String TASK_NAME = "admission-scope-opened";

    private static final Logger LOG = LoggerFactory.getLogger(AdmissionScopeOpenedListener.class);

    private final ObjectProvider<AdmissionReviewService> review;
    private final ObjectProvider<AcceptedCategoryLookup> categories;

    AdmissionScopeOpenedListener(ObjectProvider<AdmissionReviewService> review,
            ObjectProvider<AcceptedCategoryLookup> categories) {
        this.review = review;
        this.categories = categories;
    }

    @EventListener
    public void on(CategoryEvent.AcceptanceChanged event) {
        if (event.acceptedCodes().isEmpty()) {
            return;
        }
        AdmissionReviewService service = review.getIfAvailable();
        AcceptedCategoryLookup lookup = categories.getIfAvailable();
        if (service == null || lookup == null) {
            return;
        }
        try {
            // 新建的大类可能还没启用，或者事件发出以后又被移出了受理范围：只通知现在确实能申报、确实受理的
            List<String> open = lookup.lookup(event.acceptedCodes()).values().stream()
                    .filter(category -> category.declarable() && category.accepted())
                    .map(CategoryAcceptance::categoryCode).toList();
            if (open.isEmpty()) {
                return;
            }
            int noticed = AuditActors.callAs(AuditActor.system(TASK_NAME), () -> service.onCategoriesAccepted(open));
            LOG.info("受理范围扩大（{}），通知了 {} 家登记意向的企业", open, noticed);
        } catch (RuntimeException e) {
            LOG.warn("受理范围扩大（{}）以后通知登记意向的企业没有成功，可以在后台按大类手工补发", event.acceptedCodes(), e);
        }
    }
}
