package com.sdp.app.biz.masterchange;

import com.sdp.enterprise.listing.CategoryDeclaration;
import com.sdp.enterprise.qualification.MillQualification;
import com.sdp.enterprise.qualification.QualifiedCategory;
import com.sdp.masterdata.change.MasterChangeAudience;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.LongFunction;
import java.util.function.Supplier;

/**
 * 主数据变更要问企业模块的两件事在这里接上（主数据模块和企业模块互相不依赖，接线只能放在应用里）：
 * 哪些厂家现在对某些大类有有效的资格、哪些下游企业现在申报了某些大类。每次都现查，不缓存。
 *
 * <p>厂家这边：把已通过的资格一页一页走一遍，逐家问 {@code QualificationScopeQueries.ownCategoriesOf}
 * （有效与否、有效期都以它为准）。只算企业自己的资格，不含集团里别的成员的：大类变更改的是登记在每家企业名下的资格大类。
 * 企业模块按大类反查的入口 {@code QualificationScopeQueries.enterprisesQualifiedFor} 口径相同，但一次只问一个大类、
 * 只给企业标识；这里还要企业名称和每家全部的资格大类与品名，所以没有用它。厂家是几百家的量级，大类变更一年几次，
 * 这样走得起；厂家多了以后要让企业模块的反查入口把名称和各大类的品名一起给出来，再换过去。
 *
 * <p>下游这边：把板块里的下游企业一批一批走一遍，按上架画像看现在申报的大类。还没有上架过的企业不在里面。
 */
final class QualificationMasterChangeAudience implements MasterChangeAudience {

    /** 一页走多少份资格。 */
    static final int PAGE = 200;

    private final BiFunction<Long, Integer, List<MillQualification>> approvedBefore;
    private final LongFunction<List<QualifiedCategory>> ownCategories;
    private final BiConsumer<Integer, Consumer<List<Long>>> downstreamBatches;
    private final BiFunction<Collection<Long>, LocalDateTime, Map<Long, List<CategoryDeclaration>>> declared;
    private final int maxDeclaredIds;
    private final Supplier<LocalDateTime> now;

    /**
     * @param approvedBefore    已通过的资格，按资格标识从大到小，从某个标识之前取若干份
     *                          （{@code JdbcQualificationStore.pageByStatus(APPROVED, …)}）
     * @param ownCategories     一家企业自己现在有效的资格大类（{@code QualificationScopeQueries.ownCategoriesOf}）
     * @param downstreamBatches 板块里的下游企业，一批一批给（{@code DownstreamAudience.forEachBatch}）
     * @param declared          一批企业在某一刻按画像申报的大类（{@code ListingQueries.declaredByProfileAt}）
     * @param maxDeclaredIds    declared 一次最多问多少家
     * @param now               现在（东八区）
     */
    QualificationMasterChangeAudience(BiFunction<Long, Integer, List<MillQualification>> approvedBefore,
            LongFunction<List<QualifiedCategory>> ownCategories,
            BiConsumer<Integer, Consumer<List<Long>>> downstreamBatches,
            BiFunction<Collection<Long>, LocalDateTime, Map<Long, List<CategoryDeclaration>>> declared,
            int maxDeclaredIds, Supplier<LocalDateTime> now) {
        this.approvedBefore = approvedBefore;
        this.ownCategories = ownCategories;
        this.downstreamBatches = downstreamBatches;
        this.declared = declared;
        this.maxDeclaredIds = maxDeclaredIds;
        this.now = now;
    }

    @Override
    public List<QualifiedMill> millsQualifiedFor(Collection<String> categoryCodes) {
        Set<String> wanted = Set.copyOf(categoryCodes);
        if (wanted.isEmpty()) {
            return List.of();
        }
        List<QualifiedMill> mills = new ArrayList<>();
        Set<Long> seen = new LinkedHashSet<>();
        long before = Long.MAX_VALUE;
        while (true) {
            List<MillQualification> page = approvedBefore.apply(before, PAGE);
            for (MillQualification qualification : page) {
                if (!seen.add(qualification.enterpriseId())) {
                    continue;
                }
                // 过了有效期的、整份资格不在有效状态的，这里得到的是空的
                List<QualifiedCategory> own = ownCategories.apply(qualification.enterpriseId());
                if (own.stream().noneMatch(category -> wanted.contains(category.categoryCode()))) {
                    continue;
                }
                Map<String, Set<Long>> products = new LinkedHashMap<>();
                own.forEach(category -> products.put(category.categoryCode(), Set.copyOf(category.productIds())));
                mills.add(new QualifiedMill(qualification.enterpriseId(), qualification.enterpriseName(), products));
            }
            if (page.size() < PAGE) {
                break;
            }
            before = page.get(page.size() - 1).qualificationId();
        }
        mills.sort(Comparator.comparingLong(QualifiedMill::enterpriseId));
        return mills;
    }

    @Override
    public void forEachDownstreamDeclaring(Collection<String> categoryCodes, int batchSize,
            Consumer<List<Long>> consumer) {
        Set<String> wanted = Set.copyOf(categoryCodes);
        if (wanted.isEmpty()) {
            return;
        }
        LocalDateTime at = now.get();
        downstreamBatches.accept(Math.max(1, Math.min(batchSize, maxDeclaredIds)), ids -> {
            Map<Long, List<CategoryDeclaration>> byEnterprise = declared.apply(ids, at);
            List<Long> hit = ids.stream().filter(id -> byEnterprise.getOrDefault(id, List.of()).stream()
                    .anyMatch(row -> wanted.contains(row.categoryCode()))).toList();
            if (!hit.isEmpty()) {
                consumer.accept(hit);
            }
        });
    }
}
