package com.sdp.enterprise.scope;

import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.Permissions;
import com.sdp.common.paging.KeysetPage;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.buyer.Buyer;
import com.sdp.enterprise.buyer.BuyerQueries;
import com.sdp.enterprise.buyer.BuyerType;
import com.sdp.enterprise.qualification.MillQualification;
import com.sdp.enterprise.qualification.QualificationApplication;
import com.sdp.enterprise.qualification.QualificationCategoryLookup;
import com.sdp.enterprise.qualification.QualificationCategoryLookup.CategoryOption;
import com.sdp.enterprise.qualification.RegisteredCategory;
import com.sdp.enterprise.qualification.persistence.biz.JdbcQualificationApplicationStore;
import com.sdp.enterprise.qualification.persistence.biz.JdbcQualificationStore;
import com.sdp.enterprise.scope.CategoryPoolLookup.LowPool;
import com.sdp.enterprise.scope.CategoryPoolLookup.PoolSize;
import com.sdp.enterprise.scope.ScopeChangeRules.FrequentChange;
import com.sdp.enterprise.scope.ScopeChangeViews.BuyerCategory;
import com.sdp.enterprise.scope.ScopeChangeViews.BuyerScope;
import com.sdp.enterprise.scope.ScopeChangeViews.CategoryState;
import com.sdp.enterprise.scope.ScopeChangeViews.FrequentItem;
import com.sdp.enterprise.scope.ScopeChangeViews.FrequentView;
import com.sdp.enterprise.scope.ScopeChangeViews.LowPoolItem;
import com.sdp.enterprise.scope.ScopeChangeViews.LowPoolView;
import com.sdp.enterprise.scope.ScopeChangeViews.OutOfScopeItem;
import com.sdp.enterprise.scope.ScopeChangeViews.OutOfScopeView;
import com.sdp.enterprise.scope.ScopeChangeViews.Overview;
import com.sdp.enterprise.scope.ScopeChangeViews.SourceKind;
import com.sdp.enterprise.scope.persistence.biz.JdbcScopeChangeStore;
import com.sdp.enterprise.scope.persistence.biz.JdbcScopeChangeStore.OpenCategory;
import com.sdp.enterprise.scope.persistence.biz.JdbcScopeOutRequestStore;
import com.sdp.enterprise.scope.persistence.biz.JdbcScopeOutRequestStore.OutRequest;
import com.sdp.enterprise.scope.persistence.biz.JdbcScopeOutRequestStore.Totals;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 可见范围管理的只读入口（PG-O04）：各购买主体现在的可见范围和每个大类的来源、指标卡、三项范围异常的监控（OP-26、US-O06）。
 *
 * <p>范围不存表：这里读的是登记的资格大类，和 {@link com.sdp.enterprise.qualification.QualificationScopeQueries}
 * 用同一个“有效”的判断（资格已通过、没过有效期，大类在册、没过有效期），只是多带了来源和还在办的变更单。
 *
 * <p>三项监控的口径：
 * <ul>
 *   <li>对范围外品类的请求：近 N 天（默认 7）{@link ScopeOutOfScopeRecorder} 记下的次数，按账号、大类、入口合计。</li>
 *   <li>短期内反复增减资格大类：近 N 天（默认 90，按生效日算）里同一家厂家的同一个大类，已执行的增加和减少合起来达到 M 次（默认 2）。</li>
 *   <li>品类有效池不足：问 {@link CategoryPoolLookup}；数据池没有来源时如实回答“没有来源”，不编数。</li>
 * </ul>
 */
public class ScopeChangeQueries {

    public static final int MAX_PAGE_SIZE = 50;

    static final int MONITOR_LIMIT = 200;
    /** 算反复增减时最多读多少张已执行的变更单。 */
    static final int EXECUTED_LIMIT = 2000;

    private final JdbcScopeChangeStore changes;
    private final JdbcScopeOutRequestStore outRequests;
    private final JdbcQualificationStore qualifications;
    private final JdbcQualificationApplicationStore applications;
    private final QualificationCategoryLookup categories;
    private final BuyerQueries buyers;
    private final CategoryPoolLookup pools;
    private final ScopeChangeProperties properties;
    private final Clock clock;

