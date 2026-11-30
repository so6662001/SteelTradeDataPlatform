package com.sdp.enterprise.listing;

import static com.sdp.enterprise.EnterpriseTestKit.as;
import static com.sdp.enterprise.EnterpriseTestKit.creditCode;
import static com.sdp.enterprise.EnterpriseTestKit.downstreamAdmin;
import static com.sdp.enterprise.EnterpriseTestKit.operator;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.params.ParamReader;
import com.sdp.enterprise.EnterpriseTestKit.CapturingAudit;
import com.sdp.enterprise.EnterpriseTestKit.TestClock;
import com.sdp.enterprise.EnterpriseTestKit.TestIds;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.admission.DeclaredCategory;
import com.sdp.enterprise.admission.InMemoryAcceptedCategoryLookup;
import com.sdp.enterprise.admission.persistence.biz.JdbcAdmissionStore;
import com.sdp.enterprise.buyer.BuyerQueries;
import com.sdp.enterprise.listing.ListingBrandLookup.BrandFacts;
import com.sdp.enterprise.listing.persistence.biz.JdbcAnonymousCodeStore;
import com.sdp.enterprise.listing.persistence.biz.JdbcDeclarationCheckStore;
import com.sdp.enterprise.listing.persistence.biz.JdbcDeclarationStore;
import com.sdp.enterprise.listing.persistence.biz.JdbcListingStore;
import com.sdp.enterprise.listing.persistence.biz.JdbcScaleBandStore;
import com.sdp.enterprise.persistence.biz.JdbcBuyerStore;
import com.sdp.enterprise.persistence.biz.JdbcEnterpriseStore;
import com.sdp.enterprise.persistence.biz.JdbcSectorStatusStore;
import com.sdp.enterprise.status.SectorStatus;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.notify.InMemoryNotificationPublisher;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * 上架的集成测试共用的一套装配：真的存取对象（连 it_lst_ 临时表），内存里的留痕和通知，能拨动的时钟，
 * 固定的大类、地区、品牌清单。企业标识都在 Q 线专用的 9525000 到 9529999 里，购买主体标识在 95250000 起的一段里。
 */
final class ListingFixture {

    /** 2026-11-30 10:00（东八区）。 */
    static final Instant START = Instant.parse("2026-11-30T02:00:00Z");

    static final String STEEL = "CONSTRUCTION_STEEL";
    static final String STEEL_2 = "MEDIUM_PLATE";
    static final String STEEL_3 = "PIPE";
    static final String NON_STEEL = "AUX_MATERIAL";
    static final String REFUSED = "NS_CEMENT";

    static final String CITY = "320200";
    static final String CITY_2 = "330100";
    static final String BRAND = "BR_SHAGANG";

    static final NonSteelBand BAND_LOW = new NonSteelBand(0, 500);
    static final NonSteelBand BAND_MID = new NonSteelBand(500, 2000);

    private static final AtomicLong NEXT_ENTERPRISE = new AtomicLong(9_525_100L);
    private static final AtomicLong NEXT_BUYER = new AtomicLong(95_250_100L);

    final TestClock clock = new TestClock(START);
    final InMemoryAuditLogger audit = new InMemoryAuditLogger();
    final CapturingAudit captured = new CapturingAudit(audit);
    final InMemoryNotificationPublisher notifications = new InMemoryNotificationPublisher();
    final InMemoryAcceptedCategoryLookup categories = InMemoryAcceptedCategoryLookup.prototypeCatalog();
    final ListingRegionLookup regions = InMemoryListingRegionLookup.prototypeCatalog();
    final AtomicReference<CurrentScaleBands> bands = new AtomicReference<>(CurrentScaleBands.DEFAULT);
    final AtomicReference<Boolean> providesPrice = new AtomicReference<>();
    final Map<Long, Boolean> overlap = new LinkedHashMap<>();
    final List<ListingChange> published = new CopyOnWriteArrayList<>();
    final AtomicReference<Supplier<ParamReader>> params = new AtomicReference<>(() -> null);

    final JdbcListingStore listings;
    final JdbcDeclarationStore declarations;
    final JdbcAnonymousCodeStore codes;
    final JdbcDeclarationCheckStore checks;
    final JdbcScaleBandStore scaleBandStore;
    final JdbcAdmissionStore admissions;
    final JdbcSectorStatusStore statuses;
    final JdbcEnterpriseStore enterprises;
    final BuyerQueries buyers;
    final ListingViewAssembler views;
    final ListingQueries queries;
    final AnonymousCodeService anonymousCodes;
    final ListingService service;
    final ListingReviewService reviews;
    final DeclarationCheckService checkService;

    private final ListingItDb db;
    private final TestIds ids = new TestIds();

