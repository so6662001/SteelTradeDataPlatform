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
import com.sdp.enterprise.EnterpriseErrorCode;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.qualification.QualificationCategoryLookup.CategoryOption;
import com.sdp.enterprise.qualification.QualificationRules.CheckedSubmission;
import com.sdp.enterprise.qualification.QualificationSubmission.DeclaredBrand;
import com.sdp.enterprise.qualification.QualificationSubmission.DeclaredCategory;
import com.sdp.enterprise.qualification.QualificationSubmission.DeclaredMaterial;
import com.sdp.enterprise.qualification.QualificationView.SubmitKind;
import com.sdp.enterprise.qualification.persistence.biz.JdbcMaterialItemStore;
import com.sdp.enterprise.qualification.persistence.biz.JdbcQualificationApplicationStore;
import com.sdp.enterprise.qualification.persistence.biz.JdbcQualificationStore;
import com.sdp.ports.PortErrorCode;
import com.sdp.ports.certification.EnterpriseCertification;
import com.sdp.ports.certification.EnterpriseCertificationPort;
import com.sdp.ports.storage.ObjectStoragePort;
import com.sdp.ports.storage.PutObjectCommand;
import com.sdp.ports.storage.StorageCategory;
import com.sdp.ports.storage.StoredObject;
import java.io.ByteArrayInputStream;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 厂家自己的资格认证：看自己的资格、看可以申报什么、上传证明材料、提交（SM-01 里企业管理员触发的四条转换，
 * 以及到期复核时提交材料）。
 *
 * <p>是哪家企业、谁提交的都取登录态，不接受传入。只有企业管理员能提交（权限矩阵：资格认证只有企业管理员可操作）。
 * 一家企业只有一份资格；首次申请、驳回或撤销以后重新申请各是一份新的申请，要求补充以后重新提交改的是原来那一份。
 *
 * <p>已通过、已到期的资格提交的是到期复核的材料：建一份到期复核的申请进运营的待办，资格的状态不变，
 * 到复核通过时才延续有效期（SM-01 的“到期复核通过”“复核通过”两条由运营触发）。到期复核不能增加资格品类。
 *
 * <p>企业认证没有通过也可以提交，复核通过时再核一遍；企业名称取货袋子的认证信息，
 * 所以认证服务没有接入（5660）或者查不到这家企业（3281）时不能提交。
 */
public class QualificationApplicationService {

    private final JdbcQualificationStore qualifications;
    private final JdbcQualificationApplicationStore applications;
    private final JdbcMaterialItemStore items;
    private final QualificationCategoryLookup categories;
    private final QualificationReader reader;
    private final QualificationNotifier notifier;
    private final Supplier<Optional<EnterpriseCertificationPort>> certification;
    private final Supplier<Optional<ObjectStoragePort>> storage;
    private final QualificationProperties properties;
    private final IdGenerator ids;
    private final AuditLogger auditLogger;
    private final TransactionOperations bizTransaction;
    private final Clock clock;

    public QualificationApplicationService(JdbcQualificationStore qualifications,
            JdbcQualificationApplicationStore applications, JdbcMaterialItemStore items,
            QualificationCategoryLookup categories, QualificationReader reader, QualificationNotifier notifier,
            Supplier<Optional<EnterpriseCertificationPort>> certification,
            Supplier<Optional<ObjectStoragePort>> storage, QualificationProperties properties, IdGenerator ids,
            AuditLogger auditLogger, TransactionOperations bizTransaction, Clock clock) {
        this.qualifications = qualifications;
        this.applications = applications;
        this.items = items;
        this.categories = categories;
        this.reader = reader;
        this.notifier = notifier;
        this.certification = certification;
        this.storage = storage;
        this.properties = properties;
        this.ids = ids;
        this.auditLogger = auditLogger;
        this.bizTransaction = bizTransaction;
        this.clock = clock;
    }

    /** 申报时的可选项：可以申报的大类和品名、材料清单里启用的项。 */
    public QualificationOptions options() {
        Permissions.require(Feature.UP_QUALIFICATION, AccessLevel.READ);
        return new QualificationOptions(categories.declarable(),
                items.all().stream().filter(MaterialItem::enabled).toList());
    }

    /** 登录的人所在企业的资格现在的样子；没有申请过的状态是未申请。 */
    public QualificationView mine() {
        CurrentUser user = Permissions.require(Feature.UP_QUALIFICATION, AccessLevel.READ);
        return reader.viewOfEnterprise(user.enterpriseId(), QualificationSupport.today(clock));
    }

