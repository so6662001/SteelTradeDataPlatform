package com.sdp.enterprise.scope;

import static com.sdp.enterprise.EnterpriseTestKit.as;
import static com.sdp.enterprise.EnterpriseTestKit.operator;
import static com.sdp.enterprise.EnterpriseTestKit.upstreamAdmin;

import com.sdp.common.context.CurrentUser;
import com.sdp.common.id.IdGenerator;
import com.sdp.enterprise.EnterpriseProfileService;
import com.sdp.enterprise.EnterpriseTestKit.CapturingAudit;
import com.sdp.enterprise.EnterpriseTestKit.FakeCertification;
import com.sdp.enterprise.EnterpriseTestKit.TestClock;
import com.sdp.enterprise.EnterpriseTestKit.TestIds;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.buyer.AffiliationBasis;
import com.sdp.enterprise.buyer.BuyerMember;
import com.sdp.enterprise.buyer.BuyerQueries;
import com.sdp.enterprise.buyer.BuyerService;
import com.sdp.enterprise.buyer.MemberRole;
import com.sdp.enterprise.persistence.biz.JdbcBuyerStore;
import com.sdp.enterprise.persistence.biz.JdbcEnterpriseStore;
import com.sdp.enterprise.qualification.ApplicationView;
import com.sdp.enterprise.qualification.BrandProofType;
import com.sdp.enterprise.qualification.BuyerGroupLookup;
import com.sdp.enterprise.qualification.CategoryDecision;
import com.sdp.enterprise.qualification.FirstReviewCommand;
import com.sdp.enterprise.qualification.FirstReviewCommand.BrandLink;
import com.sdp.enterprise.qualification.FirstReviewCommand.CategoryConclusion;
import com.sdp.enterprise.qualification.FirstReviewCommand.MaterialCheck;
import com.sdp.enterprise.qualification.InMemoryQualificationCategoryLookup;
import com.sdp.enterprise.qualification.MaterialVerdict;
import com.sdp.enterprise.qualification.MillQualification;
import com.sdp.enterprise.qualification.QualificationApplication;
import com.sdp.enterprise.qualification.QualificationApplicationService;
import com.sdp.enterprise.qualification.QualificationCategoryLookup.CategoryOption;
import com.sdp.enterprise.qualification.QualificationChangeApplications;
import com.sdp.enterprise.qualification.QualificationExpiryJob;
import com.sdp.enterprise.qualification.QualificationMaterial;
import com.sdp.enterprise.qualification.QualificationNotifier;
import com.sdp.enterprise.qualification.QualificationOpsViews.ApplicationDetail;
import com.sdp.enterprise.qualification.QualificationProperties;
import com.sdp.enterprise.qualification.QualificationReader;
import com.sdp.enterprise.qualification.QualificationReviewService;
import com.sdp.enterprise.qualification.QualificationScopeQueries;
import com.sdp.enterprise.qualification.QualificationSubmission;
import com.sdp.enterprise.qualification.QualificationSubmission.DeclaredBrand;
import com.sdp.enterprise.qualification.QualificationSubmission.DeclaredCategory;
import com.sdp.enterprise.qualification.QualificationSubmission.DeclaredMaterial;
import com.sdp.enterprise.qualification.QualificationView;
import com.sdp.enterprise.qualification.QualifiedCategory;
import com.sdp.enterprise.qualification.ReviewCheck;
import com.sdp.enterprise.qualification.ReviewResult;
import com.sdp.enterprise.qualification.persistence.biz.JdbcMaterialItemStore;
import com.sdp.enterprise.qualification.persistence.biz.JdbcQualificationApplicationStore;
import com.sdp.enterprise.qualification.persistence.biz.JdbcQualificationStore;
import com.sdp.enterprise.scope.ScopeChangeViews.AddCategory;
import com.sdp.enterprise.scope.ScopeChangeViews.AddMaterial;
import com.sdp.enterprise.scope.ScopeChangeViews.ChangeView;
import com.sdp.enterprise.scope.persistence.biz.JdbcScopeChangeStore;
import com.sdp.enterprise.scope.persistence.biz.JdbcScopeOutRequestStore;
import com.sdp.ports.certification.EnterpriseCertificationPort;
import com.sdp.ports.storage.ObjectStoragePort;
import com.sdp.ports.storage.stub.StubObjectStoragePort;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.notify.InMemoryNotificationPublisher;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * 可见范围变更的集成测试共用的一套装配：真的存取对象（连 it_scp_ 临时表），真的资格认证和购买主体的服务，
 * 内存里的留痕、通知、企业认证端口，本机目录上的对象存储替身，能拨动的时钟。受影响的内容和品类有效池是可以换的替身，
 * 默认“没有来源”。企业标识都在 6B 线专用的 9630000 到 9634999 里。
 */
