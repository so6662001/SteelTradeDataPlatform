package com.sdp.enterprise.qualification;

import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.qualification.persistence.biz.JdbcQualificationStore;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 厂家资格给别的模块的只读入口：这家企业现在有没有有效的资格；一家企业、一个购买主体现在有效的资格大类；
 * 按大类反查现在有有效资格的企业。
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

    /**
     * 一批购买主体各自现在有效的资格大类的编码（各成员企业的并集）。给“一页购买主体逐个要看资格范围”的地方用
     * （经销企业指定厂家时的大类重合提示）：成员关系一个购买主体查一次，资格和大类整批查。
     *
     * @return 购买主体 → 大类编码；没有有效资格的是空集合；没有这个购买主体的不在结果里
     */
    public Map<Long, Set<String>> categoryCodesOfBuyers(Collection<Long> buyerIds) {
        Map<Long, List<Long>> members = new LinkedHashMap<>();
        Set<Long> enterpriseIds = new LinkedHashSet<>();
        for (Long buyerId : new LinkedHashSet<>(buyerIds)) {
            List<Long> found = groups.membersOf(buyerId);
            if (!found.isEmpty()) {
                members.put(buyerId, found);
                enterpriseIds.addAll(found);
            }
        }
        Map<Long, Set<String>> byEnterprise = validCodesByEnterprise(new ArrayList<>(enterpriseIds));
        Map<Long, Set<String>> byBuyer = new LinkedHashMap<>();
        members.forEach((buyerId, found) -> {
            Set<String> codes = new TreeSet<>();
            found.forEach(enterpriseId -> codes.addAll(byEnterprise.getOrDefault(enterpriseId, Set.of())));
            byBuyer.put(buyerId, codes);
        });
        return byBuyer;
    }

    /**
     * 按大类反查的一批结果。
     *
     * @param enterpriseIds 这一批里现在在这个大类有有效资格的企业
     * @param nextCursor    接着取下一批时传回来；没有更多了为 null
     */
    public record QualifiedEnterprises(List<Long> enterpriseIds, Long nextCursor) {

        public QualifiedEnterprises {
            enterpriseIds = List.copyOf(enterpriseIds);
        }
    }

    /**
     * 按大类反查：现在在这个大类有有效资格的企业，一批一批取。只看企业自己的资格（已通过、没过有效期，这个大类登记着、
     * 也没过它自己的有效期），不算集团里别的成员的；要按购买主体看的，拿企业标识再问购买主体。
     *
     * <p>做法是把已通过的资格按资格标识从大到小翻一遍、逐批看登记的大类，走的都是已有的索引；一批看 batch 份资格，
     * 所以一批返回的企业可以比 batch 少，甚至是空的，有没有下一批只看 nextCursor。厂家的数量是千这个量级，翻完一遍是几次查询。
     *
     * @param cursor 上一批给的 nextCursor；第一批为 null
     * @param batch  一批看多少份资格，1 到 {@value JdbcQualificationStore#MAX_IDS}
     */
    public QualifiedEnterprises enterprisesQualifiedFor(String categoryCode, Long cursor, int batch) {
        if (categoryCode == null || categoryCode.isBlank()) {
            throw new IllegalArgumentException("大类编码不能为空");
        }
        if (batch < 1 || batch > JdbcQualificationStore.MAX_IDS) {
            throw new IllegalArgumentException("一批 1 到 " + JdbcQualificationStore.MAX_IDS + " 份");
        }
        LocalDate today = today();
        List<MillQualification> page = qualifications.pageByStatus(QualificationStatus.APPROVED,
                cursor == null ? Long.MAX_VALUE : cursor, batch);
        Map<Long, Long> enterpriseOf = new LinkedHashMap<>();
        page.stream().filter(row -> row.validOn(today))
                .forEach(row -> enterpriseOf.put(row.qualificationId(), row.enterpriseId()));
        List<Long> enterpriseIds = new ArrayList<>();
        if (!enterpriseOf.isEmpty()) {
            Map<Long, List<RegisteredCategory>> categories = qualifications.categoriesOf(enterpriseOf.keySet());
            enterpriseOf.forEach((qualificationId, enterpriseId) -> {
                boolean has = categories.getOrDefault(qualificationId, List.of()).stream()
                        .anyMatch(row -> row.categoryCode().equals(categoryCode) && row.validOn(today));
                if (has) {
                    enterpriseIds.add(enterpriseId);
                }
            });
        }
        Long next = page.size() < batch ? null : page.get(page.size() - 1).qualificationId();
        return new QualifiedEnterprises(enterpriseIds, next);
    }

    /** 按大类反查，翻到底：现在在这个大类有有效资格的全部企业。说明见 {@link #enterprisesQualifiedFor(String, Long, int)}。 */
    public List<Long> enterprisesQualifiedFor(String categoryCode) {
        List<Long> all = new ArrayList<>();
        Long cursor = null;
        do {
            QualifiedEnterprises page = enterprisesQualifiedFor(categoryCode, cursor, JdbcQualificationStore.MAX_IDS);
            all.addAll(page.enterpriseIds());
            cursor = page.nextCursor();
        } while (cursor != null);
        return all;
    }

    /** 这些企业各自现在有效的资格大类的编码；没有有效资格的不在结果里。 */
    private Map<Long, Set<String>> validCodesByEnterprise(List<Long> enterpriseIds) {
        LocalDate today = today();
        Map<Long, Long> enterpriseOf = new LinkedHashMap<>();
        for (int from = 0; from < enterpriseIds.size(); from += JdbcQualificationStore.MAX_IDS) {
            qualifications.findByEnterprises(enterpriseIds.subList(from,
                    Math.min(enterpriseIds.size(), from + JdbcQualificationStore.MAX_IDS))).stream()
                    .filter(row -> row.validOn(today))
                    .forEach(row -> enterpriseOf.put(row.qualificationId(), row.enterpriseId()));
        }
        Map<Long, Set<String>> codes = new LinkedHashMap<>();
        List<Long> qualificationIds = new ArrayList<>(enterpriseOf.keySet());
        for (int from = 0; from < qualificationIds.size(); from += JdbcQualificationStore.MAX_IDS) {
            qualifications.categoriesOf(qualificationIds.subList(from,
                    Math.min(qualificationIds.size(), from + JdbcQualificationStore.MAX_IDS)))
                    .forEach((qualificationId, rows) -> rows.stream().filter(row -> row.validOn(today))
                            .forEach(row -> codes.computeIfAbsent(enterpriseOf.get(qualificationId),
                                    id -> new TreeSet<>()).add(row.categoryCode())));
        }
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
