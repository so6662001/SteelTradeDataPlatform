package com.sdp.enterprise.qualification;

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
import com.sdp.enterprise.buyer.BuyerQueries;
import com.sdp.enterprise.buyer.BuyerService;
import com.sdp.enterprise.persistence.biz.JdbcBuyerStore;
import com.sdp.enterprise.persistence.biz.JdbcEnterpriseStore;
import com.sdp.enterprise.qualification.FirstReviewCommand.BrandLink;
import com.sdp.enterprise.qualification.FirstReviewCommand.CategoryConclusion;
import com.sdp.enterprise.qualification.FirstReviewCommand.MaterialCheck;
import com.sdp.enterprise.qualification.QualificationCategoryLookup.CategoryOption;
import com.sdp.enterprise.qualification.QualificationOpsViews.ApplicationDetail;
import com.sdp.enterprise.qualification.QualificationSubmission.DeclaredBrand;
import com.sdp.enterprise.qualification.QualificationSubmission.DeclaredCategory;
import com.sdp.enterprise.qualification.QualificationSubmission.DeclaredMaterial;
import com.sdp.enterprise.qualification.persistence.biz.JdbcMaterialItemStore;
import com.sdp.enterprise.qualification.persistence.biz.JdbcQualificationApplicationStore;
import com.sdp.enterprise.qualification.persistence.biz.JdbcQualificationStore;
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
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * 资格认证的集成测试共用的一套装配：真的存取对象（连 it_qual_ 临时表），内存里的留痕、通知、企业认证端口，
 * 本机目录上的对象存储替身，能拨动的时钟。企业标识都在 P 线专用的 9520000 到 9524999 里。
 */
final class QualificationFixture {

    /** 东八区 2026-11-30 10:00。 */
    static final Instant START = Instant.parse("2026-11-30T02:00:00Z");

    static final String STEEL = "CONSTRUCTION_STEEL";
    static final String PIPE = "PIPE";
    static final String NS = "AUX_MATERIAL";

    static final long FIRST_REVIEWER = 501;
    static final long SECOND_REVIEWER = 502;

    static final long ITEM_LICENSE = 1;
    static final long ITEM_CAPACITY = 2;
    static final long ITEM_BRAND = 5;
    static final long ITEM_STEEL = 7;
    static final long ITEM_NON_STEEL = 8;

    private static final AtomicLong NEXT_ENTERPRISE = new AtomicLong(9_520_100L);
    private static final byte[] PDF = "%PDF-1.4 虚构的证明材料".getBytes(StandardCharsets.UTF_8);

    final TestClock clock = new TestClock(START);
    final FakeCertification certification = new FakeCertification();
    final InMemoryAuditLogger audit = new InMemoryAuditLogger();
    final CapturingAudit captured = new CapturingAudit(audit);
    final InMemoryNotificationPublisher notifications = new InMemoryNotificationPublisher();
    final AtomicReference<Optional<EnterpriseCertificationPort>> port = new AtomicReference<>();
    final AtomicReference<Optional<ObjectStoragePort>> storage = new AtomicReference<>();
    final QualificationProperties properties = new QualificationProperties();
    final InMemoryQualificationCategoryLookup categories = InMemoryQualificationCategoryLookup.prototypeCatalog();
    final IdGenerator ids;

    final JdbcQualificationStore qualifications;
    final JdbcQualificationApplicationStore applicationStore;
    final JdbcMaterialItemStore items;
    final JdbcBuyerStore buyerStore;
    final BuyerQueries buyers;
    final BuyerService buyerService;
    final EnterpriseProfileService profiles;
    final QualificationReader reader;
    final QualificationApplicationService applications;
    final QualificationReviewService reviews;
    final QualificationChecklistService checklist;
    final QualificationExpiryJob expiry;
    final QualificationStatistics statistics;
    /** 读不到购买主体的应用里的统计：归并关系答不了。 */
    final QualificationStatistics ownStatistics;
    final QualificationScopeQueries scope;
    final QualificationScopeQueries ownScope;