    public ScopeChangeQueries(JdbcScopeChangeStore changes, JdbcScopeOutRequestStore outRequests,
            JdbcQualificationStore qualifications, JdbcQualificationApplicationStore applications,
            QualificationCategoryLookup categories, BuyerQueries buyers, CategoryPoolLookup pools,
            ScopeChangeProperties properties, Clock clock) {
        this.changes = changes;
        this.outRequests = outRequests;
        this.qualifications = qualifications;
        this.applications = applications;
        this.categories = categories;
        this.buyers = buyers;
        this.pools = pools;
        this.properties = properties;
        this.clock = clock;
    }

    /** 指标卡。 */
    public Overview overview() {
        Permissions.require(Feature.OP_VISIBLE_SCOPE, AccessLevel.READ);
        LocalDate today = today();
        Map<ScopeChangeStatus, Long> open = changes.countOpen();
        Totals out = outRequests.totals(outOfScopeSince(today));
        long frequentEnterprises = frequentChanges(today).stream().map(FrequentChange::enterpriseId).distinct()
                .count();
        boolean poolAvailable = pools.available();
        Integer lowPoolBuyers = poolAvailable
                ? (int) pools.lowPools(MONITOR_LIMIT).stream().map(LowPool::buyerId).distinct().count() : null;
        return new Overview(open.getOrDefault(ScopeChangeStatus.PENDING_QUALIFICATION, 0L),
                open.getOrDefault(ScopeChangeStatus.PENDING_REVIEW, 0L),
                open.getOrDefault(ScopeChangeStatus.PENDING_EFFECTIVE, 0L), out.requests(), out.enterprises(),
                (int) frequentEnterprises, poolAvailable, lowPoolBuyers);
    }

    /**
     * 有效的购买主体一页：各自现在的可见范围、每个大类的来源，加上还在办的变更单带来的“申请中”“待移除”。
     *
     * @param pageSize 1 到 {@link #MAX_PAGE_SIZE}
     */
    public KeysetPage<BuyerScope> buyerScopes(String cursor, int pageSize) {
        Permissions.require(Feature.OP_VISIBLE_SCOPE, AccessLevel.READ);
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("一页 1 到 " + MAX_PAGE_SIZE + " 个");
        }
        LocalDate today = today();
        KeysetPage<Buyer> page = buyers.pageActiveBuyers(cursor, pageSize);
        Map<Long, List<Long>> members = new LinkedHashMap<>();
        Set<Long> enterpriseIds = new LinkedHashSet<>();
        for (Buyer buyer : page.items()) {
            List<Long> found = buyers.enterpriseIdsOf(buyer.buyerId());
            members.put(buyer.buyerId(), found);
            enterpriseIds.addAll(found);
        }

        Map<Long, MillQualification> qualificationOf = new HashMap<>();
        Map<Long, List<RegisteredCategory>> registered = new HashMap<>();
        List<OpenCategory> open = new ArrayList<>();
        for (List<Long> chunk : chunks(enterpriseIds, JdbcScopeChangeStore.MAX_IDS)) {
            List<MillQualification> found = qualifications.findByEnterprises(chunk);
            found.forEach(row -> qualificationOf.put(row.enterpriseId(), row));
            registered.putAll(qualifications
                    .categoriesOf(found.stream().map(MillQualification::qualificationId).toList()));
            open.addAll(changes.openCategories(chunk));
        }
        Map<Long, ScopeChange> openChanges = new HashMap<>();
        Map<Long, List<ScopeChangeCategory>> openRows = new HashMap<>();
        for (List<Long> chunk : chunks(open.stream().map(OpenCategory::changeId).collect(Collectors.toSet()),
                JdbcScopeChangeStore.MAX_IDS)) {
            changes.findAll(chunk).forEach(change -> openChanges.put(change.changeId(), change));
            openRows.putAll(changes.categoriesOf(chunk));
        }
        Map<Long, QualificationApplication> sources = new HashMap<>();
        for (List<Long> chunk : chunks(registered.values().stream().flatMap(List::stream)
                .filter(category -> category.validOn(today)).map(RegisteredCategory::sourceApplicationId)
                .collect(Collectors.toSet()), JdbcScopeChangeStore.MAX_IDS)) {
            sources.putAll(applications.findAll(chunk));
        }
        Set<String> codes = new LinkedHashSet<>();
        registered.values().forEach(rows -> rows.forEach(row -> codes.add(row.categoryCode())));
        open.forEach(row -> codes.add(row.categoryCode()));
        Map<String, CategoryOption> catalog = categories.lookup(codes);
        boolean poolAvailable = pools.available();
        Map<Long, PoolSize> poolOf = poolAvailable ? pools.poolsOf(members.keySet()) : Map.of();

