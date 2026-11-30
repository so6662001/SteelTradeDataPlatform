package com.sdp.enterprise.qualification;

import com.sdp.common.audit.AuditValues;
import com.sdp.common.context.CurrentUser;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.qualification.MillQualification.RevokeProposal;
import com.sdp.enterprise.qualification.QualificationCategoryLookup.CategoryOption;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 资格认证的几个服务共用的小工具：留痕里的对象类型和前后值、申请编号、今天是哪天。
 */
final class QualificationSupport {

    static final String OBJECT_QUALIFICATION = "MILL_QUALIFICATION";
    static final String OBJECT_APPLICATION = "QUALIFICATION_APPLICATION";
    static final String OBJECT_MATERIAL_ITEM = "QUALIFICATION_MATERIAL_ITEM";

    private static final int MAX_NAME_LENGTH = 64;
    private static final DateTimeFormatter NO_DATE = DateTimeFormatter.BASIC_ISO_DATE;

    private QualificationSupport() {
    }

    /** 请求里来的清单：没有给当空的，里面空的项丢掉（空的项不代表任何申报，后面的规则按“没有填”来报）。 */
    static <T> List<T> clean(List<T> items) {
        return items == null ? List.of() : items.stream().filter(Objects::nonNull).toList();
    }

    /** 请求里来的对照表：没有给当空的，没有值的项丢掉。 */
    static <K, V> Map<K, V> clean(Map<K, V> items) {
        if (items == null) {
            return Map.of();
        }
        Map<K, V> kept = new LinkedHashMap<>();
        items.forEach((key, value) -> {
            if (key != null && value != null) {
                kept.put(key, value);
            }
        });
        return Collections.unmodifiableMap(kept);
    }

    /** 业务上的“今天”，东八区。 */
    static LocalDate today(Clock clock) {
        return EnterpriseTime.now(clock).toLocalDate();
    }

    /** 记录里显示的操作人：姓名，没有就用账号，再没有用用户标识。 */
    static String nameOf(CurrentUser user) {
        String name = user.userName() == null || user.userName().isBlank() ? user.account() : user.userName();
        if (name == null || name.isBlank()) {
            return Long.toString(user.userId());
        }
        return name.length() > MAX_NAME_LENGTH ? name.substring(0, MAX_NAME_LENGTH) : name;
    }

    /** 给人看的申请编号：QA-提交日期-申请标识的后六位。只是好念，查申请一律用申请标识。 */
    static String applicationNo(long applicationId, LocalDate day) {
        return "QA-" + NO_DATE.format(day) + "-" + String.format("%06d", applicationId % 1_000_000);
    }

    /** 申报的内容里出现的大类编码。 */
    static Set<String> codesOf(Collection<ApplicationCategory> categories, Collection<ApplicationBrand> brands,
            Collection<RegisteredCategory> registered) {
        Set<String> codes = new LinkedHashSet<>();
        categories.forEach(category -> codes.add(category.categoryCode()));
        brands.forEach(brand -> codes.addAll(brand.categoryCodes()));
        registered.forEach(category -> codes.add(category.categoryCode()));
        return codes;
    }

    /** 大类的名称；品类树里没有就用编码。 */
    static String categoryName(Map<String, CategoryOption> catalog, String code) {
        CategoryOption option = catalog.get(code);
        return option == null ? code : option.name();
    }

    /** 资格换了状态以后的样子：原因、依据、待确认的撤销按给的写，别的不变。 */
    static MillQualification changed(MillQualification q, QualificationStatus status, SuspendReason reason,
            String note, RevokeProposal proposal, LocalDateTime changedAt) {
        return new MillQualification(q.qualificationId(), q.enterpriseId(), q.enterpriseName(), status,
                q.statusVersion() + 1, q.hasSteel(), q.hasNonSteel(), q.validFrom(), q.validTo(), reason, note,
                q.affiliates(), q.currentApplicationId(), q.remindedDays(), proposal, changedAt, q.createdAt());
    }

    /** 资格记上（或者清掉）待确认的撤销以后的样子：状态不变。 */
    static MillQualification proposed(MillQualification q, RevokeProposal proposal) {
        return new MillQualification(q.qualificationId(), q.enterpriseId(), q.enterpriseName(), q.status(),
                q.statusVersion() + 1, q.hasSteel(), q.hasNonSteel(), q.validFrom(), q.validTo(), q.reasonCode(),
                q.statusNote(), q.affiliates(), q.currentApplicationId(), q.remindedDays(), proposal,
                q.statusChangedAt(), q.createdAt());
    }

    /** 资格换成新的一份申请以后的样子：状态不变。 */
    static MillQualification withApplication(MillQualification q, long applicationId) {
        return new MillQualification(q.qualificationId(), q.enterpriseId(), q.enterpriseName(), q.status(),
                q.statusVersion() + 1, q.hasSteel(), q.hasNonSteel(), q.validFrom(), q.validTo(), q.reasonCode(),
                q.statusNote(), q.affiliates(), applicationId, q.remindedDays(), q.revokeProposal(),
                q.statusChangedAt(), q.createdAt());
    }

    /** 留痕用的前后值：资格。 */
    static AuditValues values(MillQualification qualification) {
        if (qualification == null) {
            return AuditValues.none();
        }
        AuditValues.Builder values = AuditValues.builder().put("资格状态", qualification.status())
                .put("最近一份申请", qualification.currentApplicationId());
        if (qualification.validFrom() != null) {
            values.put("有效期起", qualification.validFrom());
        }
        if (qualification.validTo() != null) {
            values.put("有效期至", qualification.validTo());
        }
        if (qualification.reasonCode() != null) {
            values.put("原因", qualification.reasonCode());
        }
        if (qualification.revokeProposal() != null) {
            values.put("待确认的撤销", qualification.revokeProposal().reason());
        }
        return values.build();
    }

    /** 留痕用的前后值：资格连同申请。categories 为 null 时不带资格大类。 */
    static AuditValues values(MillQualification qualification, QualificationApplication application,
            List<ApplicationCategory> categories) {
        AuditValues.Builder values = AuditValues.builder();
        if (qualification != null) {
            values.put("资格状态", qualification.status());
            if (qualification.validTo() != null) {
                values.put("有效期至", qualification.validTo());
            }
        }
        if (application != null) {
            values.put("申请类型", application.type()).put("申请状态", application.status())
                    .put("第几次提交", application.submitSeq());
            if (application.grantedValidTo() != null) {
                values.put("拟定的有效期至", application.grantedValidTo());
            }
        }
        if (categories != null) {
            values.putCodes("申报的资格品类", categories.stream().map(ApplicationCategory::categoryCode).toList());
            List<String> registered = categories.stream().filter(ApplicationCategory::registered)
                    .map(ApplicationCategory::categoryCode).toList();
            if (!registered.isEmpty()) {
                values.putCodes("登记的资格品类", registered);
            }
        }
        return values.build();
    }
}