final class ScopeFixture {

    /** 东八区 2026-12-01 10:00。 */
    static final Instant START = Instant.parse("2026-12-01T02:00:00Z");

    static final String STEEL = "CONSTRUCTION_STEEL";
    static final String PIPE = "PIPE";
    static final String PLATE = "MEDIUM_PLATE";
    static final String NS = "AUX_MATERIAL";

    static final long FIRST_REVIEWER = 501;
    static final long SECOND_REVIEWER = 502;

    static final long ITEM_LICENSE = 1;
    static final long ITEM_CAPACITY = 2;
    static final long ITEM_BRAND = 5;
    static final long ITEM_STEEL = 7;
    static final long ITEM_NON_STEEL = 8;

    private static final AtomicLong NEXT_ENTERPRISE = new AtomicLong(9_630_100L);
    private static final byte[] PDF = "%PDF-1.4 虚构的证明材料".getBytes(StandardCharsets.UTF_8);

    final TestClock clock = new TestClock(START);
    final FakeCertification certification = new FakeCertification();
    final InMemoryAuditLogger audit = new InMemoryAuditLogger();
    final CapturingAudit captured = new CapturingAudit(audit);
    final InMemoryNotificationPublisher notifications = new InMemoryNotificationPublisher();
    final QualificationProperties properties = new QualificationProperties();
    final ScopeChangeProperties scopeProperties = new ScopeChangeProperties();
    final InMemoryQualificationCategoryLookup categories = InMemoryQualificationCategoryLookup.prototypeCatalog();
    final IdGenerator ids = new TestIds();
    /** 受影响的内容从哪里来；默认没有来源。 */
    final AtomicReference<ScopeImpactLookup> impacts = new AtomicReference<>(ScopeImpactLookup.UNAVAILABLE);
    /** 品类有效池从哪里来；默认没有来源。 */
    final AtomicReference<CategoryPoolLookup> pools = new AtomicReference<>(CategoryPoolLookup.UNAVAILABLE);
    /** 收到的“可见范围变了”的事件。 */
    final List<VisibleScopeChanged> events = new CopyOnWriteArrayList<>();

    final JdbcQualificationStore qualifications;
    final JdbcQualificationApplicationStore applicationStore;
    final JdbcBuyerStore buyerStore;
    final BuyerQueries buyers;
    final BuyerService buyerService;
    final QualificationApplicationService applications;
    final QualificationReviewService reviews;
    final QualificationExpiryJob expiry;
    final QualificationScopeQueries scope;

    final JdbcScopeChangeStore changeStore;
    final JdbcScopeOutRequestStore outRequestStore;
    final ScopeChangeNotifier notifier;
    final ScopeChangeExecutor executor;
    final ScopeChangeService service;
    final ScopeChangeQueries queries;
    final ScopeOutOfScopeRecorder recorder;
    final ScopeChangeQualificationBridge bridge;

    private final ScopeItDb db;

