package com.sdp.enterprise.scope;

import com.sdp.common.context.CurrentUser;
import com.sdp.common.error.BizException;
import com.sdp.common.id.IdGenerator;
import com.sdp.enterprise.qualification.ApplicationCategory;
import com.sdp.enterprise.qualification.QualificationApplication;
import com.sdp.enterprise.qualification.QualificationChangeReviewHook;
import com.sdp.enterprise.scope.persistence.biz.JdbcScopeChangeStore;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 把“资格变更”申请的审核结论接到变更单上（SM-02）：资格审核通过，待资格审核 → 待复核；不通过，待资格审核 → 已驳回。
 *
 * <p>都在资格审核的那个业务库事务里跑，所以这里不开事务、不单独留痕（那一次审核已经留痕，变更单这边有操作记录）；
 * 这里抛出异常，审核的结论一起回滚。
 */
public class ScopeChangeQualificationBridge implements QualificationChangeReviewHook {

    private final JdbcScopeChangeStore changes;
    private final ScopeChangeNotifier notifier;
    private final IdGenerator ids;

    public ScopeChangeQualificationBridge(JdbcScopeChangeStore changes, ScopeChangeNotifier notifier,
            IdGenerator ids) {
        this.changes = changes;
        this.notifier = notifier;
        this.ids = ids;
    }

    @Override
    public void passed(QualificationApplication application, List<ApplicationCategory> registered,
            CurrentUser reviewer, String basis, LocalDateTime now) {
        ScopeChange change = changeOf(application);
        ScopeChangeStatus target = ScopeChangeStateMachine.target(change.status(),
                ScopeChangeTransition.QUALIFICATION_PASS, ScopeChangeActor.OPERATOR);
        ScopeChange after = change.with(target);
        if (!changes.update(change, after, now)) {
            throw new BizException(ScopeChangeErrorCode.SCOPE_CHANGE_STATUS_CONFLICT);
        }
        // 变更单上只留审核结论是登记的大类，自产品名换成核实的；结论是不登记的不再往下走
        Map<String, ApplicationCategory> verified = registered.stream()
                .collect(Collectors.toMap(ApplicationCategory::categoryCode, Function.identity()));
        for (ScopeChangeCategory category : changes.categoriesOf(change.changeId())) {
            ApplicationCategory kept = verified.get(category.categoryCode());
            if (kept == null) {
                changes.dropCategory(change.changeId(), category.categoryCode());
            } else {
                changes.verifyCategory(change.changeId(), category.categoryCode(), kept.verifiedProductIds(), now);
            }
        }
        record(after, ScopeChangeAction.QUALIFICATION_PASS, reviewer, basis, now);
        notifier.pendingReview(after);
    }

    @Override
    public void rejected(QualificationApplication application, CurrentUser reviewer, String basis,
            LocalDateTime now) {
        ScopeChange change = changeOf(application);
        ScopeChangeStatus target = ScopeChangeStateMachine.target(change.status(),
                ScopeChangeTransition.QUALIFICATION_REJECT, ScopeChangeActor.OPERATOR);
        ScopeChange after = change.qualificationRejected(basis);
        if (after.status() != target || !changes.update(change, after, now)) {
            throw new BizException(ScopeChangeErrorCode.SCOPE_CHANGE_STATUS_CONFLICT);
        }
        changes.closeCategories(change.changeId(), now);
        record(after, ScopeChangeAction.QUALIFICATION_REJECT, reviewer, basis, now);
    }

    @Override
    public Optional<LocalDateTime> registeredAt(long applicationId) {
        return changes.findByApplication(applicationId).map(ScopeChange::executedAt);
    }

    /** “资格变更”的申请都是和变更单一起建的；找不到说明数据不一致，让这次审核失败，不要悄悄通过。 */
    private ScopeChange changeOf(QualificationApplication application) {
        return changes.findByApplication(application.applicationId())
                .orElseThrow(() -> new BizException(ScopeChangeErrorCode.SCOPE_CHANGE_NOT_FOUND,
                        "这份资格变更的申请没有对应的范围变更单"));
    }

    private void record(ScopeChange change, ScopeChangeAction action, CurrentUser reviewer, String basis,
            LocalDateTime now) {
        changes.insertRecord(new ScopeChangeRecord(ids.nextId(), change.changeId(), change.changeNo(),
                change.buyerName(), change.enterpriseId(), change.enterpriseName(), action, change.status(),
                ScopeChangeActor.OPERATOR, reviewer.userId(), ScopeChangeService.nameOf(reviewer), basis, now));
    }
}
