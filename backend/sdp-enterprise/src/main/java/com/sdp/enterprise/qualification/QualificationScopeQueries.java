package com.sdp.enterprise.qualification;

import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.qualification.persistence.biz.JdbcQualificationStore;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 厂家资格给别的模块的只读入口：这家企业现在有没有有效的资格；一家企业、一个购买主体现在有效的资格大类。
 * 可见范围（AUTH-13）、名录范围、数据池、查询都从这里问，不直接读资格的表。
 *
 * <p>“现在有效的资格大类”= 所属资格是“已通过”、今天不晚于资格的有效期至，并且这个大类还登记着、今天不晚于它自己的有效期至。
 * 集团主体取并集（已确认 N-80）：一个购买主体的资格大类是它各成员企业有效资格大类的并集；
 * 谁是成员问 {@link QualificationGroupLookup}。
 *
 * <p>这里不检查权限和数据范围：调用的一方负责只查当前登录的人可以看的企业或购买主体，企业标识取登录态，不接受前端传入。
 */
public class QualificationScopeQueries {

    private final JdbcQualificationStore qualifications;
    private final QualificationGroupLookup groups;
    private final Clock clock;

    public QualificationScopeQueries(JdbcQualificationStore qualifications, QualificationGroupLookup groups,
            Clock clock) {
        this.qualifications = qualifications;
        this.groups = groups;
        this.clock = clock;
    }

    /** 这家企业自己的资格状态；没有申请过是未申请。到了有效期至、到期任务还没有来得及改的，按已到期算。 */
    public QualificationStatus statusOf(long enterpriseId) {
        LocalDate today = today();
        return qualifications.findByEnterprise(enterpriseId).map(row -> effectiveStatus(row, today))
                .orElse(QualificationStatus.NONE);
    }

    /**
     * 这家企业自己现在有没有有效的厂家资格。没有的只能用资格认证和演示看板（SM-01）。
     * 只看它自己的资格：集团里别的成员有资格不算它有。
     */
    public boolean qualified(long enterpriseId) {
        return QualificationStateMachine.grantsAccess(statusOf(enterpriseId));
    }

    /** 这家企业自己现在有效的资格大类（不含集团里别的成员的），按编码。 */
    public List<QualifiedCategory> ownCategoriesOf(long enterpriseId) {
        return union(List.of(enterpriseId));
    }

    /** 这家企业现在的可见大类：它所在购买主体各成员企业有效资格大类的并集，按编码。它还没有购买主体时只算它自己。 */
    public List<QualifiedCategory> categoriesOfEnterprise(long enterpriseId) {
        return union(groups.membersWith(enterpriseId));
    }

    /** 这个购买主体现在有效的资格大类：各成员企业的并集，按编码。没有这个购买主体是空的。 */
    public List<QualifiedCategory> categoriesOfBuyer(long buyerId) {
        return union(groups.membersOf(buyerId));
    }

    /** 这家企业现在的可见大类的编码。 */
    public Set<String> categoryCodesOfEnterprise(long enterpriseId) {
        Set<String> codes = new LinkedHashSet<>();
        categoriesOfEnterprise(enterpriseId).forEach(category -> codes.add(category.categoryCode()));
        return codes;
    }

    private List<QualifiedCategory> union(List<Long> enterpriseIds) {
        LocalDate today = today();
        List<MillQualification> valid = new ArrayList<>();
        for (int from = 0; from < enterpriseIds.size(); from += JdbcQualificationStore.MAX_IDS) {
            qualifications.findByEnterprises(enterpriseIds.subList(from,
                    Math.min(enterpriseIds.size(), from + JdbcQualificationStore.MAX_IDS))).stream()
                    .filter(row -> row.validOn(today)).forEach(valid::add);
        }
        if (valid.isEmpty()) {
            return List.of();
        }
        Map<String, List<RegisteredCategory>> byCode = new LinkedHashMap<>();
        for (int from = 0; from < valid.size(); from += JdbcQualificationStore.MAX_IDS) {
            List<Long> ids = valid.subList(from, Math.min(valid.size(), from + JdbcQualificationStore.MAX_IDS))
                    .stream().map(MillQualification::qualificationId).toList();
            qualifications.categoriesOf(ids).values().forEach(rows -> rows.stream()
                    .filter(row -> row.validOn(today))
                    .forEach(row -> byCode.computeIfAbsent(row.categoryCode(), code -> new ArrayList<>()).add(row)));
        }
        List<QualifiedCategory> merged = new ArrayList<>();
        byCode.keySet().stream().sorted().forEach(code -> {
            List<RegisteredCategory> rows = byCode.get(code);
            Set<Long> productIds = new LinkedHashSet<>();
            Set<Long> sources = new LinkedHashSet<>();
            LocalDate validTo = rows.get(0).validTo();
            for (RegisteredCategory row : rows) {
                productIds.addAll(row.productIds());
                sources.add(row.enterpriseId());
                validTo = row.validTo().isAfter(validTo) ? row.validTo() : validTo;
            }
            merged.add(new QualifiedCategory(code, rows.get(0).steel(), List.copyOf(productIds), validTo,
                    List.copyOf(sources)));
        });
        return merged;
    }

    private static QualificationStatus effectiveStatus(MillQualification row, LocalDate today) {
        if (row.status() == QualificationStatus.APPROVED && !row.validOn(today)) {
            return QualificationStatus.EXPIRED;
        }
        return row.status();
    }

    private LocalDate today() {
        return EnterpriseTime.now(clock).toLocalDate();
    }
}