    ScopeFixture(ScopeItDb db) {
        this.db = db;
        AtomicReference<Optional<EnterpriseCertificationPort>> port = new AtomicReference<>(
                Optional.of(certification));
        AtomicReference<Optional<ObjectStoragePort>> storage = new AtomicReference<>();
        try {
            storage.set(Optional.of(new StubObjectStoragePort(clock, Files.createTempDirectory("it-scp-storage"))));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        qualifications = new JdbcQualificationStore(db.app(), db.tables());
        applicationStore = new JdbcQualificationApplicationStore(db.app(), db.tables());
        JdbcMaterialItemStore items = new JdbcMaterialItemStore(db.app(), db.tables());
        buyerStore = new JdbcBuyerStore(db.app(), db.enterpriseTables());
        JdbcEnterpriseStore enterpriseStore = new JdbcEnterpriseStore(db.app(), db.enterpriseTables());
        EnterpriseProfileService profiles = new EnterpriseProfileService(enterpriseStore, buyerStore, ids, captured,
                db.appTransaction(), port::get, clock);
        buyers = new BuyerQueries(buyerStore);
        buyerService = new BuyerService(buyerStore, enterpriseStore, ids, captured, db.appTransaction(), clock);
        QualificationNotifier qualificationNotifier = new QualificationNotifier(notifications);
        Supplier<Optional<EnterpriseCertificationPort>> cert = port::get;
        Supplier<Optional<ObjectStoragePort>> files = storage::get;
        QualificationReader reader = new QualificationReader(qualifications, applicationStore, categories,
                properties);
        applications = new QualificationApplicationService(qualifications, applicationStore, items, categories,
                reader, qualificationNotifier, cert, files, properties, ids, captured, db.appTransaction(), clock);
        reviews = new QualificationReviewService(qualifications, applicationStore, items, categories, reader,
                qualificationNotifier, profiles, cert, files, properties, ids, captured, db.appTransaction(), clock);
        expiry = new QualificationExpiryJob(qualifications, qualificationNotifier, properties, ids, captured,
                db.appTransaction(), clock);
        scope = new QualificationScopeQueries(qualifications, new BuyerGroupLookup(buyers), clock);

        changeStore = new JdbcScopeChangeStore(db.app(), db.scopeTables());
        outRequestStore = new JdbcScopeOutRequestStore(db.app(), db.scopeTables());
        notifier = new ScopeChangeNotifier(notifications);
        bridge = new ScopeChangeQualificationBridge(changeStore, notifier, ids);
        reviews.setChangeReviewHook(bridge);
        executor = new ScopeChangeExecutor(changeStore, qualifications, scope, notifier, ids, captured,
                db.appTransaction(), clock);
        executor.setPublisher(events::add);
        QualificationChangeApplications changeApplications = new QualificationChangeApplications(qualifications,
                applicationStore, items, categories, qualificationNotifier, ids);
        service = new ScopeChangeService(changeStore, qualifications, changeApplications, categories, buyers,
                (buyerId, enterpriseId, codes) -> impacts.get().impactOf(buyerId, enterpriseId, codes), notifier,
                executor, ids, captured, db.appTransaction(), clock);
        CategoryPoolLookup pool = new CategoryPoolLookup() {
            @Override
            public boolean available() {
                return pools.get().available();
            }

            @Override
            public Map<Long, PoolSize> poolsOf(Collection<Long> buyerIds) {
                return pools.get().poolsOf(buyerIds);
            }

            @Override
            public List<LowPool> lowPools(int limit) {
                return pools.get().lowPools(limit);
            }
        };
        queries = new ScopeChangeQueries(changeStore, outRequestStore, qualifications, applicationStore, categories,
                buyers, pool, scopeProperties, clock);
        recorder = new ScopeOutOfScopeRecorder(outRequestStore, notifier, db.appTransaction(), clock);
    }

    LocalDateTime now() {
        return EnterpriseTime.now(clock);
    }

    LocalDate today() {
        return now().toLocalDate();
    }

    /** 以某个人的身份做一件有结果的事。 */
    static <T> T call(CurrentUser user, Supplier<T> work) {
        AtomicReference<T> result = new AtomicReference<>();
        as(user, () -> result.set(work.get()));
        return result.get();
    }

    // ---------------------------------------------------------------- 资格认证这一边

    /** 一家新企业走完申请、初审、复核，拿到资格（有效期一年）。返回企业标识。 */
    long approved(String... codes) {
        long enterpriseId = NEXT_ENTERPRISE.incrementAndGet();
        certification.certified(enterpriseId);
        long applicationId = submit(enterpriseId, codes).application().application().applicationId();
        firstPass(applicationId);
        secondPass(applicationId);
        return enterpriseId;
    }

    /** 企业管理员上传一份材料，返回材料标识。 */
    long upload(long enterpriseId) {
        AtomicReference<QualificationMaterial> material = new AtomicReference<>();
        as(upstreamAdmin(enterpriseId), () -> material.set(applications.upload("证明材料.pdf", "application/pdf", PDF)));
        return material.get().materialId();
    }

    /** 企业管理员提交一份齐全的申报（首次申请或者到期复核）。 */
    QualificationView submit(long enterpriseId, String... codes) {
        Map<String, CategoryOption> catalog = categories.lookup(List.of(codes));
        List<DeclaredCategory> declared = new ArrayList<>();
        List<DeclaredMaterial> materials = new ArrayList<>();
        materials.add(new DeclaredMaterial(upload(enterpriseId), ITEM_LICENSE, null));
        materials.add(new DeclaredMaterial(upload(enterpriseId), ITEM_CAPACITY, null));
        materials.add(new DeclaredMaterial(upload(enterpriseId), ITEM_BRAND, null));
        for (String code : codes) {
            CategoryOption option = catalog.get(code);
            declared.add(new DeclaredCategory(code, List.of(option.products().get(0).productId())));
            materials.add(new DeclaredMaterial(upload(enterpriseId), option.steel() ? ITEM_STEEL : ITEM_NON_STEEL,
                    code));
        }
        QualificationSubmission submission = new QualificationSubmission(declared,
                List.of(new DeclaredBrand("品牌" + enterpriseId, List.of(codes), BrandProofType.TRADEMARK_CERTIFICATE,
                        List.of())),
                materials, List.of(), true);
        return call(upstreamAdmin(enterpriseId), () -> applications.submit(submission));
    }

    ApplicationDetail detail(long applicationId) {
        return call(operator(FIRST_REVIEWER), () -> reviews.detail(applicationId));
    }

    /** 初审通过要填的全套内容：材料都相符、四项都满足、申报的大类都登记、品牌都关联。 */
    FirstReviewCommand passCommand(long applicationId, LocalDate validTo) {
        return command(applicationId, ReviewResult.PASS, validTo, List.of());
    }

    /**
     * 初审要填的内容。
     *
     * @param notRegistered 结论是不登记的大类
     */
    FirstReviewCommand command(long applicationId, ReviewResult result, LocalDate validTo,
            List<String> notRegistered) {
        ApplicationView view = detail(applicationId).view();
        Map<ReviewCheck, Boolean> checks = new EnumMap<>(ReviewCheck.class);
        for (ReviewCheck check : ReviewCheck.values()) {
            checks.put(check, true);
        }
        return new FirstReviewCommand(result, "材料齐全，核对相符", checks,
                view.materials().stream().map(m -> new MaterialCheck(m.material().materialId(),
                        MaterialVerdict.MATCHED)).toList(),
                view.categories().stream().map(c -> new CategoryConclusion(c.categoryCode(),
                        notRegistered.contains(c.categoryCode()) ? CategoryDecision.NOT_REGISTER
                                : CategoryDecision.REGISTER,
                        c.declaredProductIds())).toList(),
                view.brands().stream().map(b -> new BrandLink(b.brandId(), true)).toList(),
                view.application().affiliates(), validTo);
    }

    ApplicationDetail firstReview(long applicationId, FirstReviewCommand command) {
        return call(operator(FIRST_REVIEWER), () -> reviews.firstReview(applicationId, command));
    }

    /** 运营 501 初审通过。首次申请和到期复核的有效期一年；资格变更的不填有效期。 */
    ApplicationDetail firstPass(long applicationId) {
        boolean change = application(applicationId).change();
        return firstReview(applicationId, passCommand(applicationId, change ? null : today().plusYears(1)));
    }

    ApplicationDetail secondReview(long applicationId, ReviewResult result, String basis) {
        return call(operator(SECOND_REVIEWER), () -> reviews.secondReview(applicationId, result, basis));
    }

    /** 运营 502 复核通过。 */
    ApplicationDetail secondPass(long applicationId) {
        return secondReview(applicationId, ReviewResult.PASS, "复核无误");
    }

    MillQualification qualification(long enterpriseId) {
        return qualifications.findByEnterprise(enterpriseId).orElseThrow();
    }

    QualificationApplication application(long applicationId) {
        return applicationStore.find(applicationId).orElseThrow();
    }

    /** 把一家企业归并到一个购买主体下（运营 501 登记、502 确认）。 */
    void join(long buyerId, long enterpriseId) {
        BuyerMember member = call(operator(FIRST_REVIEWER), () -> buyerService.registerAffiliate(buyerId,
                enterpriseId, MemberRole.AFFILIATED_MILL, AffiliationBasis.EQUITY, null));
        as(operator(SECOND_REVIEWER), () -> buyerService.confirmAffiliate(member.memberId()));
    }

    long buyerIdOf(long enterpriseId) {
        return buyers.buyerOf(enterpriseId).orElseThrow().buyerId();
    }

    /** 这家企业所在的购买主体现在的可见范围（各成员企业有效资格大类的并集）的编码。 */
    List<String> scopeCodes(long enterpriseId) {
        return scope.categoriesOfBuyer(buyerIdOf(enterpriseId)).stream().map(QualifiedCategory::categoryCode)
                .toList();
    }

    // ---------------------------------------------------------------- 变更单

    /** 厂家的企业管理员提交减少（已经确认受影响的内容）。 */
    ChangeView reduce(long enterpriseId, String... codes) {
        return call(upstreamAdmin(enterpriseId), () -> service.submitReduce(List.of(codes), "产线已停产", true));
    }

    /** 厂家的企业管理员申请增加：每个大类报第一个品名，各传一份自产证明。 */
    ChangeView add(long enterpriseId, String... codes) {
        Map<String, CategoryOption> catalog = categories.lookup(List.of(codes));
        List<AddCategory> wanted = new ArrayList<>();
        List<AddMaterial> materials = new ArrayList<>();
        for (String code : codes) {
            CategoryOption option = catalog.get(code);
            wanted.add(new AddCategory(code, List.of(option.products().get(0).productId())));
            materials.add(new AddMaterial(upload(enterpriseId), option.steel() ? ITEM_STEEL : ITEM_NON_STEEL, code));
        }
        return call(upstreamAdmin(enterpriseId), () -> service.submitAdd(wanted, materials, "新产线投产", true));
    }

    /** 运营 501 发起减少。 */
    ChangeView initiate(long enterpriseId, LocalDate effectiveDate, String... codes) {
        return call(operator(FIRST_REVIEWER),
                () -> service.initiateReduce(enterpriseId, List.of(codes), "年度复核不通过", effectiveDate, true));
    }

    /** 运营 502 复核通过。 */
    ChangeView approve(long changeId, LocalDate effectiveDate) {
        return call(operator(SECOND_REVIEWER), () -> service.review(changeId, true, effectiveDate, null));
    }

    ScopeChange change(long changeId) {
        return changeStore.find(changeId).orElseThrow();
    }

    /** 一张增加的变更单对应的资格变更申请走完初审、复核。 */
    void passQualification(ChangeView add) {
        long applicationId = add.change().applicationId();
        firstPass(applicationId);
        secondPass(applicationId);
    }

    ScopeItDb db() {
        return db;
    }
}