    /**
     * 上传一份证明材料。文件放进对象存储，这里只记元信息；提交申请时再指明它对应材料清单的哪一项。
     *
     * @throws BizException 3767 文件是空的、太大、类型不允许、内容和类型对不上；5002 对象存储没有接入
     */
    public QualificationMaterial upload(String fileName, String contentType, byte[] content) {
        CurrentUser user = Permissions.require(Feature.UP_QUALIFICATION, AccessLevel.OPERATE);
        String name = cleanFileName(fileName);
        String type = contentType == null ? "" : contentType.trim().toLowerCase(Locale.ROOT);
        if (name == null || content == null || content.length == 0 || content.length > properties.getMaterialMaxBytes()
                || !properties.getMaterialContentTypes().contains(type) || !looksLike(type, content)) {
            throw new BizException(QualificationErrorCode.QUALIFICATION_MATERIAL_FILE_INVALID);
        }
        ObjectStoragePort port = storage.get().orElseThrow(
                () -> new BizException(CommonErrorCode.SERVICE_UNAVAILABLE, "对象存储没有接入，暂时不能上传"));
        long materialId = ids.nextId();
        // 键里只有标识，不放企业名称和文件名
        String key = "qualification/" + user.enterpriseId() + "/" + materialId;
        StoredObject stored = port.put(new PutObjectCommand(key, StorageCategory.SUPPORTING_MATERIAL, type, null),
                new ByteArrayInputStream(content));
        QualificationMaterial material = new QualificationMaterial(materialId, user.enterpriseId(), name, type,
                stored.size(), stored.sha256(), key, user.userId(), QualificationSupport.nameOf(user),
                EnterpriseTime.now(clock));
        applications.insertMaterial(material);
        return material;
    }

    /**
     * 提交：第一次提交申请、要求补充以后重新提交、驳回或撤销以后重新申请，或者提交到期复核的材料。
     *
     * @throws BizException 3753 现在的状态不能提交；3766 已经有一份到期复核在审；申报内容不对见
     *                      {@link QualificationRules#validate}；并发时没改到报 3754
     */
    public QualificationView submit(QualificationSubmission submission) {
        CurrentUser user = Permissions.require(Feature.UP_QUALIFICATION, AccessLevel.OPERATE);
        long enterpriseId = user.enterpriseId();
        LocalDate today = QualificationSupport.today(clock);
        MillQualification existing = qualifications.findByEnterprise(enterpriseId).orElse(null);
        QualificationApplication current = existing == null ? null
                : applications.find(existing.currentApplicationId()).orElse(null);
        QualificationStatus status = existing == null ? QualificationStatus.NONE : existing.status();
        boolean renewal = status == QualificationStatus.APPROVED || status == QualificationStatus.EXPIRED;
        SubmitKind kind = QualificationReader.submitKind(existing, current, today, properties.renewalWindowDays());

        QualificationTransition transition = null;
        QualificationStatus target = status;
        if (!renewal) {
            transition = QualificationStateMachine.submissionFrom(status);
            target = QualificationStateMachine.target(status, transition, QualificationActor.ENTERPRISE_ADMIN);
        } else if (kind == null) {
            if (current != null && current.renewal() && current.status().open()) {
                throw new BizException(QualificationErrorCode.QUALIFICATION_RENEWAL_IN_PROGRESS);
            }
            throw new BizException(QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED,
                    "离有效期至不超过 " + properties.renewalWindowDays() + " 天时才能提交到期复核");
        }
        boolean sameApplication = kind == SubmitKind.SUPPLEMENT;
        ApplicationStatus applicationTarget = sameApplication
                ? QualificationStateMachine.applicationTarget(current == null ? null : current.status(),
                        QualificationTransition.RESUBMIT, QualificationActor.ENTERPRISE_ADMIN)
                : ApplicationStatus.PENDING_FIRST;

        CheckedSubmission checked = check(submission, enterpriseId);
        if (renewal) {
            requireNoNewCategory(existing, checked);
        }
        EnterpriseCertification cert = certificationOf(enterpriseId);
        String summary = "厂家资格申请：" + (transition == null ? "提交到期复核的材料" : transition.label());
        QualificationStatus targetStatus = target;

        AuditEvent.Builder event = AuditEvent.of(AuditAction.QUALIFICATION_SUBMIT).summary(summary);
        if (existing != null) {
            event.object(QualificationSupport.OBJECT_QUALIFICATION, existing.qualificationId());
        }
        auditLogger.run(event.build(), op -> bizTransaction.executeWithoutResult(tx -> {
            LocalDateTime now = EnterpriseTime.now(clock);
            long qualificationId = existing == null ? ids.nextId() : existing.qualificationId();
            QualificationApplication next;
            if (sameApplication) {
                next = resubmitted(current, checked, cert, user, applicationTarget, now);
                if (!applications.update(current, next, now)) {
                    throw new BizException(QualificationErrorCode.QUALIFICATION_STATUS_CONFLICT);
                }
            } else {
                next = created(ids.nextId(), qualificationId, renewal ? ApplicationType.RENEWAL
                        : ApplicationType.FIRST, checked, cert, user, now);
                applications.insert(next, now);
            }
            MillQualification after = saveQualification(existing, qualificationId, targetStatus, renewal,
                    sameApplication, next, cert, now);
            writeDeclared(next, checked, enterpriseId, now);
            qualifications.insertRecord(new ReviewRecord(ids.nextId(), qualificationId, next.applicationId(),
                    enterpriseId, cert.enterpriseName(), RecordStep.SUBMIT, next.renewal(), null,
                    existing == null ? null : existing.status(), after.status(),
                    QualificationActor.ENTERPRISE_ADMIN, user.userId(), QualificationSupport.nameOf(user), null, null,
                    now));
            QualificationApplication saved = applications.find(next.applicationId()).orElse(next);
            notifier.pendingFirstReview(saved);
            op.object(QualificationSupport.OBJECT_QUALIFICATION, Long.toString(qualificationId));
            op.before(QualificationSupport.values(existing, sameApplication ? current : null, null));
            op.after(QualificationSupport.values(after, saved, checked.categories()));
        }));
        return reader.viewOfEnterprise(enterpriseId, today);
    }

