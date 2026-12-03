package com.sdp.enterprise.qualification;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.Permissions;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.id.IdGenerator;
import com.sdp.common.paging.KeysetCursor;
import com.sdp.common.paging.KeysetPage;
import com.sdp.enterprise.EnterpriseErrorCode;
import com.sdp.enterprise.EnterpriseProfileService;
import com.sdp.enterprise.EnterpriseText;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.IdentityType;
import com.sdp.enterprise.qualification.FirstReviewCommand.BrandLink;
import com.sdp.enterprise.qualification.FirstReviewCommand.CategoryConclusion;
import com.sdp.enterprise.qualification.FirstReviewCommand.MaterialCheck;
import com.sdp.enterprise.qualification.MillQualification.RevokeProposal;
import com.sdp.enterprise.qualification.QualificationCategoryLookup.CategoryOption;
import com.sdp.enterprise.qualification.QualificationOpsViews.ApplicationDetail;
import com.sdp.enterprise.qualification.QualificationOpsViews.ApplicationListItem;
import com.sdp.enterprise.qualification.QualificationOpsViews.QualificationListItem;
import com.sdp.enterprise.qualification.QualificationOpsViews.QualificationListScope;
import com.sdp.enterprise.qualification.persistence.biz.JdbcMaterialItemStore;
import com.sdp.enterprise.qualification.persistence.biz.JdbcQualificationApplicationStore;
import com.sdp.enterprise.qualification.persistence.biz.JdbcQualificationApplicationStore.Filter;
import com.sdp.enterprise.qualification.persistence.biz.JdbcQualificationStore;
import com.sdp.ports.PortErrorCode;
import com.sdp.ports.certification.EnterpriseCertification;
import com.sdp.ports.certification.EnterpriseCertificationPort;
import com.sdp.ports.storage.DownloadLink;
import com.sdp.ports.storage.ObjectStoragePort;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 运营对厂家资格的审核和管理（SM-01 里运营触发的转换，OP-25）：初审、复核、发起到期复核、暂停、恢复、撤销，
 * 以及审核页要看的列表、详情和证明材料。
 *
 * <p>每个改动都是：先按 {@link QualificationStateMachine} 和 {@link QualificationRules} 判断能不能做，不能的在留痕之前就拒绝；
 * 在一个业务库事务里带条件更新申请和资格（库里的状态和版本号还是刚读到的才改，并发时只有一个成功，别的报 3754）、
 * 写审核与变更记录、发布通知；整个过程留痕，填被操作的企业。
 *
 * <p>两个人：复核的人不能是初审的人（3763）；撤销由一人提出、另一人确认以后才生效（原型：撤销须另一人复核后生效）。
 * SM-01 里没有“撤销待确认”这个状态，所以提出以后资格的状态不变，只记下谁提出的、原因和依据。
 *
 * <p>首次申请复核通过：同一个事务里登记资格大类和有效期、把决定关联的品牌登记到这家厂家名下、记下核对过的关联企业、
 * 给企业建上游档案和购买主体（{@link EnterpriseProfileService#ensureIdentityInTransaction}）。
 * 到期复核通过：按复核的结论更新登记的大类和品牌，延续有效期；资格是已到期的同时回到已通过。
 *
 * <p>权限：权限矩阵的“厂家资格审核”。看单份申请的详情、打开证明材料留痕。
 */
public class QualificationReviewService {

    private static final Logger log = LoggerFactory.getLogger(QualificationReviewService.class);
    /** 列表一页最多多少条。 */
    public static final int MAX_PAGE_SIZE = 100;

    private static final int BATCH = JdbcQualificationStore.MAX_IDS;

    private final JdbcQualificationStore qualifications;
    private final JdbcQualificationApplicationStore applications;
    private final JdbcMaterialItemStore items;
    private final QualificationCategoryLookup categories;
    private final QualificationReader reader;
    private final QualificationNotifier notifier;
    private final EnterpriseProfileService profiles;
    private final Supplier<Optional<EnterpriseCertificationPort>> certification;
    private final Supplier<Optional<ObjectStoragePort>> storage;
    private final QualificationProperties properties;
    private final IdGenerator ids;
    private final AuditLogger auditLogger;
    private final TransactionOperations bizTransaction;
    private final Clock clock;
    /** “复核通过”的领域事件交给谁；应用里没有人要时什么都不做。 */
    private volatile Consumer<QualificationApproved> approvedPublisher = event -> { };
    /** “资格变更”的申请有了结论以后交给谁；应用里没有可见范围变更时什么都不做。 */
    private volatile QualificationChangeReviewHook changeReviewHook = QualificationChangeReviewHook.NONE;

    public QualificationReviewService(JdbcQualificationStore qualifications,
            JdbcQualificationApplicationStore applications, JdbcMaterialItemStore items,
            QualificationCategoryLookup categories, QualificationReader reader, QualificationNotifier notifier,
            EnterpriseProfileService profiles, Supplier<Optional<EnterpriseCertificationPort>> certification,
            Supplier<Optional<ObjectStoragePort>> storage, QualificationProperties properties, IdGenerator ids,
            AuditLogger auditLogger, TransactionOperations bizTransaction, Clock clock) {
        this.qualifications = qualifications;
        this.applications = applications;
        this.items = items;
        this.categories = categories;
        this.reader = reader;
        this.notifier = notifier;
        this.profiles = profiles;
        this.certification = certification;
        this.storage = storage;
        this.properties = properties;
        this.ids = ids;
        this.auditLogger = auditLogger;
        this.bizTransaction = bizTransaction;
        this.clock = clock;
    }

    /**
     * 申请列表的一页。给了状态：这个状态的申请，按最近提交时间从新到旧；没给：全部申请，按申请标识从大到小。
     *
     * @param type     只看这种类型；不限传 null
     * @param steel    true 只看申报了钢材的，false 只看申报了非钢材的；不限传 null
     * @param keyword  企业名称里含这几个字；不限传 null
     * @param cursor   上一页返回的 nextCursor；第一页传 null。换了筛选条件要从第一页重新取
     * @param pageSize 1 到 {@link #MAX_PAGE_SIZE}
     */
    public KeysetPage<ApplicationListItem> page(ApplicationStatus status, ApplicationType type, Boolean steel,
            String keyword, String cursor, int pageSize) {
        Permissions.require(Feature.OP_QUALIFICATION_REVIEW, AccessLevel.READ);
        requirePageSize(pageSize);
        Filter filter = new Filter(type, steel, EnterpriseText.optional(keyword));
        boolean first = cursor == null || cursor.isBlank();
        List<QualificationApplication> rows;
        if (status == null) {
            long beforeId = first ? Long.MAX_VALUE : (Long) KeysetCursor.decode(cursor, Long.class).get(0);
            rows = applications.pageAll(filter, beforeId, pageSize + 1);
        } else if (first) {
            rows = applications.pageByStatus(status, filter, null, 0, pageSize + 1);
        } else {
            List<Object> after = KeysetCursor.decode(cursor, LocalDateTime.class, Long.class);
            rows = applications.pageByStatus(status, filter, (LocalDateTime) after.get(0), (Long) after.get(1),
                    pageSize + 1);
        }
        boolean more = rows.size() > pageSize;
        List<QualificationApplication> shown = more ? rows.subList(0, pageSize) : rows;
        String next = null;
        if (more) {
            QualificationApplication last = shown.get(pageSize - 1);
            next = KeysetCursor.encode(status == null ? List.of(last.applicationId())
                    : List.of(last.submittedAt(), last.applicationId()));
        }
        return new KeysetPage<>(listItems(shown), next);
    }

    /** 一份申请的详情。没有这份申请报 3752。查看留痕。 */
    public ApplicationDetail detail(long applicationId) {
        Permissions.require(Feature.OP_QUALIFICATION_REVIEW, AccessLevel.READ);
        QualificationApplication application = requireApplication(applicationId);
        auditLogger.record(AuditEvent.of(AuditAction.DATA_QUERY)
                .object(QualificationSupport.OBJECT_APPLICATION, applicationId)
                .targetEnterprise(application.enterpriseId()).summary("查看厂家资格申请").build());
        return detailOf(application);
    }

    /**
     * 给一份证明材料生成限时下载地址。材料必须是这份申请最近一次提交用到的。打开留痕。
     *
     * @throws BizException 3752 没有这份申请；3758 这份申请没有用到这份材料；5002 对象存储没有接入
     */
    public DownloadLink materialLink(long applicationId, long materialId) {
        Permissions.require(Feature.OP_QUALIFICATION_REVIEW, AccessLevel.READ);
        QualificationApplication application = requireApplication(applicationId);
        ApplicationMaterial used = applications.usages(applicationId, application.submitSeq()).stream()
                .filter(material -> material.materialId() == materialId).findFirst()
                .orElseThrow(() -> new BizException(QualificationErrorCode.QUALIFICATION_MATERIAL_INVALID));
        ObjectStoragePort port = storage.get().orElseThrow(
                () -> new BizException(CommonErrorCode.SERVICE_UNAVAILABLE, "对象存储没有接入，暂时不能查看"));
        auditLogger.record(AuditEvent.of(AuditAction.DATA_QUERY)
                .object(QualificationSupport.OBJECT_APPLICATION, applicationId)
                .targetEnterprise(application.enterpriseId()).summary("查看厂家资格申请的证明材料").build());
        return port.createDownloadLink(used.material().objectKey(), properties.getMaterialLinkTtl());
    }

    /**
     * 初审（SM-01 的“要求补充”“初审驳回”“初审通过”）。
     *
     * @throws BizException 3753 申请不在待初审；3761 没有写依据；3762 通过的条件没有满足；2003 结论不是初审能给的；
     *                      并发时没改到报 3754
     */
    public ApplicationDetail firstReview(long applicationId, FirstReviewCommand command) {
        CurrentUser operator = Permissions.require(Feature.OP_QUALIFICATION_REVIEW, AccessLevel.OPERATE);
        QualificationApplication application = requireApplication(applicationId);
        MillQualification qualification = requireQualification(application.qualificationId());
        QualificationTransition transition = firstTransition(command.result());
        ApplicationStatus applicationTarget = QualificationStateMachine.applicationTarget(application.status(),
                transition, QualificationActor.OPERATOR);
        boolean renewal = application.renewal();
        boolean change = application.change();
        if (change && command.result() == ReviewResult.SUPPLEMENT) {
            throw new BizException(QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED,
                    "资格变更的申请不能要求补充：材料不够就驳回，由厂家重新申请");
        }
        // 到期复核和资格变更的申请在审的时候资格照常有效，资格的状态不跟着申请走
        boolean detached = renewal || change;
        QualificationStatus target = detached ? qualification.status()
                : QualificationStateMachine.target(qualification.status(), transition, QualificationActor.OPERATOR);
        String basis = QualificationRules.requireBasis(command.basis());
        ApplicationView view = reader.applicationView(application);
        List<String> affiliates = QualificationRules.names(command.affiliates());
        LocalDate today = QualificationSupport.today(clock);
        boolean pass = command.result() == ReviewResult.PASS;
        if (pass) {
            Map<String, CategoryOption> catalog = categories.lookup(
                    view.categories().stream().map(ApplicationCategory::categoryCode).toList());
            List<String> blockers = QualificationRules.firstPassBlockers(view, command, catalog, today);
            if (!blockers.isEmpty()) {
                throw new BizException(QualificationErrorCode.QUALIFICATION_REVIEW_INCOMPLETE,
                        "初审通过的条件还没有满足：" + String.join("；", blockers));
            }
        }

        AuditEvent event = AuditEvent.of(AuditAction.QUALIFICATION_REVIEW)
                .object(QualificationSupport.OBJECT_APPLICATION, applicationId)
                .targetEnterprise(application.enterpriseId())
                .summary("厂家资格" + kindWord(application) + "初审：" + command.result().label())
                .reason(basis).build();
        auditLogger.run(event, op -> bizTransaction.executeWithoutResult(tx -> {
            LocalDateTime now = EnterpriseTime.now(clock);
            writeConclusions(view, command, now);
            QualificationApplication next = new QualificationApplication(application.applicationId(),
                    application.applicationNo(), application.qualificationId(), application.enterpriseId(),
                    application.enterpriseName(), application.type(), applicationTarget,
                    application.statusVersion() + 1, application.hasSteel(), application.hasNonSteel(),
                    application.submitSeq(), application.submittedBy(), application.submittedByName(),
                    application.firstSubmittedAt(), application.submittedAt(), application.affiliates(),
                    operator.userId(), QualificationSupport.nameOf(operator), now, null, null, null, basis,
                    command.checks(), affiliates, pass && !change ? command.validTo() : null,
                    applicationTarget == ApplicationStatus.REJECTED ? now : null);
            if (!applications.update(application, next, now)) {
                throw new BizException(QualificationErrorCode.QUALIFICATION_STATUS_CONFLICT);
            }
            MillQualification after = qualification;
            if (!detached) {
                after = QualificationSupport.changed(qualification, target, null,
                        target == QualificationStatus.REJECTED ? basis : null, null, now);
                if (!qualifications.update(qualification, after, now)) {
                    throw new BizException(QualificationErrorCode.QUALIFICATION_STATUS_CONFLICT);
                }
            }
            insertRecord(qualification, application, RecordStep.FIRST_REVIEW, command.result(), after.status(),
                    operator, null, basis, now);
            QualificationApplication saved = requireApplication(applicationId);
            if (pass) {
                notifier.pendingSecondReview(saved);
            } else {
                notifier.reviewResult(saved, QualificationNotifier.resultWord(command.result()));
            }
            if (change && applicationTarget == ApplicationStatus.REJECTED) {
                changeReviewHook.rejected(saved, operator, basis, now);
            }
            op.before(QualificationSupport.values(qualification, application, null));
            op.after(QualificationSupport.values(after, saved,
                    applications.categories(applicationId, saved.submitSeq())));
        }));
        return detailOf(requireApplication(applicationId));
    }

    /**
     * 复核（SM-01 的“复核退回”“复核驳回”“复核通过”，到期复核通过时是“到期复核通过，延续有效期”或已到期以后的“复核通过”）。
     *
     * @throws BizException 3753 申请不在待复核，或者资格现在的状态不能通过（已暂停的要先恢复）；3761 没有写依据；
     *                      3763 复核的人就是初审的人；3765 初审拟定的有效期至已经不晚于今天（退回初审重新拟定）；
     *                      3764 要关联的品牌已经登记在别的厂家名下；3281 企业没有通过企业认证；5660 认证服务没有接入；
     *                      2003 结论不是复核能给的；并发时没改到报 3754
     */
    public ApplicationDetail secondReview(long applicationId, ReviewResult result, String basisText) {
        CurrentUser operator = Permissions.require(Feature.OP_QUALIFICATION_REVIEW, AccessLevel.OPERATE);
        QualificationApplication application = requireApplication(applicationId);
        MillQualification qualification = requireQualification(application.qualificationId());
        QualificationTransition step = secondTransition(result);
        ApplicationStatus applicationTarget = QualificationStateMachine.applicationTarget(application.status(), step,
                QualificationActor.OPERATOR);
        boolean renewal = application.renewal();
        boolean change = application.change();
        boolean pass = result == ReviewResult.PASS;
        QualificationTransition transition = renewal && pass
                ? QualificationStateMachine.renewalPassFrom(qualification.status()) : step;
        QualificationStatus target = change || (renewal && !pass) ? qualification.status()
                : QualificationStateMachine.target(qualification.status(), transition, QualificationActor.OPERATOR);
        String basis = QualificationRules.requireBasis(basisText);
        QualificationRules.requireAnotherReviewer(application.firstReviewerId(), operator.userId());
        ApplicationView view = reader.applicationView(application);
        LocalDate today = QualificationSupport.today(clock);
        EnterpriseCertification cert = null;
        if (pass && change) {
            // 新大类登记在现在的资格下面：资格已经不是有效的（暂停、到期、撤销），通过了也登记不上
            if (!qualification.validOn(today)) {
                throw new BizException(QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED,
                        "厂家资格现在不是有效的，资格变更不能通过");
            }
            if (view.categories().stream().noneMatch(ApplicationCategory::registered)) {
                throw new BizException(QualificationErrorCode.QUALIFICATION_REVIEW_INCOMPLETE);
            }
        } else if (pass) {
            QualificationRules.requireValidTo(application.grantedValidTo(), today);
            if (view.categories().stream().noneMatch(ApplicationCategory::registered)) {
                throw new BizException(QualificationErrorCode.QUALIFICATION_REVIEW_INCOMPLETE);
            }
            requireNoBrandClash(view);
            cert = requireCertified(application.enterpriseId());
        }
        EnterpriseCertification certified = cert;

        AuditEvent event = AuditEvent.of(AuditAction.QUALIFICATION_REVIEW)
                .object(QualificationSupport.OBJECT_APPLICATION, applicationId)
                .targetEnterprise(application.enterpriseId())
                .summary("厂家资格" + kindWord(application) + "复核：" + result.label())
                .reason(basis).build();
        auditLogger.run(event, op -> bizTransaction.executeWithoutResult(tx -> {
            LocalDateTime now = EnterpriseTime.now(clock);
            QualificationApplication next = new QualificationApplication(application.applicationId(),
                    application.applicationNo(), application.qualificationId(), application.enterpriseId(),
                    application.enterpriseName(), application.type(), applicationTarget,
                    application.statusVersion() + 1, application.hasSteel(), application.hasNonSteel(),
                    application.submitSeq(), application.submittedBy(), application.submittedByName(),
                    application.firstSubmittedAt(), application.submittedAt(), application.affiliates(),
                    application.firstReviewerId(), application.firstReviewerName(), application.firstReviewedAt(),
                    operator.userId(), QualificationSupport.nameOf(operator), now, basis,
                    application.reviewChecks(), application.registeredAffiliates(), application.grantedValidTo(),
                    applicationTarget.open() ? null : now);
            if (!applications.update(application, next, now)) {
                throw new BizException(QualificationErrorCode.QUALIFICATION_STATUS_CONFLICT);
            }
            MillQualification after = qualification;
            if (change) {
                // 资格不动：登记新大类是可见范围变更单到生效日的事
            } else if (pass) {
                after = grant(qualification, application, view, renewal, today, now);
                profiles.ensureIdentityInTransaction(certified, IdentityType.UPSTREAM, null, now);
            } else if (!renewal) {
                after = QualificationSupport.changed(qualification, target, null,
                        target == QualificationStatus.REJECTED ? basis : null, null, now);
            }
            if (after != qualification && !qualifications.update(qualification, after, now)) {
                throw new BizException(QualificationErrorCode.QUALIFICATION_STATUS_CONFLICT);
            }
            insertRecord(qualification, application, RecordStep.SECOND_REVIEW, result, after.status(), operator,
                    null, basis, now);
            QualificationApplication saved = requireApplication(applicationId);
            if (result == ReviewResult.RETURN) {
                notifier.pendingFirstReview(saved);
            } else {
                notifier.reviewResult(saved, QualificationNotifier.resultWord(result));
            }
            if (change && pass) {
                changeReviewHook.passed(saved,
                        view.categories().stream().filter(ApplicationCategory::registered).toList(), operator,
                        basis, now);
            } else if (change && applicationTarget == ApplicationStatus.REJECTED) {
                changeReviewHook.rejected(saved, operator, basis, now);
            }
            op.before(QualificationSupport.values(qualification, application, null));
            op.after(QualificationSupport.values(after, saved, view.categories()));
        }));
        if (pass && !change) {
            publishApproved(new QualificationApproved(qualification.qualificationId(), application.enterpriseId(),
                    applicationId, application.applicationNo(), renewal,
                    view.categories().stream().filter(ApplicationCategory::registered)
                            .map(ApplicationCategory::categoryCode).toList(),
                    view.brands().stream().filter(brand -> Boolean.TRUE.equals(brand.linkDecision()))
                            .map(brand -> new QualificationApproved.ApprovedBrand(brand.brandName(),
                                    brand.categoryCodes(), brand.proofType())).toList()));
        }
        return detailOf(requireApplication(applicationId));
    }

    /**
     * “复核通过”的领域事件交给谁（{@link QualificationApproved}）。由自动配置接到 Spring 的事件发布上；不设就不发。
     */
    public void setApprovedPublisher(Consumer<QualificationApproved> approvedPublisher) {
        this.approvedPublisher = Objects.requireNonNull(approvedPublisher, "approvedPublisher");
    }

    /**
     * “资格变更”的申请有了结论以后交给谁接着办（{@link QualificationChangeReviewHook}）。由可见范围变更的自动配置接上；
     * 不设就什么都不做。
     */
    public void setChangeReviewHook(QualificationChangeReviewHook changeReviewHook) {
        this.changeReviewHook = Objects.requireNonNull(changeReviewHook, "changeReviewHook");
    }

    /** 留痕摘要里这份申请的叫法。 */
    private static String kindWord(QualificationApplication application) {
        if (application.renewal()) {
            return "到期复核的";
        }
        return application.change() ? "资格变更的" : "申请的";
    }

    /** 复核已经生效了：订阅方出什么错都不能让这次复核看起来没成。 */
    private void publishApproved(QualificationApproved event) {
        try {
            approvedPublisher.accept(event);
        } catch (RuntimeException e) {
            log.error("厂家资格复核通过的事件有订阅方处理失败，复核本身已经生效：申请 {}，企业 {}", event.applicationNo(),
                    event.enterpriseId(), e);
        }
    }

    /**
     * “到期复核与资格状态”的一页。
     *
     * @param cursor   上一页返回的 nextCursor；第一页传 null。换了范围要从第一页重新取
     * @param pageSize 1 到 {@link #MAX_PAGE_SIZE}
     */
    public KeysetPage<QualificationListItem> pageQualifications(QualificationListScope scope, String cursor,
            int pageSize) {
        Permissions.require(Feature.OP_QUALIFICATION_REVIEW, AccessLevel.READ);
        requirePageSize(pageSize);
        LocalDate today = QualificationSupport.today(clock);
        boolean first = cursor == null || cursor.isBlank();
        List<MillQualification> rows;
        if (scope == QualificationListScope.EXPIRING) {
            LocalDate until = today.plusDays(properties.renewalWindowDays());
            if (first) {
                rows = qualifications.pageExpiring(until, null, 0, pageSize + 1);
            } else {
                List<Object> after = KeysetCursor.decode(cursor, LocalDate.class, Long.class);
                rows = qualifications.pageExpiring(until, (LocalDate) after.get(0), (Long) after.get(1),
                        pageSize + 1);
            }
        } else {
            long beforeId = first ? Long.MAX_VALUE : (Long) KeysetCursor.decode(cursor, Long.class).get(0);
            rows = switch (scope) {
                case GRANTED -> qualifications.pageGranted(beforeId, pageSize + 1);
                case SUSPENDED -> qualifications.pageByStatus(QualificationStatus.SUSPENDED, beforeId, pageSize + 1);
                case EXPIRED -> qualifications.pageByStatus(QualificationStatus.EXPIRED, beforeId, pageSize + 1);
                case REVOKED -> qualifications.pageByStatus(QualificationStatus.REVOKED, beforeId, pageSize + 1);
                case EXPIRING -> throw new IllegalStateException();
            };
        }
        boolean more = rows.size() > pageSize;
        List<MillQualification> shown = more ? rows.subList(0, pageSize) : rows;
        String next = null;
        if (more) {
            MillQualification last = shown.get(pageSize - 1);
            next = KeysetCursor.encode(scope == QualificationListScope.EXPIRING
                    ? List.of(last.validTo(), last.qualificationId()) : List.of(last.qualificationId()));
        }
        return new KeysetPage<>(qualificationItems(shown, today), next);
    }

    /** 一份资格现在的样子。没有报 3751。查看留痕。 */
    public QualificationView qualification(long qualificationId) {
        Permissions.require(Feature.OP_QUALIFICATION_REVIEW, AccessLevel.READ);
        MillQualification qualification = requireQualification(qualificationId);
        auditLogger.record(AuditEvent.of(AuditAction.DATA_QUERY)
                .object(QualificationSupport.OBJECT_QUALIFICATION, qualificationId)
                .targetEnterprise(qualification.enterpriseId()).summary("查看厂家资格").build());
        return reader.viewOf(qualification, QualificationSupport.today(clock));
    }

    /**
     * 运营发起到期复核：给已通过或已到期的资格建一份到期复核的申请，直接进待初审。申报的内容照现在登记的资格大类、
     * 品牌和上一次通过时的证明材料抄过来；厂家在提醒期里自己提交了材料的，不用再发起。资格的状态不变。
     *
     * @return 新建的申请的详情
     * @throws BizException 3751 没有这份资格；3753 资格不是已通过、已到期；3766 已经有一份到期复核在审
     */
    public ApplicationDetail startRenewal(long qualificationId) {
        CurrentUser operator = Permissions.require(Feature.OP_QUALIFICATION_REVIEW, AccessLevel.OPERATE);
        MillQualification qualification = requireQualification(qualificationId);
        QualificationStateMachine.renewalPassFrom(qualification.status());
        QualificationApplication current = applications.find(qualification.currentApplicationId()).orElse(null);
        if (current != null && current.renewal() && current.status().open()) {
            throw new BizException(QualificationErrorCode.QUALIFICATION_RENEWAL_IN_PROGRESS);
        }
        List<RegisteredCategory> registered = reader.activeCategories(qualificationId);
        if (registered.isEmpty()) {
            throw new BizException(QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED);
        }
        List<ApplicationBrand> brands = applications.registeredBrandsOf(qualification.enterpriseId());
        long applicationId = ids.nextId();

        AuditEvent event = AuditEvent.of(AuditAction.QUALIFICATION_STATUS_CHANGE)
                .object(QualificationSupport.OBJECT_QUALIFICATION, qualificationId)
                .targetEnterprise(qualification.enterpriseId()).summary("厂家资格：发起到期复核").build();
        auditLogger.run(event, op -> bizTransaction.executeWithoutResult(tx -> {
            LocalDateTime now = EnterpriseTime.now(clock);
            QualificationApplication created = new QualificationApplication(applicationId,
                    QualificationSupport.applicationNo(applicationId, now.toLocalDate()), qualificationId,
                    qualification.enterpriseId(), qualification.enterpriseName(), ApplicationType.RENEWAL,
                    ApplicationStatus.PENDING_FIRST, 1, registered.stream().anyMatch(RegisteredCategory::steel),
                    registered.stream().anyMatch(category -> !category.steel()), 1, operator.userId(),
                    QualificationSupport.nameOf(operator), now, now, qualification.affiliates(), null, null, null,
                    null, null, null, null, Map.of(), List.of(), null, null);
            applications.insert(created, now);
            applications.insertCategories(applicationId, 1, registered.stream()
                    .map(category -> new ApplicationCategory(category.categoryCode(), category.steel(),
                            category.productIds(), null, List.of()))
                    .toList(), now);
            List<ApplicationBrand> copied = new ArrayList<>();
            for (ApplicationBrand brand : brands) {
                copied.add(new ApplicationBrand(ids.nextId(), brand.enterpriseId(), brand.brandName(),
                        brand.categoryCodes(), brand.proofType(), brand.aliases(), null, false));
            }
            if (!copied.isEmpty()) {
                applications.insertBrands(applicationId, 1, copied, now);
            }
            List<ApplicationMaterial> materials = lastGrantedMaterials(registered);
            if (!materials.isEmpty()) {
                applications.insertUsages(applicationId, 1, materials.stream()
                        .map(material -> new ApplicationMaterial(material.material(), material.itemId(),
                                material.categoryCode(), null))
                        .toList(), now);
            }
            MillQualification after = QualificationSupport.withApplication(qualification, applicationId);
            if (!qualifications.update(qualification, after, now)) {
                throw new BizException(QualificationErrorCode.QUALIFICATION_STATUS_CONFLICT);
            }
            insertRecord(qualification, created, RecordStep.RENEWAL_START, null, qualification.status(), operator,
                    null, null, now);
            notifier.pendingFirstReview(created);
            op.before(QualificationSupport.values(qualification));
            op.after(QualificationSupport.values(after, created, null));
        }));
        return detailOf(requireApplication(applicationId));
    }

    /**
     * 暂停资格（SM-01 的“运营暂停”）。
     *
     * @throws BizException 3751 没有这份资格；3753 资格不是已通过；2002 没有选原因；3761 没有写依据
     */
    public QualificationView suspend(long qualificationId, SuspendReason reason, String basisText) {
        CurrentUser operator = Permissions.require(Feature.OP_QUALIFICATION_REVIEW, AccessLevel.OPERATE);
        MillQualification qualification = requireQualification(qualificationId);
        QualificationStatus target = QualificationStateMachine.target(qualification.status(),
                QualificationTransition.SUSPEND, QualificationActor.OPERATOR);
        requireReason(reason);
        String basis = QualificationRules.requireBasis(basisText);
        change(qualification, operator, RecordStep.SUSPEND, "暂停", reason, basis, now -> QualificationSupport
                .changed(qualification, target, reason, basis, null, now),
                after -> notifier.statusChanged(after, QualificationNotifier.STATUS_SUSPENDED));
        return viewOf(qualificationId);
    }

    /**
     * 恢复暂停的资格（SM-01 的“恢复”）。依据可以不写。恢复以后有效期不变；有效期已经过了的，到期任务会把它改成已到期。
     *
     * @throws BizException 3751 没有这份资格；3753 资格不是已暂停
     */
    public QualificationView resume(long qualificationId, String basisText) {
        CurrentUser operator = Permissions.require(Feature.OP_QUALIFICATION_REVIEW, AccessLevel.OPERATE);
        MillQualification qualification = requireQualification(qualificationId);
        QualificationStatus target = QualificationStateMachine.target(qualification.status(),
                QualificationTransition.RESUME, QualificationActor.OPERATOR);
        String basis = EnterpriseText.optional(basisText);
        change(qualification, operator, RecordStep.RESUME, "恢复", null, basis, now -> QualificationSupport
                .changed(qualification, target, null, basis, null, now), after -> { });
        return viewOf(qualificationId);
    }

    /**
     * 提出撤销资格。资格的状态不变，等另一人确认。
     *
     * @throws BizException 3751 没有这份资格；3753 资格不是已通过、已暂停，或者已经有人提出了撤销；2002 没有选原因；
     *                      3761 没有写依据
     */
    public QualificationView proposeRevoke(long qualificationId, SuspendReason reason, String basisText) {
        CurrentUser operator = Permissions.require(Feature.OP_QUALIFICATION_REVIEW, AccessLevel.OPERATE);
        MillQualification qualification = requireQualification(qualificationId);
        QualificationStateMachine.revocationFrom(qualification.status());
        if (qualification.revokeProposal() != null) {
            throw new BizException(QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED,
                    "已经有人提出了撤销，正在等另一人确认");
        }
        requireReason(reason);
        String basis = QualificationRules.requireBasis(basisText);
        change(qualification, operator, RecordStep.REVOKE_PROPOSE, "提出撤销", reason, basis,
                now -> QualificationSupport.proposed(qualification, new RevokeProposal(operator.userId(),
                        QualificationSupport.nameOf(operator), now, reason, basis)),
                after -> { });
        return viewOf(qualificationId);
    }

    /**
     * 另一人对提出的撤销下结论。确认：资格改成已撤销（SM-01 的“运营撤销”），登记在这家厂家名下的品牌取消，
     * 还没有结论的到期复核一并结束。不同意：撤销的提议作废，资格不变。
     *
     * @param basisText 不同意时要写依据（3761）；确认时可以不写
     * @throws BizException 3751 没有这份资格；3753 没有待确认的撤销；3763 确认的人就是提出的人
     */
    public QualificationView decideRevoke(long qualificationId, boolean confirm, String basisText) {
        CurrentUser operator = Permissions.require(Feature.OP_QUALIFICATION_REVIEW, AccessLevel.OPERATE);
        MillQualification qualification = requireQualification(qualificationId);
        RevokeProposal proposal = qualification.revokeProposal();
        if (proposal == null) {
            throw new BizException(QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED, "没有待确认的撤销");
        }
        if (proposal.proposedBy() == operator.userId()) {
            throw new BizException(QualificationErrorCode.QUALIFICATION_SECOND_REVIEWER_SAME,
                    "撤销须由提出的人以外的另一人确认");
        }
        if (!confirm) {
            String basis = QualificationRules.requireBasis(basisText);
            change(qualification, operator, RecordStep.REVOKE_DECLINE, "不同意撤销", proposal.reason(), basis,
                    now -> QualificationSupport.proposed(qualification, null), after -> { });
            return viewOf(qualificationId);
        }
        QualificationStatus target = QualificationStateMachine.target(qualification.status(),
                QualificationStateMachine.revocationFrom(qualification.status()), QualificationActor.OPERATOR);
        String note = EnterpriseText.optional(basisText);
        String basis = note == null ? proposal.basis() : proposal.basis() + "；确认：" + note;
        String recorded = basis.length() > QualificationRules.MAX_BASIS_LENGTH
                ? basis.substring(0, QualificationRules.MAX_BASIS_LENGTH) : basis;
        change(qualification, operator, RecordStep.REVOKE, "撤销", proposal.reason(), recorded,
                now -> {
                    applications.unregisterBrands(qualification.enterpriseId(), now);
                    closeOpenRenewal(qualification, operator, now);
                    return QualificationSupport.changed(qualification, target, proposal.reason(), proposal.basis(),
                            null, now);
                }, after -> notifier.statusChanged(after, QualificationNotifier.STATUS_REVOKED));
        return viewOf(qualificationId);
    }

    /** 全部资格的审核与变更记录（页面下方的“操作记录”），新的在前。 */
    public KeysetPage<ReviewRecord> records(String cursor, int pageSize) {
        Permissions.require(Feature.OP_QUALIFICATION_REVIEW, AccessLevel.READ);
        requirePageSize(pageSize);
        long beforeId = cursor == null || cursor.isBlank() ? Long.MAX_VALUE
                : (Long) KeysetCursor.decode(cursor, Long.class).get(0);
        List<ReviewRecord> rows = qualifications.pageRecords(beforeId, pageSize + 1);
        boolean more = rows.size() > pageSize;
        List<ReviewRecord> shown = more ? rows.subList(0, pageSize) : rows;
        return new KeysetPage<>(shown, more ? KeysetCursor.encode(List.of(shown.get(pageSize - 1).recordId())) : null);
    }

    /** 状态变更的共同步骤：留痕、事务里带条件更新、写记录、发通知。 */
    private void change(MillQualification qualification, CurrentUser operator, RecordStep step, String what,
            SuspendReason reason, String basis, java.util.function.Function<LocalDateTime, MillQualification> next,
            java.util.function.Consumer<MillQualification> notify) {
        AuditEvent.Builder event = AuditEvent.of(AuditAction.QUALIFICATION_STATUS_CHANGE)
                .object(QualificationSupport.OBJECT_QUALIFICATION, qualification.qualificationId())
                .targetEnterprise(qualification.enterpriseId()).summary("厂家资格：" + what
                        + (reason == null ? "" : "（" + reason.label() + "）"));
        if (basis != null) {
            event.reason(basis);
        }
        auditLogger.run(event.build(), op -> bizTransaction.executeWithoutResult(tx -> {
            LocalDateTime now = EnterpriseTime.now(clock);
            MillQualification after = next.apply(now);
            if (!qualifications.update(qualification, after, now)) {
                throw new BizException(QualificationErrorCode.QUALIFICATION_STATUS_CONFLICT);
            }
            insertRecord(qualification, null, step, null, after.status(), operator, reason, basis, now);
            MillQualification saved = requireQualification(qualification.qualificationId());
            notify.accept(saved);
            op.before(QualificationSupport.values(qualification));
            op.after(QualificationSupport.values(saved));
        }));
    }

    /** 复核通过时改资格：登记大类、品牌、关联企业和有效期。返回资格改完以后的样子（还没有写库）。 */
    private MillQualification grant(MillQualification qualification, QualificationApplication application,
            ApplicationView view, boolean renewal, LocalDate today, LocalDateTime now) {
        long qualificationId = qualification.qualificationId();
        LocalDate validTo = application.grantedValidTo();
        Map<String, RegisteredCategory> existing = new HashMap<>();
        qualifications.categoriesOf(qualificationId).forEach(row -> existing.put(row.categoryCode(), row));
        Set<String> granted = new HashSet<>();
        boolean steel = false;
        boolean nonSteel = false;
        for (ApplicationCategory category : view.categories()) {
            if (!category.registered()) {
                continue;
            }
            RegisteredCategory old = existing.get(category.categoryCode());
            if (renewal && old != null && !old.active()) {
                // 到期复核申报的都是当时登记着的大类；现在不在了，只能是在审期间经可见范围变更移出的，不再登记回来
                continue;
            }
            granted.add(category.categoryCode());
            steel |= category.steel();
            nonSteel |= !category.steel();
            LocalDate from = renewal && old != null && old.active() ? old.validFrom() : today;
            qualifications.registerCategory(new RegisteredCategory(qualificationId, qualification.enterpriseId(),
                    category.categoryCode(), category.steel(), category.verifiedProductIds(), true, from, validTo,
                    application.applicationId()), now);
        }
        for (RegisteredCategory old : existing.values()) {
            if (!old.active() || granted.contains(old.categoryCode())) {
                continue;
            }
            if (renewal && addedByChangeAfter(old, application)) {
                // 这份到期复核提交以后才经资格变更登记的大类：这次没有申报不代表不要了，留着，有效期跟着延续
                qualifications.registerCategory(new RegisteredCategory(qualificationId, qualification.enterpriseId(),
                        old.categoryCode(), old.steel(), old.productIds(), true, old.validFrom(), validTo,
                        old.sourceApplicationId()), now);
                granted.add(old.categoryCode());
                steel |= old.steel();
                nonSteel |= !old.steel();
                continue;
            }
            qualifications.removeCategory(qualificationId, old.categoryCode(), application.applicationId(), now);
        }
        if (granted.isEmpty()) {
            throw new BizException(QualificationErrorCode.QUALIFICATION_REVIEW_INCOMPLETE,
                    "申报的资格品类在审核期间都已经移出，没有可以登记的资格品类");
        }
        applications.unregisterBrands(qualification.enterpriseId(), now);
        applications.registerBrands(application.applicationId(), application.submitSeq(), now);
        boolean statusChanged = qualification.status() != QualificationStatus.APPROVED;
        return new MillQualification(qualificationId, qualification.enterpriseId(), qualification.enterpriseName(),
                QualificationStatus.APPROVED, qualification.statusVersion() + 1, steel, nonSteel,
                renewal && qualification.validFrom() != null ? qualification.validFrom() : today, validTo, null,
                null, application.registeredAffiliates(), qualification.currentApplicationId(), null,
                statusChanged ? null : qualification.revokeProposal(),
                statusChanged ? now : qualification.statusChangedAt(), qualification.createdAt());
    }

    /** 这个登记着的大类是不是在这份到期复核最近一次提交以后，才由一份“资格变更”的申请登记上的。 */
    private boolean addedByChangeAfter(RegisteredCategory category, QualificationApplication renewalApplication) {
        return applications.find(category.sourceApplicationId()).filter(QualificationApplication::change)
                .flatMap(source -> changeReviewHook.registeredAt(source.applicationId()))
                .filter(registeredAt -> registeredAt.isAfter(renewalApplication.submittedAt())).isPresent();
    }

    /** 资格被撤销时，还没有结论的到期复核一并结束（申请标成已驳回，写明是因为资格被撤销）。 */
    private void closeOpenRenewal(MillQualification qualification, CurrentUser operator, LocalDateTime now) {
        QualificationApplication current = applications.find(qualification.currentApplicationId()).orElse(null);
        if (current == null || !current.renewal() || !current.status().open()) {
            return;
        }
        QualificationApplication closed = new QualificationApplication(current.applicationId(),
                current.applicationNo(), current.qualificationId(), current.enterpriseId(), current.enterpriseName(),
                current.type(), ApplicationStatus.REJECTED, current.statusVersion() + 1, current.hasSteel(),
                current.hasNonSteel(), current.submitSeq(), current.submittedBy(), current.submittedByName(),
                current.firstSubmittedAt(), current.submittedAt(), current.affiliates(), current.firstReviewerId(),
                current.firstReviewerName(), current.firstReviewedAt(), current.secondReviewerId(),
                current.secondReviewerName(), current.secondReviewedAt(), "资格已被撤销，到期复核不再继续",
                current.reviewChecks(), current.registeredAffiliates(), current.grantedValidTo(), now);
        if (!applications.update(current, closed, now)) {
            throw new BizException(QualificationErrorCode.QUALIFICATION_STATUS_CONFLICT);
        }
    }

    /** 上一次通过时用的证明材料：登记这些大类的那份申请最近一次提交用到的。 */
    private List<ApplicationMaterial> lastGrantedMaterials(List<RegisteredCategory> registered) {
        long sourceId = registered.get(0).sourceApplicationId();
        return applications.find(sourceId)
                .map(source -> applications.usages(source.applicationId(), source.submitSeq())).orElse(List.of());
    }

    private void writeConclusions(ApplicationView view, FirstReviewCommand command, LocalDateTime now) {
        long applicationId = view.application().applicationId();
        int seq = view.application().submitSeq();
        Set<Long> materialIds = new HashSet<>();
        view.materials().forEach(material -> materialIds.add(material.materialId()));
        for (MaterialCheck check : command.materials()) {
            if (check != null && check.verdict() != null && materialIds.contains(check.materialId())) {
                applications.judgeMaterial(applicationId, seq, check.materialId(), check.verdict(), now);
            }
        }
        Set<String> declared = new HashSet<>();
        view.categories().forEach(category -> declared.add(category.categoryCode()));
        for (CategoryConclusion conclusion : command.categories()) {
            if (conclusion != null && conclusion.decision() != null && declared.contains(conclusion.categoryCode())) {
                applications.concludeCategory(applicationId, seq, conclusion.categoryCode(), conclusion.decision(),
                        conclusion.decision() == CategoryDecision.REGISTER ? conclusion.productIds() : List.of(), now);
            }
        }
        Set<Long> brandIds = new HashSet<>();
        view.brands().forEach(brand -> brandIds.add(brand.brandId()));
        for (BrandLink link : command.brands()) {
            if (link != null && brandIds.contains(link.brandId())) {
                applications.decideBrand(applicationId, seq, link.brandId(), link.link(), now);
            }
        }
    }

    private void insertRecord(MillQualification before, QualificationApplication application, RecordStep step,
            ReviewResult result, QualificationStatus toStatus, CurrentUser operator, SuspendReason reason,
            String basis, LocalDateTime now) {
        qualifications.insertRecord(new ReviewRecord(ids.nextId(), before.qualificationId(),
                application == null ? null : application.applicationId(), before.enterpriseId(),
                before.enterpriseName(), step, application != null && application.renewal(), result,
                before.status(), toStatus, QualificationActor.OPERATOR, operator.userId(),
                QualificationSupport.nameOf(operator), reason, basis, now));
    }

    /** 决定关联的品牌里有没有已经登记在别的厂家名下的（同名并且适用的大类有重叠）；有就报 3764。 */
    private void requireNoBrandClash(ApplicationView view) {
        List<ApplicationBrand> linked = view.brands().stream()
                .filter(brand -> Boolean.TRUE.equals(brand.linkDecision())).toList();
        if (!clashes(linked).isEmpty()) {
            throw new BizException(QualificationErrorCode.QUALIFICATION_BRAND_CONFLICT);
        }
    }

    /** 这些品牌里已经登记在别的厂家名下的：品牌行标识 → 那家厂家的企业标识。 */
    private Map<Long, Long> clashes(Collection<ApplicationBrand> brands) {
        Map<Long, Long> clashes = new HashMap<>();
        if (brands.isEmpty()) {
            return clashes;
        }
        List<String> keys = brands.stream().map(ApplicationBrand::nameKey).distinct().toList();
        List<ApplicationBrand> registered = new ArrayList<>();
        for (int from = 0; from < keys.size(); from += BATCH) {
            registered.addAll(applications.registeredWithKeys(keys.subList(from, Math.min(keys.size(), from + BATCH))));
        }
        for (ApplicationBrand brand : brands) {
            for (ApplicationBrand other : registered) {
                if (other.enterpriseId() != brand.enterpriseId() && other.nameKey().equals(brand.nameKey())
                        && other.categoryCodes().stream().anyMatch(brand.categoryCodes()::contains)) {
                    clashes.put(brand.brandId(), other.enterpriseId());
                    break;
                }
            }
        }
        return clashes;
    }

    private Map<Long, String> clashNames(Map<Long, Long> clashes) {
        Map<Long, String> names = new HashMap<>();
        if (clashes.isEmpty()) {
            return names;
        }
        Map<Long, String> enterpriseNames = new HashMap<>();
        List<Long> enterpriseIds = clashes.values().stream().distinct().toList();
        for (int from = 0; from < enterpriseIds.size(); from += BATCH) {
            qualifications.findByEnterprises(enterpriseIds.subList(from, Math.min(enterpriseIds.size(), from + BATCH)))
                    .forEach(row -> enterpriseNames.put(row.enterpriseId(), row.enterpriseName()));
        }
        clashes.forEach((brandId, enterpriseId) -> names.put(brandId,
                enterpriseNames.getOrDefault(enterpriseId, "别的厂家")));
        return names;
    }

    private List<ApplicationListItem> listItems(List<QualificationApplication> shown) {
        if (shown.isEmpty()) {
            return List.of();
        }
        Map<Long, List<ApplicationCategory>> declared = applications.latestCategories(shown);
        Map<Long, List<ApplicationBrand>> brands = applications.latestBrands(shown);
        Set<String> codes = new LinkedHashSet<>();
        declared.values().forEach(list -> list.forEach(category -> codes.add(category.categoryCode())));
        List<ApplicationBrand> open = new ArrayList<>();
        for (QualificationApplication application : shown) {
            List<ApplicationBrand> own = brands.getOrDefault(application.applicationId(), List.of());
            own.forEach(brand -> codes.addAll(brand.categoryCodes()));
            if (application.status().open()) {
                open.addAll(own);
            }
        }
        Map<String, CategoryOption> catalog = categories.lookup(codes);
        Map<Long, String> clashes = clashNames(clashes(open));
        List<ApplicationListItem> items = new ArrayList<>();
        for (QualificationApplication application : shown) {
            ApplicationView view = new ApplicationView(application,
                    declared.getOrDefault(application.applicationId(), List.of()),
                    brands.getOrDefault(application.applicationId(), List.of()), List.of());
            Map<String, CategoryOption> own = new HashMap<>();
            QualificationSupport.codesOf(view.categories(), view.brands(), List.of()).forEach(code -> {
                if (catalog.containsKey(code)) {
                    own.put(code, catalog.get(code));
                }
            });
            items.add(new ApplicationListItem(view, hints(view, own, clashes), own));
        }
        return items;
    }

    private ApplicationDetail detailOf(QualificationApplication application) {
        ApplicationView view = reader.applicationView(application);
        MillQualification qualification = requireQualification(application.qualificationId());
        List<RegisteredCategory> registered = qualification.validFrom() == null ? List.of()
                : reader.activeCategories(qualification.qualificationId());
        Map<String, CategoryOption> catalog = categories.lookup(
                QualificationSupport.codesOf(view.categories(), view.brands(), registered));
        Map<Long, String> clashes = application.status().open() ? clashNames(clashes(view.brands())) : Map.of();
        // 认证状态和营业执照经营范围取自同一次查询：只读，不落库，企业认证那边变了这里跟着变
        Optional<EnterpriseCertification> cert = certification.get()
                .flatMap(port -> port.findByEnterpriseId(application.enterpriseId()));
        return new ApplicationDetail(view, qualification, registered, items.all(), catalog,
                hints(view, catalog, clashes), clashes, cert.map(EnterpriseCertification::status).orElse(null),
                cert.map(EnterpriseCertification::businessScope).orElse(null),
                qualifications.recordsOf(qualification.qualificationId(), QualificationReader.MAX_RECORDS));
    }

    /** 系统提示：申报的大类不在受理范围内或者品类里已经没有、品牌已经登记在别的厂家名下、申报了关联企业。 */
    static List<String> hints(ApplicationView view, Map<String, CategoryOption> catalog, Map<Long, String> clashes) {
        List<String> hints = new ArrayList<>();
        if (!view.application().status().open()) {
            return hints;
        }
        for (ApplicationCategory category : view.categories()) {
            CategoryOption option = catalog.get(category.categoryCode());
            if (option == null || !option.enabled()) {
                hints.add("申报的大类“" + QualificationSupport.categoryName(catalog, category.categoryCode())
                        + "”在品类里不存在或已停用");
            } else if (!option.accepted()) {
                hints.add("申报的大类“" + option.name() + "”不在受理范围内");
            }
        }
        for (ApplicationBrand brand : view.brands()) {
            String owner = clashes.get(brand.brandId());
            if (owner != null) {
                hints.add("品牌“" + brand.brandName() + "”已关联到 " + owner);
            }
        }
        if (!view.application().affiliates().isEmpty()) {
            hints.add("申报了 " + view.application().affiliates().size() + " 家集团关联企业，须核对");
        }
        return hints;
    }

    private List<QualificationListItem> qualificationItems(List<MillQualification> shown, LocalDate today) {
        if (shown.isEmpty()) {
            return List.of();
        }
        Map<Long, List<RegisteredCategory>> registered = qualifications
                .categoriesOf(shown.stream().map(MillQualification::qualificationId).toList());
        Map<Long, QualificationApplication> current = applications
                .findAll(shown.stream().map(MillQualification::currentApplicationId).distinct().toList());
        Set<String> codes = new LinkedHashSet<>();
        registered.values().forEach(list -> list.forEach(category -> codes.add(category.categoryCode())));
        Map<String, CategoryOption> catalog = categories.lookup(codes);
        List<QualificationListItem> items = new ArrayList<>();
        for (MillQualification qualification : shown) {
            List<RegisteredCategory> active = registered.getOrDefault(qualification.qualificationId(), List.of())
                    .stream().filter(RegisteredCategory::active).toList();
            QualificationApplication application = current.get(qualification.currentApplicationId());
            QualificationApplication renewal = application != null && application.renewal()
                    && application.status().open() ? application : null;
            Long remaining = QualificationRules.remainingDays(qualification.validTo(), today);
            Map<String, CategoryOption> own = new HashMap<>();
            active.forEach(category -> {
                if (catalog.containsKey(category.categoryCode())) {
                    own.put(category.categoryCode(), catalog.get(category.categoryCode()));
                }
            });
            items.add(new QualificationListItem(qualification, active, renewal, remaining,
                    signals(qualification, remaining, properties.renewalWindowDays()), own));
        }
        return items;
    }

    /** 复核信号。现在能算出来的只有有效期和待确认的撤销；工商、许可证这些外部信号还没有来源。 */
    static List<String> signals(MillQualification qualification, Long remaining, int windowDays) {
        List<String> signals = new ArrayList<>();
        if (remaining != null && qualification.status() == QualificationStatus.APPROVED) {
            if (remaining < 0) {
                signals.add("有效期已过 " + (-remaining) + " 天");
            } else if (remaining <= windowDays) {
                signals.add("有效期还有 " + remaining + " 天");
            }
        }
        RevokeProposal proposal = qualification.revokeProposal();
        if (proposal != null) {
            signals.add(proposal.proposedByName() + " 提出撤销（" + proposal.reason().label() + "），待另一人确认");
        }
        return signals;
    }

    private QualificationView viewOf(long qualificationId) {
        return reader.viewOf(requireQualification(qualificationId), QualificationSupport.today(clock));
    }

    private EnterpriseCertification requireCertified(long enterpriseId) {
        EnterpriseCertificationPort port = certification.get()
                .orElseThrow(() -> new BizException(EnterpriseErrorCode.CERTIFICATION_NOT_CONNECTED));
        return port.findByEnterpriseId(enterpriseId).filter(EnterpriseCertification::isCertified)
                .orElseThrow(() -> new BizException(PortErrorCode.ENTERPRISE_NOT_CERTIFIED));
    }

    private QualificationApplication requireApplication(long applicationId) {
        return applications.find(applicationId)
                .orElseThrow(() -> new BizException(QualificationErrorCode.QUALIFICATION_APPLICATION_NOT_FOUND));
    }

    private MillQualification requireQualification(long qualificationId) {
        return qualifications.find(qualificationId)
                .orElseThrow(() -> new BizException(QualificationErrorCode.QUALIFICATION_NOT_FOUND));
    }

    private static QualificationTransition firstTransition(ReviewResult result) {
        if (result == ReviewResult.PASS) {
            return QualificationTransition.FIRST_PASS;
        }
        if (result == ReviewResult.REJECT) {
            return QualificationTransition.FIRST_REJECT;
        }
        if (result == ReviewResult.SUPPLEMENT) {
            return QualificationTransition.REQUEST_SUPPLEMENT;
        }
        throw new BizException(CommonErrorCode.INVALID_FIELD_FORMAT, "初审的结论只能是通过、驳回、要求补充");
    }

    private static QualificationTransition secondTransition(ReviewResult result) {
        if (result == ReviewResult.PASS) {
            return QualificationTransition.SECOND_PASS;
        }
        if (result == ReviewResult.REJECT) {
            return QualificationTransition.SECOND_REJECT;
        }
        if (result == ReviewResult.RETURN) {
            return QualificationTransition.SECOND_RETURN;
        }
        throw new BizException(CommonErrorCode.INVALID_FIELD_FORMAT, "复核的结论只能是通过、驳回、退回初审");
    }

    private static void requireReason(SuspendReason reason) {
        if (reason == null) {
            throw new BizException(CommonErrorCode.REQUIRED_FIELD_MISSING, "须选择原因");
        }
    }

    private static void requirePageSize(int pageSize) {
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("一页 1 到 " + MAX_PAGE_SIZE + " 条");
        }
    }
}
