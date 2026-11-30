package com.sdp.enterprise.admission;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.Permissions;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.error.BizException;
import com.sdp.common.id.IdGenerator;
import com.sdp.enterprise.EnterpriseErrorCode;
import com.sdp.enterprise.EnterpriseSource;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.admission.persistence.biz.JdbcAdmissionStore;
import com.sdp.ports.PortErrorCode;
import com.sdp.ports.certification.EnterpriseCertification;
import com.sdp.ports.certification.EnterpriseCertificationPort;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 下游企业自己的准入申请：看可以申报的大类、看自己的申请、提交和重新提交（SM-03 里企业触发的三条转换）。
 *
 * <p>是哪家企业、谁提交的都取登录态，不接受传入。一家企业只有一份申请，重新提交改的是这一份；
 * 每次提交申报的经营大类各存一组，审核看的是最近一次的。
 *
 * <p>提交以后一律进“待审核”，包括申报的大类全部不在受理范围内的：登记意向是运营的结论（SM-03），不是提交时自动判的。
 * 只经营非钢材的经销商走的是同一条路，申请上记一个“只经营非钢材”的标记（申报的大类里没有钢材）。
 *
 * <p>企业认证没有通过也可以提交（申请上记下提交时通过了没有），通过审核时再核一遍；
 * 企业名称取货袋子的认证信息，所以认证服务没有接入（5660）或者查不到这家企业（3281）时不能提交。
 */
public class AdmissionApplicationService {

    static final String OBJECT_ADMISSION = "DOWNSTREAM_ADMISSION";

    private final JdbcAdmissionStore admissions;
    private final AcceptedCategoryLookup categories;
    private final OnboardingProgressService onboarding;
    private final AdmissionNotifier notifier;
    private final AdmissionSourceLookup sources;
    private final Supplier<Optional<EnterpriseCertificationPort>> certification;
    private final IdGenerator ids;
    private final AuditLogger auditLogger;
    private final TransactionOperations bizTransaction;
    private final Clock clock;

    public AdmissionApplicationService(JdbcAdmissionStore admissions, AcceptedCategoryLookup categories,
            OnboardingProgressService onboarding, AdmissionNotifier notifier, AdmissionSourceLookup sources,
            Supplier<Optional<EnterpriseCertificationPort>> certification, IdGenerator ids,
            AuditLogger auditLogger, TransactionOperations bizTransaction, Clock clock) {
        this.admissions = admissions;
        this.categories = categories;
        this.onboarding = onboarding;
        this.notifier = notifier;
        this.sources = sources;
        this.certification = certification;
        this.ids = ids;
        this.auditLogger = auditLogger;
        this.bizTransaction = bizTransaction;
        this.clock = clock;
    }

    /** 申报经营大类时的可选项，每项标出是不是钢材、现在在不在受理范围内。 */
    public List<CategoryAcceptance> categoryOptions() {
        Permissions.require(Feature.DN_LISTING_PROFILE, AccessLevel.READ);
        return categories.declarable();
    }

    /** 登录的人所在企业的申请；还没有提交过是空。 */
    public Optional<AdmissionView> mine() {
        CurrentUser user = Permissions.require(Feature.DN_LISTING_PROFILE, AccessLevel.READ);
        return admissions.findByEnterprise(user.enterpriseId()).map(this::view);
    }

    /** 按现在的状态企业能不能提交：还没有提交过、退回补充、登记意向时可以。 */
    public static boolean canSubmit(AdmissionStatus current) {
        return current == null || current == AdmissionStatus.RETURNED || current == AdmissionStatus.INTENT;
    }

    /**
     * 提交或重新提交准入申请。
     *
     * <p>登记意向以后重新提交，这一次申报的大类里至少要有一个已经在受理范围内（3650）：
     * SM-03 这条转换的前提是“受理范围扩大后”，还都不受理的时候再提交没有意义。
     */
    public AdmissionView submit(AdmissionSubmission submission) {
        CurrentUser user = Permissions.require(Feature.DN_LISTING_PROFILE, AccessLevel.OPERATE);
        long enterpriseId = user.enterpriseId();
        Set<String> codes = AdmissionRules.categoryCodes(submission);
        List<EvaluatedCategory> declared = AdmissionRules.validate(submission, categories.lookup(codes));

        AdmissionApplication existing = admissions.findByEnterprise(enterpriseId).orElse(null);
        AdmissionStatus current = existing == null ? null : existing.status();
        AdmissionTransition transition = AdmissionStateMachine.submissionFrom(current);
        AdmissionStatus target = AdmissionStateMachine.target(current, transition, AdmissionActor.ENTERPRISE);
        if (transition == AdmissionTransition.RESUBMIT_AFTER_SCOPE_OPENED && !AdmissionRules.anyAccepted(declared)) {
            throw new BizException(AdmissionErrorCode.ADMISSION_SCOPE_NOT_OPENED);
        }
        EnterpriseCertification cert = certificationOf(enterpriseId);

        AuditEvent.Builder event = AuditEvent.of(AuditAction.ADMISSION_SUBMIT)
                .summary("下游准入申请：" + transition.label());
        if (existing != null) {
            event.object(OBJECT_ADMISSION, existing.applicationId());
        }
        AdmissionApplication saved = auditLogger.call(event.build(), op -> bizTransaction.execute(tx -> {
            LocalDateTime now = EnterpriseTime.now(clock);
            AdmissionApplication next = next(existing, submission, declared, cert, user, target, now);
            if (existing == null) {
                try {
                    admissions.insert(next, now);
                } catch (DuplicateKeyException e) {
                    throw new BizException(AdmissionErrorCode.ADMISSION_STATUS_CONFLICT);
                }
            } else if (!admissions.resubmit(existing, next, now)) {
                throw new BizException(AdmissionErrorCode.ADMISSION_STATUS_CONFLICT);
            }
            admissions.insertCategories(next.applicationId(), next.submitSeq(),
                    declared.stream().map(EvaluatedCategory::declared).toList(), now);
            onboarding.markStarted(enterpriseId, OnboardingStep.CERTIFICATION);
            notifier.pendingReview(next);
            op.object(OBJECT_ADMISSION, Long.toString(next.applicationId()));
            op.before(existing == null ? AuditValues.none() : values(existing, null));
            op.after(values(next, declared));
            return next;
        }));
        return new AdmissionView(saved, declared);
    }