    private final QualificationItDb db;

    QualificationFixture(QualificationItDb db) {
        this(db, new TestIds());
    }

    /** 标识自己给：要让写出来的行每次都一样的地方用（生成种子脚本）。 */
    QualificationFixture(QualificationItDb db, IdGenerator ids) {
        this.db = db;
        this.ids = ids;
        port.set(Optional.of(certification));
        try {
            storage.set(Optional.of(new StubObjectStoragePort(clock, Files.createTempDirectory("it-qual-storage"))));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        qualifications = new JdbcQualificationStore(db.app(), db.tables());
        applicationStore = new JdbcQualificationApplicationStore(db.app(), db.tables());
        items = new JdbcMaterialItemStore(db.app(), db.tables());
        buyerStore = new JdbcBuyerStore(db.app(), db.enterpriseTables());
        JdbcEnterpriseStore enterpriseStore = new JdbcEnterpriseStore(db.app(), db.enterpriseTables());
        profiles = new EnterpriseProfileService(enterpriseStore, buyerStore, ids, captured, db.appTransaction(),
                port::get, clock);
        buyers = new BuyerQueries(buyerStore);
        buyerService = new BuyerService(buyerStore, enterpriseStore, ids, captured, db.appTransaction(), clock);
        QualificationNotifier notifier = new QualificationNotifier(notifications);
        Supplier<Optional<EnterpriseCertificationPort>> cert = port::get;
        Supplier<Optional<ObjectStoragePort>> files = storage::get;
        reader = new QualificationReader(qualifications, applicationStore, categories, properties);
        applications = new QualificationApplicationService(qualifications, applicationStore, items, categories,
                reader, notifier, cert, files, properties, ids, captured, db.appTransaction(), clock);
        reviews = new QualificationReviewService(qualifications, applicationStore, items, categories, reader,
                notifier, profiles, cert, files, properties, ids, captured, db.appTransaction(), clock);
        checklist = new QualificationChecklistService(items, ids, captured, db.appTransaction(), clock);
        expiry = new QualificationExpiryJob(qualifications, notifier, properties, ids, captured,
                db.appTransaction(), clock);
        BuyerGroupLookup groups = new BuyerGroupLookup(buyers);
        statistics = new QualificationStatistics(qualifications, applicationStore, categories, groups, properties,
                clock);
        ownStatistics = new QualificationStatistics(qualifications, applicationStore, categories,
                new SdpQualificationAutoConfiguration.OwnEnterpriseGroupLookup(), properties, clock);
        scope = new QualificationScopeQueries(qualifications, groups, clock);
        ownScope = new QualificationScopeQueries(qualifications,
                new SdpQualificationAutoConfiguration.OwnEnterpriseGroupLookup(), clock);
    }

    LocalDateTime now() {
        return EnterpriseTime.now(clock);
    }

    LocalDate today() {
        return now().toLocalDate();
    }

    /** 一家新的、企业认证已通过的企业。 */
    long newCertified() {
        long enterpriseId = NEXT_ENTERPRISE.incrementAndGet();
        certification.certified(enterpriseId);
        return enterpriseId;
    }

    /** 企业管理员上传一份材料，返回材料标识。 */
    long upload(long enterpriseId) {
        AtomicReference<QualificationMaterial> material = new AtomicReference<>();
        as(upstreamAdmin(enterpriseId), () -> material.set(applications.upload("证明材料.pdf", "application/pdf", PDF)));
        return material.get().materialId();
    }

    /** 一份齐全的申报：每个大类报第一个品名，一个品牌（名字带企业标识，不会和别家撞），各项材料各传一份。 */
    QualificationSubmission submission(long enterpriseId, String... codes) {
        return branded(enterpriseId, "品牌" + enterpriseId, codes);
    }

    /** 同上，品牌的名字自己给。 */
    QualificationSubmission branded(long enterpriseId, String brandName, String... codes) {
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
        return new QualificationSubmission(declared,
                List.of(new DeclaredBrand(brandName, List.of(codes), BrandProofType.TRADEMARK_CERTIFICATE,
                        List.of())),
                materials, List.of("关联企业" + enterpriseId), true);
    }

    /** 企业管理员提交一份齐全的申报。 */
    QualificationView submit(long enterpriseId, String... codes) {
        return submit(enterpriseId, submission(enterpriseId, codes));
    }

    QualificationView submit(long enterpriseId, QualificationSubmission submission) {
        AtomicReference<QualificationView> view = new AtomicReference<>();
        as(upstreamAdmin(enterpriseId), () -> view.set(applications.submit(submission)));
        return view.get();
    }

    QualificationView mine(long enterpriseId) {
        AtomicReference<QualificationView> view = new AtomicReference<>();
        as(upstreamAdmin(enterpriseId), () -> view.set(applications.mine()));
        return view.get();
    }

    /** 以某个人的身份做一件有结果的事。 */
    static <T> T call(CurrentUser user, Supplier<T> work) {
        AtomicReference<T> result = new AtomicReference<>();
        as(user, () -> result.set(work.get()));
        return result.get();
    }

    ApplicationDetail detail(long applicationId) {
        return call(operator(FIRST_REVIEWER), () -> reviews.detail(applicationId));
    }

    /** 初审通过要填的全套内容：材料都相符、四项都满足、申报的大类都登记、品牌都关联。 */
    FirstReviewCommand passCommand(long applicationId, LocalDate validTo) {
        ApplicationView view = detail(applicationId).view();
        Map<ReviewCheck, Boolean> checks = new EnumMap<>(ReviewCheck.class);
        for (ReviewCheck check : ReviewCheck.values()) {
            checks.put(check, true);
        }
        return new FirstReviewCommand(ReviewResult.PASS, "材料齐全，核对相符", checks,
                view.materials().stream().map(m -> new MaterialCheck(m.materialId(), MaterialVerdict.MATCHED))
                        .toList(),
                view.categories().stream().map(c -> new CategoryConclusion(c.categoryCode(),
                        CategoryDecision.REGISTER, c.declaredProductIds())).toList(),
                view.brands().stream().map(b -> new BrandLink(b.brandId(), true)).toList(),
                view.application().affiliates(), validTo);
    }

    ApplicationDetail firstReview(long applicationId, long operatorId, FirstReviewCommand command) {
        return call(operator(operatorId), () -> reviews.firstReview(applicationId, command));
    }

    /** 运营 501 初审通过，有效期一年。 */
    ApplicationDetail firstPass(long applicationId) {
        return firstReview(applicationId, FIRST_REVIEWER, passCommand(applicationId, today().plusYears(1)));
    }

    ApplicationDetail secondReview(long applicationId, long operatorId, ReviewResult result, String basis) {
        return call(operator(operatorId), () -> reviews.secondReview(applicationId, result, basis));
    }

    /** 运营 502 复核通过。 */
    ApplicationDetail secondPass(long applicationId) {
        return secondReview(applicationId, SECOND_REVIEWER, ReviewResult.PASS, "复核无误");
    }

    /** 一家新企业走完申请、初审、复核，拿到资格。返回企业标识。 */
    long approved(String... codes) {
        long enterpriseId = newCertified();
        long applicationId = submit(enterpriseId, codes).application().application().applicationId();
        firstPass(applicationId);
        secondPass(applicationId);
        return enterpriseId;
    }

    MillQualification qualification(long enterpriseId) {
        return qualifications.findByEnterprise(enterpriseId).orElseThrow();
    }

    QualificationApplication application(long applicationId) {
        return applicationStore.find(applicationId).orElseThrow();
    }

    QualificationItDb db() {
        return db;
    }
}
