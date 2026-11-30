package com.sdp.enterprise.admission;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditActorType;
import com.sdp.common.audit.AuditActors;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditSide;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.Permissions;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.RequestContext;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.paging.KeysetCursor;
import com.sdp.common.paging.KeysetPage;
import com.sdp.enterprise.EnterpriseErrorCode;
import com.sdp.enterprise.EnterpriseText;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.admission.persistence.biz.JdbcAdmissionStore;
import com.sdp.enterprise.status.SectorStatusService;
import com.sdp.ports.certification.EnterpriseCertification;
import com.sdp.ports.certification.EnterpriseCertificationPort;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 运营对下游准入申请的审核（SM-03 里运营触发的五条转换），以及“受理范围扩大”以后通知登记意向的企业。
 *
 * <p>每个改动都是：先按 {@link AdmissionStateMachine} 和 {@link AdmissionRules} 判断能不能做，不能的在留痕之前就拒绝；
 * 在一个业务库事务里带条件更新申请（库里的状态和版本号还是刚读到的才改，并发时只有一个成功，别的报 3642）并发布通知；
 * 整个过程留痕，填被操作的企业。
 *
 * <p>通过：同一个事务里把申请改成“已通过”、把入驻的“企业认证”一步标完成、调板块状态的准入入口让企业进入“入驻中”
 * （那里会给企业建档、再核一遍企业认证）。三件事要么都成要么都不成。
 *
 * <p>权限：有“企业管理、名录管理”或“非钢材下游准入与申报核对”任何一个的查看权限就能看，任何一个的操作权限就能审。
 * 看单份申请的详情留痕。
 */
public class AdmissionReviewService {

    /** 列表一页最多多少份。 */
    public static final int MAX_PAGE_SIZE = 100;

    static final String OBJECT_ADMISSION = AdmissionApplicationService.OBJECT_ADMISSION;
    static final String OBJECT_ONBOARDING = "ENTERPRISE_ONBOARDING";

    /** 找登记意向的企业时一批看多少份申请。 */
    private static final int SCAN_BATCH = JdbcAdmissionStore.MAX_IDS;

    private static final Logger log = LoggerFactory.getLogger(AdmissionReviewService.class);

    private final JdbcAdmissionStore admissions;
    private final AcceptedCategoryLookup categories;
    private final AgreementService agreements;
    private final OnboardingProgressService onboarding;
    private final AdmissionNotifier notifier;
    private final SectorStatusService sectorStatus;
    private final Supplier<Optional<EnterpriseCertificationPort>> certification;
    private final AdmissionPolicy policy;
    private final AuditLogger auditLogger;
    private final TransactionOperations bizTransaction;
    private final Clock clock;

    public AdmissionReviewService(JdbcAdmissionStore admissions, AcceptedCategoryLookup categories,
            AgreementService agreements, OnboardingProgressService onboarding, AdmissionNotifier notifier,
            SectorStatusService sectorStatus, Supplier<Optional<EnterpriseCertificationPort>> certification,
            AdmissionPolicy policy, AuditLogger auditLogger, TransactionOperations bizTransaction, Clock clock) {
        this.admissions = admissions;
        this.categories = categories;
        this.agreements = agreements;
        this.onboarding = onboarding;
        this.notifier = notifier;
        this.sectorStatus = sectorStatus;
        this.certification = certification;
        this.policy = policy;
        this.auditLogger = auditLogger;
        this.bizTransaction = bizTransaction;
        this.clock = clock;
    }

