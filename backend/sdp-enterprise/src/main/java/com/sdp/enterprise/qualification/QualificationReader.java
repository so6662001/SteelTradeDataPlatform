package com.sdp.enterprise.qualification;

import com.sdp.enterprise.qualification.QualificationCategoryLookup.CategoryOption;
import com.sdp.enterprise.qualification.QualificationView.SubmitKind;
import com.sdp.enterprise.qualification.persistence.biz.JdbcQualificationApplicationStore;
import com.sdp.enterprise.qualification.persistence.biz.JdbcQualificationStore;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 把资格、申请和它们的明细拼成给页面看的样子。只读，不看权限：由调用它的服务负责。
 */
public class QualificationReader {

    /** 一份资格的审核与变更记录最多带多少条。 */
    static final int MAX_RECORDS = 100;

    private final JdbcQualificationStore qualifications;
    private final JdbcQualificationApplicationStore applications;
    private final QualificationCategoryLookup categories;
    private final QualificationProperties properties;

    public QualificationReader(JdbcQualificationStore qualifications,
            JdbcQualificationApplicationStore applications, QualificationCategoryLookup categories,
            QualificationProperties properties) {
        this.qualifications = qualifications;
        this.applications = applications;
        this.categories = categories;
        this.properties = properties;
    }

    /** 一份申请连同最近一次提交申报的内容。 */
    public ApplicationView applicationView(QualificationApplication application) {
        return new ApplicationView(application,
                applications.categories(application.applicationId(), application.submitSeq()),
                applications.brands(application.applicationId(), application.submitSeq()),
                applications.usages(application.applicationId(), application.submitSeq()));
    }

    /** 一份资格现在登记着的资格大类（移除了的不在）。 */
    public List<RegisteredCategory> activeCategories(long qualificationId) {
        return qualifications.categoriesOf(qualificationId).stream().filter(RegisteredCategory::active).toList();
    }

    /** 这家企业的资格现在的样子；没有申请过的状态是未申请。 */
    public QualificationView viewOfEnterprise(long enterpriseId, LocalDate today) {
        MillQualification qualification = qualifications.findByEnterprise(enterpriseId).orElse(null);
        if (qualification == null) {
            return new QualificationView(QualificationStatus.NONE, null, List.of(), List.of(), null, List.of(),
                    SubmitKind.FIRST, null, properties.getExpiryRemindDays(), Map.of());
        }
        return viewOf(qualification, today);
    }

    public QualificationView viewOf(MillQualification qualification, LocalDate today) {
        QualificationApplication current = applications.find(qualification.currentApplicationId()).orElse(null);
        ApplicationView application = current == null ? null : applicationView(current);
        List<RegisteredCategory> registered = qualification.validFrom() == null ? List.of()
                : activeCategories(qualification.qualificationId());
        List<ApplicationBrand> brands = applications.registeredBrandsOf(qualification.enterpriseId());
        Map<String, CategoryOption> catalog = categories.lookup(QualificationSupport.codesOf(
                application == null ? List.of() : application.categories(),
                application == null ? brands : concat(brands, application.brands()), registered));
        return new QualificationView(qualification.status(), qualification, registered, brands, application,
                qualifications.recordsOf(qualification.qualificationId(), MAX_RECORDS),
                submitKind(qualification, current, today, properties.renewalWindowDays()),
                QualificationRules.remainingDays(qualification.validTo(), today), properties.getExpiryRemindDays(),
                catalog);
    }

    /**
     * 厂家现在按“提交”是在做什么；现在不能提交为 null。
     *
     * <p>已通过的资格只有进了提醒期（离到期不超过最早一档提醒的天数）才能提交到期复核；已到期的随时可以。
     * 已经有一份到期复核在审的不能再提交，除非它被要求补充。
     */
    static SubmitKind submitKind(MillQualification qualification, QualificationApplication current, LocalDate today,
            int windowDays) {
        if (qualification == null) {
            return SubmitKind.FIRST;
        }
        return switch (qualification.status()) {
            case NONE -> SubmitKind.FIRST;
            case SUPPLEMENT -> SubmitKind.SUPPLEMENT;
            case REJECTED, REVOKED -> SubmitKind.REAPPLY;
            case APPROVED, EXPIRED -> {
                if (current != null && current.renewal() && current.status().open()) {
                    yield current.status() == ApplicationStatus.SUPPLEMENT ? SubmitKind.SUPPLEMENT : null;
                }
                if (qualification.status() == QualificationStatus.EXPIRED) {
                    yield SubmitKind.RENEWAL;
                }
                Long remaining = QualificationRules.remainingDays(qualification.validTo(), today);
                yield remaining != null && remaining <= windowDays ? SubmitKind.RENEWAL : null;
            }
            case PENDING_FIRST, PENDING_SECOND, SUSPENDED -> null;
        };
    }

    private static List<ApplicationBrand> concat(List<ApplicationBrand> a, List<ApplicationBrand> b) {
        return java.util.stream.Stream.concat(a.stream(), b.stream()).toList();
    }
}
