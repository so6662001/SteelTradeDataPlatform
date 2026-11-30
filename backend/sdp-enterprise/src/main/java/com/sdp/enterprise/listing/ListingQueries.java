package com.sdp.enterprise.listing;

import com.sdp.enterprise.admission.AdmissionApplication;
import com.sdp.enterprise.admission.AdmissionStatus;
import com.sdp.enterprise.admission.DeclaredCategory;
import com.sdp.enterprise.admission.persistence.biz.JdbcAdmissionStore;
import com.sdp.enterprise.listing.persistence.biz.JdbcDeclarationStore;
import com.sdp.enterprise.listing.persistence.biz.JdbcListingStore;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 上架、画像、经营大类申报的查询入口，给后面的任务用：名录（谁在名录里、以什么方式）、数据池（企业的上架情况变过没有）、
 * 可见范围（厂家的资格大类和企业申报的经营大类有没有重合）、申报核对。
 *
 * <p>这里不检查权限和数据范围，由调用的一方负责。企业名称不在这里（在企业档案里）。
 */
public class ListingQueries {

    /** 一次按标识取的企业数上限。 */
    public static final int MAX_IDS = JdbcListingStore.MAX_IDS;

    /** 补读变更记录时一次最多多少条。 */
    public static final int MAX_CHANGES = 200;

    private final JdbcListingStore listings;
    private final JdbcDeclarationStore declarations;
    private final JdbcAdmissionStore admissions;

    public ListingQueries(JdbcListingStore listings, JdbcDeclarationStore declarations,
            JdbcAdmissionStore admissions) {
        this.listings = listings;
        this.declarations = declarations;
        this.admissions = admissions;
    }

    /** 一家企业的上架情况；还没有选过上架方式的是“未上架”。 */
    public Listing listingOf(long enterpriseId) {
        return listings.find(enterpriseId).orElseGet(() -> Listing.notListed(enterpriseId));
    }

    /** 一批企业的上架情况（最多 {@link #MAX_IDS} 家）；没有上架记录的不在结果里，就是“未上架”。 */
    public Map<Long, Listing> listingsOf(Collection<Long> enterpriseIds) {
        Map<Long, Listing> found = new LinkedHashMap<>();
        listings.findByIds(enterpriseIds).forEach(listing -> found.put(listing.enterpriseId(), listing));
        return found;
    }

    /** 一家企业现行的画像；没有上架过（没有通过过审核）时为空。 */
    public Optional<ListingProfile> currentProfileOf(long enterpriseId) {
        return listings.find(enterpriseId).filter(listing -> listing.profileVersion() > 0)
                .flatMap(listing -> listings.findProfile(enterpriseId, listing.profileVersion()));
    }

    /**
     * 这家已上架的企业对这个购买主体在名录里可不可见，只看上架方式：实名、匿名都可见，“只对指定厂家可见”要在名单里。
     * 厂家的资格大类和企业的经营大类有没有重合是另一个条件，由可见范围那一边判断。
     */
    public boolean listedFor(long enterpriseId, long buyerId) {
        Optional<Listing> listing = listings.find(enterpriseId).filter(Listing::listed);
        if (listing.isEmpty()) {
            return false;
        }
        return listing.get().mode() != ListingMode.DESIGNATED || listings.isTarget(enterpriseId, buyerId);
    }

    /**
     * at 这一刻这家企业算申报了哪些经营大类（DN-129）：每个大类一行，同一个大类新旧两行都有效时取新的一版。
     * 画像里去掉的大类在下一个数据池调整周期开始以前仍然在里面。
     *
     * <p>准入已经通过、还没有上架过的企业没有画像，它的申报以准入申请里最近一次申报的大类为准
     * （版本号是 0，从准入通过那一刻起）。
     */
    public List<CategoryDeclaration> declaredAt(long enterpriseId, LocalDateTime at) {
        List<CategoryDeclaration> rows = declarations.effectiveAt(enterpriseId, at);
        if (!rows.isEmpty() || currentProfileOf(enterpriseId).isPresent()) {
            return latestPerCategory(rows);
        }
        Optional<AdmissionApplication> approved = admissions.findByEnterprise(enterpriseId)
                .filter(application -> application.status() == AdmissionStatus.APPROVED
                        && application.reviewedAt() != null && !application.reviewedAt().isAfter(at));
        if (approved.isEmpty()) {
            return List.of();
        }
        AdmissionApplication application = approved.get();
        List<CategoryDeclaration> fromAdmission = new ArrayList<>();
        for (DeclaredCategory category : admissions.categories(application.applicationId(),
                application.submitSeq())) {
            fromAdmission.add(new CategoryDeclaration(enterpriseId, category.categoryCode(), 0, category.main(),
                    application.reviewedAt(), null));
        }
        return fromAdmission;
    }

    /**
     * 一批企业（最多 {@link #MAX_IDS} 家）在 at 这一刻按画像算申报了哪些经营大类：企业 → 各大类一行。
     * 只看画像，不回头看准入申请；没有上架过的企业不在结果里。
     */
    public Map<Long, List<CategoryDeclaration>> declaredByProfileAt(Collection<Long> enterpriseIds,
            LocalDateTime at) {
        Map<Long, List<CategoryDeclaration>> grouped = new LinkedHashMap<>();
        for (CategoryDeclaration row : declarations.effectiveAt(enterpriseIds, at)) {
            grouped.computeIfAbsent(row.enterpriseId(), key -> new ArrayList<>()).add(row);
        }
        grouped.replaceAll((enterpriseId, rows) -> latestPerCategory(rows));
        return grouped;
    }

    /**
     * 一家企业在 afterChangeId 之后的变更记录，旧的在前，最多 limit 条（不超过 {@link #MAX_CHANGES}）。
     * 订阅 {@link ListingEventListener} 的一方用它补读漏掉的事件；第一次读 afterChangeId 传 0。
     */
    public List<ListingChange> changesOf(long enterpriseId, long afterChangeId, int limit) {
        if (limit < 1 || limit > MAX_CHANGES) {
            throw new IllegalArgumentException("一次 1 到 " + MAX_CHANGES + " 条");
        }
        return listings.changesAfter(enterpriseId, afterChangeId, limit);
    }

    /** 同一个大类留版本号最大的一行；顺序按大类编码。 */
    static List<CategoryDeclaration> latestPerCategory(List<CategoryDeclaration> rows) {
        Map<String, CategoryDeclaration> latest = new java.util.TreeMap<>();
        for (CategoryDeclaration row : rows) {
            latest.merge(row.categoryCode(), row, (a, b) -> a.version() >= b.version() ? a : b);
        }
        return List.copyOf(latest.values());
    }
}