    /**
     * 申请列表的一页。给了状态：这个状态的申请，按最近提交时间从新到旧；没给：全部申请，按申请标识从大到小。
     *
     * @param cursor   上一页返回的 nextCursor；第一页传 null。换了筛选条件要从第一页重新取
     * @param pageSize 1 到 {@link #MAX_PAGE_SIZE}
     */
    public KeysetPage<AdmissionListItem> page(AdmissionStatus status, String cursor, int pageSize) {
        requireOperator(AccessLevel.READ);
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("一页 1 到 " + MAX_PAGE_SIZE + " 份");
        }
        boolean first = cursor == null || cursor.isBlank();
        List<AdmissionApplication> rows;
        if (status == null) {
            long beforeId = first ? Long.MAX_VALUE : (Long) KeysetCursor.decode(cursor, Long.class).get(0);
            rows = admissions.pageAll(beforeId, pageSize + 1);
        } else if (first) {
            rows = admissions.pageByStatus(status, null, 0, pageSize + 1);
        } else {
            List<Object> after = KeysetCursor.decode(cursor, LocalDateTime.class, Long.class);
            rows = admissions.pageByStatus(status, (LocalDateTime) after.get(0), (Long) after.get(1), pageSize + 1);
        }
        boolean more = rows.size() > pageSize;
        List<AdmissionApplication> shown = more ? rows.subList(0, pageSize) : rows;
        String next = null;
        if (more) {
            AdmissionApplication last = shown.get(pageSize - 1);
            next = KeysetCursor.encode(status == null ? List.of(last.applicationId())
                    : List.of(last.submittedAt(), last.applicationId()));
        }
        Set<Long> confirmed = agreements.currentConfirmedAmong(
                shown.stream().map(AdmissionApplication::enterpriseId).toList(), AgreementType.DATA_AUTHORIZATION);
        List<AdmissionListItem> items = new ArrayList<>();
        for (AdmissionView view : views(shown)) {
            items.add(new AdmissionListItem(view, confirmed.contains(view.application().enterpriseId())));
        }
        return new KeysetPage<>(items, next);
    }

    /** 一份申请的详情。没有这份申请报 3640。查看留痕。 */
    public AdmissionDetail detail(long applicationId) {
        requireOperator(AccessLevel.READ);
        AdmissionApplication application = require(applicationId);
        auditLogger.record(AuditEvent.of(AuditAction.DATA_QUERY).object(OBJECT_ADMISSION, applicationId)
                .targetEnterprise(application.enterpriseId()).summary("查看下游准入申请").build());
        return detailOf(application);
    }

    /**
     * 对待审核的申请下结论。
     *
     * @param supplementItems 退回补充时要企业补充的内容，至少一项（3651）；别的结论不用给
     * @param note            审核意见，可以不写；会随申请给企业看
     */
    public AdmissionDetail review(long applicationId, AdmissionConclusion conclusion,
            Collection<SupplementItem> supplementItems, String note) {
        CurrentUser operator = requireOperator(AccessLevel.OPERATE);
        AdmissionApplication application = require(applicationId);
        AdmissionStatus target = AdmissionStateMachine.target(application.status(), conclusion.transition(),
                AdmissionActor.OPERATOR);
        String text = EnterpriseText.optional(note);
        Set<SupplementItem> supplement = EnumSet.noneOf(SupplementItem.class);
        if (conclusion == AdmissionConclusion.RETURN) {
            supplement.addAll(nonNull(supplementItems));
        }
        AdmissionDetail before = detailOf(application);
        Set<ApproveBlocker> blockers = before.approveBlockers();
        if (conclusion == AdmissionConclusion.APPROVE && certification.get().isEmpty()
                && !blockers.contains(ApproveBlocker.NO_ACCEPTED_CATEGORY)
                && !blockers.contains(ApproveBlocker.FORM_NOT_ADMITTED)) {
            throw new BizException(EnterpriseErrorCode.CERTIFICATION_NOT_CONNECTED);
        }
        AdmissionRules.requireAllowed(conclusion, blockers, supplement);

        AuditEvent.Builder event = AuditEvent.of(AuditAction.ADMISSION_REVIEW)
                .object(OBJECT_ADMISSION, applicationId).targetEnterprise(application.enterpriseId())
                .summary("下游准入审核：" + conclusion.label());
        if (text != null) {
            event.reason(text);
        }
        auditLogger.run(event.build(), op -> bizTransaction.executeWithoutResult(tx -> {
            LocalDateTime now = EnterpriseTime.now(clock);
            if (!admissions.review(application, target, conclusion, supplement, text, operator.userId(), now)) {
                throw new BizException(AdmissionErrorCode.ADMISSION_STATUS_CONFLICT);
            }
            AdmissionApplication reviewed = require(applicationId);
            notifier.reviewResult(reviewed, conclusion);
            op.before(AdmissionApplicationService.values(application, null));
            op.after(AdmissionApplicationService.values(reviewed, null));
            if (conclusion == AdmissionConclusion.APPROVE) {
                onboarding.markCompleted(application.enterpriseId(), OnboardingStep.CERTIFICATION);
                // 放在最后：它成功以后这个事务里不再做别的事，只剩提交
                sectorStatus.admit(application.enterpriseId(), application.source());
            }
        }));
        return detailOf(require(applicationId));
    }

    /**
     * 业务方确定纳入这类企业以后，把暂缓的申请放回待审核（SM-03 的“暂缓 → 待审核”）。
     * 要写依据（3652）；这类企业现在还没有纳入的不能放回（3646）。
     */
    public AdmissionDetail reopen(long applicationId, String reason) {
        requireOperator(AccessLevel.OPERATE);
        AdmissionApplication application = require(applicationId);
        AdmissionStatus target = AdmissionStateMachine.target(application.status(), AdmissionTransition.REOPEN,
                AdmissionActor.OPERATOR);
        String text = EnterpriseText.optional(reason);
        if (text == null) {
            throw new BizException(AdmissionErrorCode.ADMISSION_REASON_REQUIRED);
        }
        if (!policy.admits(application.businessForm())) {
            throw new BizException(AdmissionErrorCode.ADMISSION_FORM_NOT_ADMITTED);
        }
        AuditEvent event = AuditEvent.of(AuditAction.ADMISSION_REVIEW).object(OBJECT_ADMISSION, applicationId)
                .targetEnterprise(application.enterpriseId()).summary("下游准入审核：暂缓的申请放回待审核")
                .reason(text).build();
        auditLogger.run(event, op -> bizTransaction.executeWithoutResult(tx -> {
            if (!admissions.changeStatus(application, target, EnterpriseTime.now(clock))) {
                throw new BizException(AdmissionErrorCode.ADMISSION_STATUS_CONFLICT);
            }
            AdmissionApplication reopened = require(applicationId);
            notifier.pendingReview(reopened);
            op.before(AdmissionApplicationService.values(application, null));
            op.after(AdmissionApplicationService.values(reopened, null));
        }));
        return detailOf(require(applicationId));
    }

    /**
     * 通知一家登记意向的企业“申报的大类已经开始受理，可以重新提交”。申请状态不变，等企业自己重新提交。
     * 申请不在登记意向报 3641；申报的大类还都不在受理范围内报 3650。
     *
     * @return 通知了几家（0 或 1）
     */
    public int noticeScopeOpened(long applicationId) {
        requireOperator(AccessLevel.OPERATE);
        AdmissionApplication application = require(applicationId);
        if (application.status() != AdmissionStatus.INTENT) {
            throw new BizException(AdmissionErrorCode.ADMISSION_TRANSITION_NOT_ALLOWED);
        }
        if (!AdmissionRules.anyAccepted(view(application).categories())) {
            throw new BizException(AdmissionErrorCode.ADMISSION_SCOPE_NOT_OPENED);
        }
        return notice(application) ? 1 : 0;
    }

    /** 运营在后台点“这些大类刚被纳入受理范围”。要有操作权限，其余同 {@link #onCategoriesAccepted}。 */
    public int noticeScopeOpenedByCategories(Collection<String> categoryCodes) {
        requireOperator(AccessLevel.OPERATE);
        return onCategoriesAccepted(categoryCodes);
    }

    /**
     * 这些大类刚被纳入受理范围：找出登记意向里最近一次申报过其中任何一个的企业，逐家通知“可以重新提交”。
     * 申请状态不变。
     *
     * <p>内部入口，给品类受理范围变更的事件调用；操作主体必须是平台人员或系统任务。
     * 给的大类品类里没有或已停用报 3643；其中有现在还不在受理范围内的报 3650（先改受理范围，再来通知）。
     *
     * @return 通知了几家
     */
    public int onCategoriesAccepted(Collection<String> categoryCodes) {
        requirePlatformOrSystem();
        Set<String> codes = new HashSet<>(nonNull(categoryCodes));
        if (codes.isEmpty()) {
            return 0;
        }
        for (CategoryAcceptance category : categories.lookup(codes).values()) {
            if (!category.declarable()) {
                throw new BizException(AdmissionErrorCode.ADMISSION_CATEGORY_INVALID);
            }
            if (!category.accepted()) {
                throw new BizException(AdmissionErrorCode.ADMISSION_SCOPE_NOT_OPENED);
            }
        }
        int noticed = 0;
        LocalDateTime beforeSubmittedAt = null;
        long beforeId = 0;
        while (true) {
            List<AdmissionApplication> batch = admissions.pageByStatus(AdmissionStatus.INTENT, beforeSubmittedAt,
                    beforeId, SCAN_BATCH);
            Map<Long, List<DeclaredCategory>> declared = admissions.latestCategories(batch);
            for (AdmissionApplication application : batch) {
                boolean concerned = declared.getOrDefault(application.applicationId(), List.of()).stream()
                        .anyMatch(category -> codes.contains(category.categoryCode()));
                if (concerned && notice(application)) {
                    noticed++;
                }
            }
            if (batch.size() < SCAN_BATCH) {
                return noticed;
            }
            AdmissionApplication last = batch.get(batch.size() - 1);
            beforeSubmittedAt = last.submittedAt();
            beforeId = last.applicationId();
        }
    }

    /** 运营看一家企业的入驻进度和协议签署记录。查看留痕。 */
    public OnboardingOverview onboardingOf(long enterpriseId) {
        requireOperator(AccessLevel.READ);
        auditLogger.record(AuditEvent.of(AuditAction.DATA_QUERY).object(OBJECT_ONBOARDING, enterpriseId)
                .targetEnterprise(enterpriseId).summary("查看企业的入驻进度和协议签署记录").build());
        return new OnboardingOverview(onboarding.of(enterpriseId), agreements.signingsOf(enterpriseId));
    }

    /** 发通知并记下通知时间。申请刚好被别的操作改了（比如企业已经重新提交）就不发。 */
    private boolean notice(AdmissionApplication application) {
        AuditEvent event = AuditEvent.of(AuditAction.ADMISSION_REVIEW)
                .object(OBJECT_ADMISSION, application.applicationId())
                .targetEnterprise(application.enterpriseId())
                .summary("通知登记意向的企业：申报的大类已经开始受理，可以重新提交").build();
        try {
            auditLogger.run(event, op -> bizTransaction.executeWithoutResult(tx -> {
                if (!admissions.markScopeNoticed(application, EnterpriseTime.now(clock))) {
                    throw new BizException(AdmissionErrorCode.ADMISSION_STATUS_CONFLICT);
                }
                notifier.scopeOpened(application);
            }));
            return true;
        } catch (BizException e) {
            if (e.errorCode() != AdmissionErrorCode.ADMISSION_STATUS_CONFLICT) {
                throw e;
            }
            log.info("登记意向的申请刚被改过，这一次不通知。applicationId={}", application.applicationId());
            return false;
        }
    }

    private AdmissionDetail detailOf(AdmissionApplication application) {
        AdmissionView view = view(application);
        Optional<EnterpriseCertification> cert = certification.get()
                .flatMap(port -> port.findByEnterpriseId(application.enterpriseId()));
        boolean certified = cert.map(EnterpriseCertification::isCertified).orElse(false);
        boolean confirmed = agreements.currentConfirmed(application.enterpriseId(), AgreementType.DATA_AUTHORIZATION);
        Set<ApproveBlocker> blockers = AdmissionRules.blockers(application.businessForm(), view.categories(),
                certified, confirmed, policy);
        return new AdmissionDetail(view, cert.map(EnterpriseCertification::status).orElse(null),
                cert.map(EnterpriseCertification::certifiedAt)
                        .map(at -> LocalDateTime.ofInstant(at, EnterpriseTime.ZONE)).orElse(null),
                confirmed, blockers, AdmissionRules.allowedConclusions(application.status(), blockers),
                agreements.signingsOf(application.enterpriseId()));
    }

    private AdmissionView view(AdmissionApplication application) {
        return new AdmissionView(application, AdmissionApplicationService.evaluate(
                admissions.categories(application.applicationId(), application.submitSeq()), categories));
    }

    /** 一批申请各自配上最近一次申报的经营大类；大类在品类里的情况一次问完。 */
    private List<AdmissionView> views(List<AdmissionApplication> applications) {
        Map<Long, List<DeclaredCategory>> declared = admissions.latestCategories(applications);
        Set<String> codes = new HashSet<>();
        declared.values().forEach(list -> list.forEach(category -> codes.add(category.categoryCode())));
        Map<String, CategoryAcceptance> found = categories.lookup(codes);
        List<AdmissionView> views = new ArrayList<>();
        for (AdmissionApplication application : applications) {
            List<EvaluatedCategory> evaluated = new ArrayList<>();
            for (DeclaredCategory category : declared.getOrDefault(application.applicationId(), List.of())) {
                CategoryAcceptance acceptance = found.get(category.categoryCode());
                evaluated.add(new EvaluatedCategory(category,
                        acceptance == null ? CategoryAcceptance.unknown(category.categoryCode()) : acceptance));
            }
            views.add(new AdmissionView(application, evaluated));
        }
        return views;
    }

    private AdmissionApplication require(long applicationId) {
        return admissions.find(applicationId)
                .orElseThrow(() -> new BizException(AdmissionErrorCode.ADMISSION_NOT_FOUND));
    }

    private static <T> List<T> nonNull(Collection<T> items) {
        return items == null ? List.of() : items.stream().filter(item -> item != null).toList();
    }

    /** 两个权限点有一个够这个级别就行；都没有报 1102，没有登录报 1101。 */
    private static CurrentUser requireOperator(AccessLevel level) {
        CurrentUser user = RequestContext.requireUser();
        if (!Permissions.has(Feature.OP_ENTERPRISES, level) && !Permissions.has(Feature.OP_NS_DOWNSTREAM, level)) {
            throw new BizException(CommonErrorCode.FORBIDDEN);
        }
        return user;
    }

    private static void requirePlatformOrSystem() {
        AuditActor actor = AuditActors.current().orElseThrow(() -> new BizException(CommonErrorCode.UNAUTHENTICATED));
        boolean platformUser = actor.type() == AuditActorType.USER && actor.side() == AuditSide.PLATFORM;
        if (actor.type() != AuditActorType.SYSTEM && !platformUser) {
            throw new BizException(CommonErrorCode.FORBIDDEN);
        }
    }
}