    /**
     * 记下企业的入驻来源。内部入口：邀请流程在企业提交申请以后才确认带动关系时调用，权限由调用的流程负责。
     * 申请已经通过的不改（来源在通过时已经写进企业档案）；还没有提交申请的不用调，提交时会问 {@link AdmissionSourceLookup}。
     *
     * @return 记上了没有
     */
    public boolean recordSource(long enterpriseId, EnterpriseSource source) {
        return admissions.updateSource(enterpriseId, source, EnterpriseTime.now(clock));
    }

    /** 申请连同最近一次申报的经营大类（受理范围是现问的）。 */
    AdmissionView view(AdmissionApplication application) {
        return new AdmissionView(application, evaluate(
                admissions.categories(application.applicationId(), application.submitSeq()), categories));
    }

    /** 给申报的大类配上它们现在在品类里的情况，顺序不变。 */
    static List<EvaluatedCategory> evaluate(List<DeclaredCategory> declared, AcceptedCategoryLookup categories) {
        Map<String, CategoryAcceptance> found = categories
                .lookup(declared.stream().map(DeclaredCategory::categoryCode).toList());
        List<EvaluatedCategory> evaluated = new ArrayList<>();
        for (DeclaredCategory category : declared) {
            CategoryAcceptance acceptance = found.get(category.categoryCode());
            evaluated.add(new EvaluatedCategory(category,
                    acceptance == null ? CategoryAcceptance.unknown(category.categoryCode()) : acceptance));
        }
        return evaluated;
    }

    private AdmissionApplication next(AdmissionApplication existing, AdmissionSubmission submission,
            List<EvaluatedCategory> declared, EnterpriseCertification cert, CurrentUser user,
            AdmissionStatus target, LocalDateTime now) {
        boolean first = existing == null;
        return new AdmissionApplication(first ? ids.nextId() : existing.applicationId(), user.enterpriseId(),
                cert.enterpriseName(), target, first ? 1 : existing.statusVersion() + 1, submission.businessForm(),
                AdmissionRules.nonSteelOnly(declared), submission.regionCode(), submission.steelScaleTier(),
                submission.nonSteelScaleTier(),
                first ? sources.sourceOf(user.enterpriseId()).orElse(EnterpriseSource.SELF_REGISTERED)
                        : existing.source(),
                cert.isCertified(), first ? 1 : existing.submitSeq() + 1, user.userId(),
                AgreementService.nameOf(user), first ? now : existing.firstSubmittedAt(), now,
                first ? null : existing.conclusion(), first ? List.of() : existing.supplementItems(),
                first ? null : existing.reviewNote(), first ? null : existing.reviewedBy(),
                first ? null : existing.reviewedAt(), first ? null : existing.scopeNoticedAt());
    }

    private EnterpriseCertification certificationOf(long enterpriseId) {
        EnterpriseCertificationPort port = certification.get()
                .orElseThrow(() -> new BizException(EnterpriseErrorCode.CERTIFICATION_NOT_CONNECTED));
        return port.findByEnterpriseId(enterpriseId)
                .orElseThrow(() -> new BizException(PortErrorCode.ENTERPRISE_NOT_CERTIFIED));
    }

    /** 留痕用的前后值。declared 为 null 时不带经营大类。 */
    static AuditValues values(AdmissionApplication application, List<EvaluatedCategory> declared) {
        AuditValues.Builder values = AuditValues.builder().put("申请状态", application.status())
                .put("第几次提交", application.submitSeq()).put("企业类型", application.businessForm())
                .put("只经营非钢材", application.nonSteelOnly());
        if (declared != null) {
            values.putCodes("申报的经营大类", declared.stream().map(EvaluatedCategory::categoryCode).toList());
        }
        if (application.conclusion() != null) {
            values.put("最近一次审核结论", application.conclusion());
        }
        return values.build();
    }
}