    private CheckedSubmission check(QualificationSubmission submission, long enterpriseId) {
        if (submission.materials().size() > QualificationRules.MAX_MATERIALS) {
            throw new BizException(QualificationErrorCode.QUALIFICATION_MATERIAL_INVALID);
        }
        Set<String> codes = submission.categories().stream().filter(category -> category != null)
                .map(DeclaredCategory::categoryCode).filter(code -> code != null).collect(Collectors.toSet());
        Map<String, CategoryOption> catalog = categories.lookup(codes);
        Map<Long, QualificationMaterial> files = applications.materials(submission.materials().stream()
                .filter(material -> material != null).map(DeclaredMaterial::materialId).distinct().toList());
        return QualificationRules.validate(submission, catalog, items.all(), files, enterpriseId);
    }

    /** 到期复核不能增加资格品类：申报的大类都要是现在登记着的。增加走资格变更。 */
    private void requireNoNewCategory(MillQualification existing, CheckedSubmission checked) {
        Set<String> registered = reader.activeCategories(existing.qualificationId()).stream()
                .map(RegisteredCategory::categoryCode).collect(Collectors.toSet());
        if (checked.categories().stream().anyMatch(category -> !registered.contains(category.categoryCode()))) {
            throw new BizException(QualificationErrorCode.QUALIFICATION_CATEGORY_INVALID,
                    "到期复核不能增加资格品类；要增加请走资格变更");
        }
    }

    private MillQualification saveQualification(MillQualification existing, long qualificationId,
            QualificationStatus target, boolean renewal, boolean sameApplication, QualificationApplication next,
            EnterpriseCertification cert, LocalDateTime now) {
        if (existing == null) {
            MillQualification created = new MillQualification(qualificationId, next.enterpriseId(),
                    cert.enterpriseName(), target, 1, false, false, null, null, null, null, List.of(),
                    next.applicationId(), null, null, now, now);
            try {
                qualifications.insert(created, now);
            } catch (DuplicateKeyException e) {
                throw new BizException(QualificationErrorCode.QUALIFICATION_STATUS_CONFLICT);
            }
            return created;
        }
        if (renewal && sameApplication) {
            // 到期复核的申请补充后重新提交：资格这一行不动
            return existing;
        }
        MillQualification changed = new MillQualification(qualificationId, existing.enterpriseId(),
                cert.enterpriseName(), target, existing.statusVersion() + 1, existing.hasSteel(),
                existing.hasNonSteel(), existing.validFrom(), existing.validTo(),
                renewal ? existing.reasonCode() : null, renewal ? existing.statusNote() : null,
                existing.affiliates(), next.applicationId(), existing.remindedDays(),
                renewal ? existing.revokeProposal() : null, renewal ? existing.statusChangedAt() : now,
                existing.createdAt());
        if (!qualifications.update(existing, changed, now)) {
            throw new BizException(QualificationErrorCode.QUALIFICATION_STATUS_CONFLICT);
        }
        return changed;
    }