    ListingFixture(ListingItDb db) {
        this.db = db;
        listings = new JdbcListingStore(db.app(), db.tables());
        declarations = new JdbcDeclarationStore(db.app(), db.tables());
        codes = new JdbcAnonymousCodeStore(db.app(), db.tables());
        checks = new JdbcDeclarationCheckStore(db.app(), db.tables());
        scaleBandStore = new JdbcScaleBandStore(db.app(), db.tables());
        admissions = new JdbcAdmissionStore(db.app(), db.admissionTables());
        statuses = new JdbcSectorStatusStore(db.app(), db.enterpriseTables());
        enterprises = new JdbcEnterpriseStore(db.app(), db.enterpriseTables());
        buyers = new BuyerQueries(new JdbcBuyerStore(db.app(), db.enterpriseTables()));
        ListingBrandLookup brands = new FixedBrands();
        ScaleBandSource scaleBands = bands::get;
        PoolCycleCalendar poolCycles = PoolCycleCalendar.byFrequency(() -> params.get().get());
        views = new ListingViewAssembler(listings, declarations, buyers, categories, regions, brands, scaleBands);
        queries = new ListingQueries(listings, declarations, admissions);
        ListingNotifier notifier = new ListingNotifier(notifications);
        ListingEvents events = new ListingEvents(() -> List.of(published::add));
        anonymousCodes = new AnonymousCodeService(codes, listings, buyers, new Random(20261130L), clock);
        service = new ListingService(listings, declarations, admissions, statuses, buyers,
                new ListingService.Lookups(categories, regions, brands, scaleBands,
                        enterpriseId -> Optional.ofNullable(providesPrice.get()),
                        (categoryCodes, buyerIds) -> {
                            Map<Long, Boolean> known = new LinkedHashMap<>();
                            buyerIds.forEach(buyerId -> {
                                if (overlap.containsKey(buyerId)) {
                                    known.put(buyerId, overlap.get(buyerId));
                                }
                            });
                            return known;
                        }, poolCycles),
                views, notifier, events, ids, captured, db.appTransaction(), clock);
        reviews = new ListingReviewService(listings, declarations, enterprises, statuses, buyers, anonymousCodes,
                poolCycles, views, notifier, events, ids, captured, db.appTransaction(), clock);
        checkService = new DeclarationCheckService(checks, listings, enterprises, queries, categories, regions,
                () -> params.get().get(), notifier, captured, db.appTransaction(), clock);
    }

    LocalDateTime now() {
        return EnterpriseTime.now(clock);
    }

    /** 一家准入已经通过、板块状态正常的企业；第一个大类是准入时申报的主营。 */
    long newAdmitted(String... admissionCodes) {
        long enterpriseId = newEnterprise();
        admit(enterpriseId, "APPROVED", admissionCodes.length == 0 ? new String[] {STEEL} : admissionCodes);
        sectorStatus(enterpriseId, SectorStatus.NORMAL);
        return enterpriseId;
    }

    /** 一家只有企业档案的企业：没有准入申请，也没有板块状态。 */
    long newEnterprise() {
        long enterpriseId = NEXT_ENTERPRISE.incrementAndGet();
        LocalDateTime now = now();
        db.admin().update("INSERT INTO " + db.table("enterprise") + " (enterprise_id, name, credit_code, "
                + "upstream_identity, downstream_identity, enterprise_type, joined_at, certified_at, cert_synced_at, "
                + "profile_version, created_at, updated_at) VALUES (?, ?, ?, 0, 1, 'TRADER', ?, ?, ?, 1, ?, ?)",
                enterpriseId, nameOf(enterpriseId), creditCode(enterpriseId), now, now, now, now, now);
        return enterpriseId;
    }

    static String nameOf(long enterpriseId) {
        return "测试钢贸" + enterpriseId + "有限公司";
    }

    /** 写一份准入申请（状态直接给定）和它申报的大类。 */
    void admit(long enterpriseId, String status, String... codes) {
        LocalDateTime now = now();
        boolean approved = "APPROVED".equals(status);
        long applicationId = enterpriseId + 100_000_000L;
        db.admin().update("INSERT INTO " + db.table("downstream_admission") + " (application_id, enterprise_id, "
                + "enterprise_name, status, status_version, business_form, non_steel_only, source, "
                + "certified_at_submit, submit_seq, submitted_by, submitted_by_name, first_submitted_at, submitted_at, "
                + "conclusion, reviewed_by, reviewed_at, created_at, updated_at) VALUES (?, ?, ?, ?, 1, 'TRADER', 0, "
                + "'SELF_REGISTERED', 1, 1, ?, '联系人', ?, ?, ?, ?, ?, ?, ?)", applicationId, enterpriseId,
                nameOf(enterpriseId), status, enterpriseId * 10 + 1, now, now, approved ? "APPROVE" : null,
                approved ? 501L : null, approved ? now : null, now, now);
        for (int i = 0; i < codes.length; i++) {
            db.admin().update("INSERT INTO " + db.table("downstream_admission_category") + " (application_id, "
                    + "submit_seq, category_code, is_main, created_at) VALUES (?, 1, ?, ?, ?)", applicationId,
                    codes[i], i == 0 ? 1 : 0, now);
        }
    }