        List<BuyerScope> scopes = new ArrayList<>();
        for (Buyer buyer : page.items()) {
            List<Long> own = members.get(buyer.buyerId());
            PoolSize pool = poolOf.get(buyer.buyerId());
            List<BuyerCategory> rows = new ArrayList<>();
            Set<Long> pending = new LinkedHashSet<>();
            for (Long enterpriseId : own) {
                MillQualification qualification = qualificationOf.get(enterpriseId);
                Map<String, OpenCategory> openOf = open.stream()
                        .filter(row -> row.enterpriseId() == enterpriseId && openChanges.containsKey(row.changeId()))
                        .collect(Collectors.toMap(OpenCategory::categoryCode, row -> row, (first, second) -> first));
                openOf.values().forEach(row -> pending.add(row.changeId()));
                if (qualification == null) {
                    continue;
                }
                SourceKind kind = enterpriseId == buyer.principalEnterpriseId() ? SourceKind.SELF
                        : SourceKind.GROUP_MEMBER;
                Set<String> effective = new LinkedHashSet<>();
                if (qualification.validOn(today)) {
                    for (RegisteredCategory category : registered.getOrDefault(qualification.qualificationId(),
                            List.of())) {
                        if (!category.validOn(today)) {
                            continue;
                        }
                        effective.add(category.categoryCode());
                        OpenCategory held = openOf.get(category.categoryCode());
                        ScopeChange change = held == null ? null : openChanges.get(held.changeId());
                        boolean removing = change != null && change.type() == ScopeChangeType.REDUCE;
                        CategoryOption option = catalog.get(category.categoryCode());
                        QualificationApplication source = sources.get(category.sourceApplicationId());
                        rows.add(new BuyerCategory(category.categoryCode(), nameOf(option, category.categoryCode()),
                                category.steel(), enterpriseId, qualification.enterpriseName(), kind,
                                source == null ? null : source.applicationNo(), category.productIds(),
                                ScopeChangeService.productNames(option, category.productIds()),
                                category.validFrom(), category.validTo(),
                                removing ? CategoryState.PENDING_REMOVAL : CategoryState.EFFECTIVE,
                                removing ? change.changeId() : null, removing ? change.effectiveDate() : null,
                                poolCount(pool, category.categoryCode())));
                    }
                }
                // 申请增加、还没有生效的：现在还看不到，列出来让运营知道有一张在办
                for (OpenCategory held : openOf.values()) {
                    ScopeChange change = openChanges.get(held.changeId());
                    if (change.type() != ScopeChangeType.ADD || effective.contains(held.categoryCode())) {
                        continue;
                    }
                    ScopeChangeCategory applying = openRows.getOrDefault(held.changeId(), List.of()).stream()
                            .filter(row -> row.categoryCode().equals(held.categoryCode())).findFirst().orElse(null);
                    if (applying == null) {
                        continue;
                    }
                    CategoryOption option = catalog.get(held.categoryCode());
                    rows.add(new BuyerCategory(held.categoryCode(), nameOf(option, held.categoryCode()),
                            applying.steel(), enterpriseId, qualification.enterpriseName(), kind,
                            change.applicationNo(), applying.productIds(),
                            ScopeChangeService.productNames(option, applying.productIds()), null, null,
                            CategoryState.APPLYING, change.changeId(), change.effectiveDate(),
                            poolCount(pool, held.categoryCode())));
                }
            }
            rows.sort(Comparator.comparing(BuyerCategory::categoryCode)
                    .thenComparing(BuyerCategory::sourceEnterpriseId));
            scopes.add(new BuyerScope(buyer.buyerId(), buyer.name(), buyer.type() == BuyerType.GROUP, own.size(),
                    rows, pool == null ? null : pool.enterprises(), pending.size()));
        }
        return new KeysetPage<>(scopes, page.nextCursor());
    }

    /** 监控：近几天对范围外品类的请求，最近的在前，最多 {@link #MONITOR_LIMIT} 条。 */
    public OutOfScopeView outOfScopeRequests() {
        Permissions.require(Feature.OP_VISIBLE_SCOPE, AccessLevel.READ);
        List<OutRequest> rows = outRequests.since(outOfScopeSince(today()), MONITOR_LIMIT);
        Map<String, CategoryOption> catalog = categories
                .lookup(rows.stream().map(OutRequest::categoryCode).collect(Collectors.toSet()));
        return new OutOfScopeView(properties.getOutOfScopeWindowDays(), rows.stream()
                .map(row -> new OutOfScopeItem(row.enterpriseId(), row.enterpriseName(), row.accountLabel(),
                        row.categoryCode(), nameOf(catalog.get(row.categoryCode()), row.categoryCode()),
                        ScopeRequestEntry.of(row.entry()).label(), row.count(), row.lastAt()))
                .toList());
    }

    /** 监控：短期内反复增减同一个资格大类的厂家和它的变更轨迹，最多 {@link #MONITOR_LIMIT} 条。 */
    public FrequentView frequentChanges() {
        Permissions.require(Feature.OP_VISIBLE_SCOPE, AccessLevel.READ);
        List<FrequentChange> found = frequentChanges(today());
        Map<String, CategoryOption> catalog = categories
                .lookup(found.stream().map(FrequentChange::categoryCode).collect(Collectors.toSet()));
        return new FrequentView(properties.getFrequentWindowDays(), properties.getFrequentThreshold(),
                found.stream().limit(MONITOR_LIMIT)
                        .map(item -> new FrequentItem(item.enterpriseId(), item.enterpriseName(),
                                item.categoryCode(), nameOf(catalog.get(item.categoryCode()), item.categoryCode()),
                                item.steps(), null))
                        .toList());
    }

    /** 监控：品类有效池不足的购买主体和大类，最多 {@link #MONITOR_LIMIT} 条。数据池没有来源时如实说没有。 */
    public LowPoolView lowPools() {
        Permissions.require(Feature.OP_VISIBLE_SCOPE, AccessLevel.READ);
        if (!pools.available()) {
            return new LowPoolView(false, List.of());
        }
        List<LowPool> found = pools.lowPools(MONITOR_LIMIT);
        Map<String, CategoryOption> catalog = categories
                .lookup(found.stream().map(LowPool::categoryCode).collect(Collectors.toSet()));
        return new LowPoolView(true, found.stream()
                .map(pool -> new LowPoolItem(pool, nameOf(catalog.get(pool.categoryCode()), pool.categoryCode())))
                .toList());
    }

    private List<FrequentChange> frequentChanges(LocalDate today) {
        List<ScopeChange> executed = changes.executedSince(
                today.minusDays(properties.getFrequentWindowDays() - 1L), EXECUTED_LIMIT);
        Map<Long, List<ScopeChangeCategory>> rows = new HashMap<>();
        for (List<Long> chunk : chunks(executed.stream().map(ScopeChange::changeId).toList(),
                JdbcScopeChangeStore.MAX_IDS)) {
            rows.putAll(changes.categoriesOf(chunk));
        }
        return ScopeChangeRules.frequent(executed, rows, properties.getFrequentThreshold());
    }

    /** 两个窗口的“近 N 天”都含今天。 */
    private LocalDate outOfScopeSince(LocalDate today) {
        return today.minusDays(properties.getOutOfScopeWindowDays() - 1L);
    }

    private LocalDate today() {
        return EnterpriseTime.now(clock).toLocalDate();
    }

    private static Integer poolCount(PoolSize pool, String categoryCode) {
        return pool == null ? null : pool.of(categoryCode).orElse(0);
    }

    private static String nameOf(CategoryOption option, String code) {
        return option == null ? code : option.name();
    }

    private static List<List<Long>> chunks(Collection<Long> ids, int size) {
        List<Long> all = new ArrayList<>(ids);
        List<List<Long>> parts = new ArrayList<>();
        for (int from = 0; from < all.size(); from += size) {
            parts.add(all.subList(from, Math.min(from + size, all.size())));
        }
        return parts;
    }
}