    private void writeDeclared(QualificationApplication application, CheckedSubmission checked, long enterpriseId,
            LocalDateTime now) {
        long applicationId = application.applicationId();
        int seq = application.submitSeq();
        applications.insertCategories(applicationId, seq, checked.categories(), now);
        List<ApplicationBrand> brands = new ArrayList<>();
        for (DeclaredBrand brand : checked.brands()) {
            brands.add(new ApplicationBrand(ids.nextId(), enterpriseId, brand.name(), brand.categoryCodes(),
                    brand.proofType(), brand.aliases(), null, false));
        }
        applications.insertBrands(applicationId, seq, brands, now);
        if (!checked.materials().isEmpty()) {
            Map<Long, QualificationMaterial> files = applications
                    .materials(checked.materials().stream().map(DeclaredMaterial::materialId).toList());
            List<ApplicationMaterial> usages = new ArrayList<>();
            for (DeclaredMaterial material : checked.materials()) {
                usages.add(new ApplicationMaterial(files.get(material.materialId()), material.itemId(),
                        material.categoryCode(), null));
            }
            applications.insertUsages(applicationId, seq, usages, now);
        }
    }

    private QualificationApplication created(long applicationId, long qualificationId, ApplicationType type,
            CheckedSubmission checked, EnterpriseCertification cert, CurrentUser user, LocalDateTime now) {
        return new QualificationApplication(applicationId,
                QualificationSupport.applicationNo(applicationId, now.toLocalDate()), qualificationId,
                user.enterpriseId(), cert.enterpriseName(), type, ApplicationStatus.PENDING_FIRST, 1,
                checked.hasSteel(), checked.hasNonSteel(), 1, user.userId(), QualificationSupport.nameOf(user), now,
                now, checked.affiliates(), null, null, null, null, null, null, null, Map.of(), List.of(), null, null);
    }

    /** 重新提交：申报的内容换成这一次的，上一次审核的人和依据留着（厂家要看“需要补充什么”直到下一次审核）。 */
    private QualificationApplication resubmitted(QualificationApplication current, CheckedSubmission checked,
            EnterpriseCertification cert, CurrentUser user, ApplicationStatus target, LocalDateTime now) {
        return new QualificationApplication(current.applicationId(), current.applicationNo(),
                current.qualificationId(), current.enterpriseId(), cert.enterpriseName(), current.type(), target,
                current.statusVersion() + 1, checked.hasSteel(), checked.hasNonSteel(), current.submitSeq() + 1,
                user.userId(), QualificationSupport.nameOf(user), current.firstSubmittedAt(), now,
                checked.affiliates(), current.firstReviewerId(), current.firstReviewerName(),
                current.firstReviewedAt(), current.secondReviewerId(), current.secondReviewerName(),
                current.secondReviewedAt(), current.reviewNote(), Map.of(), List.of(), null, null);
    }

    private EnterpriseCertification certificationOf(long enterpriseId) {
        EnterpriseCertificationPort port = certification.get()
                .orElseThrow(() -> new BizException(EnterpriseErrorCode.CERTIFICATION_NOT_CONNECTED));
        return port.findByEnterpriseId(enterpriseId)
                .orElseThrow(() -> new BizException(PortErrorCode.ENTERPRISE_NOT_CERTIFIED));
    }

    /** 文件名只留最后一段，去掉控制字符；空的、太长的不要。 */
    static String cleanFileName(String fileName) {
        if (fileName == null) {
            return null;
        }
        String name = fileName.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).replaceAll("\\p{Cntrl}", "").trim();
        return name.isEmpty() || name.length() > QualificationRules.MAX_FILE_NAME_LENGTH ? null : name;
    }

    /** 文件开头的几个字节和声称的类型对不对得上。只认这里列的三种类型，别的类型由配置放进来时不查开头。 */
    static boolean looksLike(String contentType, byte[] content) {
        return switch (contentType) {
            case "application/pdf" -> startsWith(content, 0x25, 0x50, 0x44, 0x46);
            case "image/jpeg" -> startsWith(content, 0xFF, 0xD8, 0xFF);
            case "image/png" -> startsWith(content, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A);
            default -> true;
        };
    }

    private static boolean startsWith(byte[] content, int... head) {
        if (content.length < head.length) {
            return false;
        }
        for (int i = 0; i < head.length; i++) {
            if ((content[i] & 0xFF) != head[i]) {
                return false;
            }
        }
        return true;
    }
}