    /** 把企业的板块状态直接写成给定的样子。 */
    void sectorStatus(long enterpriseId, SectorStatus status) {
        LocalDateTime now = now();
        db.admin().update("INSERT INTO " + db.table("enterprise_downstream_status") + " (enterprise_id, status, "
                + "status_version, status_changed_at, created_at, updated_at) VALUES (?, ?, 1, ?, ?, ?) "
                + "ON DUPLICATE KEY UPDATE status = VALUES(status), status_version = status_version + 1, "
                + "status_changed_at = VALUES(status_changed_at), updated_at = VALUES(updated_at)", enterpriseId,
                status.name(), now, now, now);
    }

    /** 一个有效的购买主体。 */
    long newBuyer(String name) {
        return newBuyer(name, "ACTIVE");
    }

    long newBuyer(String name, String status) {
        long buyerId = NEXT_BUYER.incrementAndGet();
        LocalDateTime now = now();
        db.admin().update("INSERT INTO " + db.table("buyer") + " (buyer_id, buyer_type, name, "
                + "principal_enterprise_id, status, version, created_at, updated_at) VALUES (?, 'SINGLE', ?, ?, ?, 1, "
                + "?, ?)", buyerId, name, buyerId, status, now, now);
        return buyerId;
    }

    /** 只经营钢材的画像：无锡，第一个大类是主营，年销量 5–20 万吨，全量上传。 */
    static ProfileSubmission steelProfile(String... codes) {
        return new ProfileSubmission(CITY, declared(codes.length == 0 ? new String[] {STEEL} : codes), List.of(),
                SteelScaleBand.FROM_5_TO_20, null, ListingCoverage.FULL);
    }

    /** 钢材和非钢材都经营的画像。 */
    static ProfileSubmission mixedProfile() {
        return new ProfileSubmission(CITY, declared(STEEL, NON_STEEL), List.of(BRAND), SteelScaleBand.FROM_5_TO_20,
                BAND_MID, ListingCoverage.MAIN_CATEGORY);
    }

    static List<DeclaredCategory> declared(String... codes) {
        List<DeclaredCategory> declared = new ArrayList<>();
        for (String code : codes) {
            declared.add(new DeclaredCategory(code, declared.isEmpty()));
        }
        return declared;
    }

    /** 企业管理员申请上架。 */
    ListingView apply(long enterpriseId, ListingMode mode, List<Long> targets, ProfileSubmission profile) {
        AtomicReference<ListingView> view = new AtomicReference<>();
        as(downstreamAdmin(enterpriseId), () -> view.set(service.apply(mode, targets, profile, true, true)));
        return view.get();
    }

    /** 运营（用户 501）下结论。 */
    ListingReviewService.Detail review(long enterpriseId, ReviewConclusion conclusion, String note) {
        AtomicReference<ListingReviewService.Detail> detail = new AtomicReference<>();
        as(operator(501), () -> detail.set(reviews.review(enterpriseId, conclusion, note)));
        return detail.get();
    }

    /** 一家已经实名上架的企业（画像只有钢材）。 */
    long newListed(String... codes) {
        long enterpriseId = newAdmitted(codes);
        apply(enterpriseId, ListingMode.REAL_NAME, null, steelProfile(codes));
        review(enterpriseId, ReviewConclusion.APPROVE, null);
        return enterpriseId;
    }

    /** 做成了的留痕有几条（一次操作在内存留痕里是“开始”“成功”两行，这里只数成功的）。 */
    long succeeded(AuditAction action) {
        return audit.of(action).stream().filter(row -> row.outcome() == AuditOutcome.SUCCESS).count();
    }

    Listing listing(long enterpriseId) {
        return listings.find(enterpriseId).orElseThrow();
    }

    ListingView mine(long enterpriseId) {
        AtomicReference<ListingView> view = new AtomicReference<>();
        as(downstreamAdmin(enterpriseId), () -> view.set(service.mine()));
        return view.get();
    }

    /** 这家企业的变更记录，新的在前。 */
    List<ListingChange> changes(long enterpriseId) {
        return listings.pageChanges(enterpriseId, Long.MAX_VALUE, 100);
    }

    /** 只有一个品牌的清单。 */
    private static final class FixedBrands implements ListingBrandLookup {

        private static final BrandFacts ONLY = new BrandFacts(BRAND, "沙钢", true);
        private static final BrandFacts DISABLED = new BrandFacts("BR_OFF", "停用的品牌", false);

        @Override
        public Map<String, BrandFacts> lookup(Collection<String> brandCodes) {
            Map<String, BrandFacts> found = new LinkedHashMap<>();
            for (String code : brandCodes) {
                if (BRAND.equals(code)) {
                    found.put(code, ONLY);
                } else if (DISABLED.brandCode().equals(code)) {
                    found.put(code, DISABLED);
                }
            }
            return found;
        }

        @Override
        public List<BrandFacts> options() {
            return List.of(ONLY);
        }
    }
}
