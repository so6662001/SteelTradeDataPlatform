package com.sdp.enterprise.qualification;

import com.sdp.common.context.CurrentUser;
import com.sdp.common.error.BizException;
import com.sdp.common.id.IdGenerator;
import com.sdp.enterprise.qualification.QualificationCategoryLookup.CategoryOption;
import com.sdp.enterprise.qualification.QualificationSubmission.DeclaredCategory;
import com.sdp.enterprise.qualification.QualificationSubmission.DeclaredMaterial;
import com.sdp.enterprise.qualification.persistence.biz.JdbcMaterialItemStore;
import com.sdp.enterprise.qualification.persistence.biz.JdbcQualificationApplicationStore;
import com.sdp.enterprise.qualification.persistence.biz.JdbcQualificationStore;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 建“资格变更”的申请（{@link ApplicationType#CHANGE}）：已有资格的厂家申请增加资格大类时，可见范围变更在自己的事务里调这里，
 * 申请和变更单一起写进去。申请直接进待初审，以后在厂家资格审核里初审、复核（{@link QualificationReviewService}）。
 *
 * <p>这里不判断权限、不留痕、不开事务：都由调用的一方做。资格的状态和“最近一份申请”不动。
 */
public class QualificationChangeApplications {

    private final JdbcQualificationStore qualifications;
    private final JdbcQualificationApplicationStore applications;
    private final JdbcMaterialItemStore items;
    private final QualificationCategoryLookup categories;
    private final QualificationNotifier notifier;
    private final IdGenerator ids;

    public QualificationChangeApplications(JdbcQualificationStore qualifications,
            JdbcQualificationApplicationStore applications, JdbcMaterialItemStore items,
            QualificationCategoryLookup categories, QualificationNotifier notifier, IdGenerator ids) {
        this.qualifications = qualifications;
        this.applications = applications;
        this.items = items;
        this.categories = categories;
        this.notifier = notifier;
        this.ids = ids;
    }

    /**
     * 核对要增加的大类、自产品名和各大类的自产证明，返回归整好的内容。只读。
     *
     * @throws BizException 3755 大类不对；3756 品名不对；3758 材料和清单对不上；3757 材料不齐
     */
    public CheckedChange check(long enterpriseId, List<DeclaredCategory> declared, List<DeclaredMaterial> materials) {
        List<DeclaredCategory> wanted = QualificationSupport.clean(declared);
        List<DeclaredMaterial> given = QualificationSupport.clean(materials);
        if (given.size() > QualificationRules.MAX_MATERIALS) {
            throw new BizException(QualificationErrorCode.QUALIFICATION_MATERIAL_INVALID);
        }
        Set<String> codes = wanted.stream().map(DeclaredCategory::categoryCode).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<String, CategoryOption> catalog = categories.lookup(codes);
        Map<Long, QualificationMaterial> files = applications
                .materials(given.stream().map(DeclaredMaterial::materialId).distinct().toList());
        return QualificationRules.validateChange(wanted, given, catalog, items.all(), files, enterpriseId);
    }

    /**
     * 把申请写进库：申请本身、申报的大类、用到的材料、一条“提交”的审核与变更记录，并通知运营有新的资格初审。
     * 要在业务库事务里调。
     *
     * @param qualification 这家厂家现在的资格
     * @param submitter     提交的企业管理员
     * @return 建好的申请
     */
    public QualificationApplication create(MillQualification qualification, CheckedChange checked,
            CurrentUser submitter, LocalDateTime now) {
        long applicationId = ids.nextId();
        QualificationApplication created = new QualificationApplication(applicationId,
                QualificationSupport.applicationNo(applicationId, now.toLocalDate()), qualification.qualificationId(),
                qualification.enterpriseId(), qualification.enterpriseName(), ApplicationType.CHANGE,
                ApplicationStatus.PENDING_FIRST, 1, checked.hasSteel(), checked.hasNonSteel(), 1, submitter.userId(),
                QualificationSupport.nameOf(submitter), now, now, List.of(), null, null, null, null, null, null, null,
                Map.of(), List.of(), null, null);
        applications.insert(created, now);
        applications.insertCategories(applicationId, 1, checked.categories(), now);
        Map<Long, QualificationMaterial> files = applications
                .materials(checked.materials().stream().map(DeclaredMaterial::materialId).toList());
        applications.insertUsages(applicationId, 1, checked.materials().stream()
                .map(material -> new ApplicationMaterial(files.get(material.materialId()), material.itemId(),
                        material.categoryCode(), null))
                .toList(), now);
        qualifications.insertRecord(new ReviewRecord(ids.nextId(), qualification.qualificationId(), applicationId,
                qualification.enterpriseId(), qualification.enterpriseName(), RecordStep.SUBMIT, false, null,
                qualification.status(), qualification.status(), QualificationActor.ENTERPRISE_ADMIN,
                submitter.userId(), QualificationSupport.nameOf(submitter), null, "资格变更：申请增加资格大类", now));
        notifier.pendingFirstReview(created);
        return created;
    }

    /**
     * 核对过的要增加的内容。
     *
     * @param categories  要增加的大类，带申报的自产品名
     * @param materials   各大类的自产证明
     * @param hasSteel    里面有没有钢材
     * @param hasNonSteel 里面有没有非钢材
     */
    public record CheckedChange(List<ApplicationCategory> categories, List<DeclaredMaterial> materials,
            boolean hasSteel, boolean hasNonSteel) {
    }
}
