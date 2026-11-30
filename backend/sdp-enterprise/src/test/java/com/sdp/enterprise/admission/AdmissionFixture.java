package com.sdp.enterprise.admission;

import static com.sdp.enterprise.EnterpriseTestKit.as;
import static com.sdp.enterprise.EnterpriseTestKit.downstreamAdmin;
import static com.sdp.enterprise.EnterpriseTestKit.operator;

import com.sdp.enterprise.EnterpriseProfileService;
import com.sdp.enterprise.EnterpriseTestKit.CapturingAudit;
import com.sdp.enterprise.EnterpriseTestKit.FakeCertification;
import com.sdp.enterprise.EnterpriseTestKit.TestClock;
import com.sdp.enterprise.EnterpriseTestKit.TestIds;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.admission.persistence.biz.JdbcAdmissionStore;
import com.sdp.enterprise.admission.persistence.biz.JdbcAgreementStore;
import com.sdp.enterprise.admission.persistence.biz.JdbcOnboardingStore;
import com.sdp.enterprise.persistence.biz.JdbcBuyerStore;
import com.sdp.enterprise.persistence.biz.JdbcEnterpriseStore;
import com.sdp.enterprise.persistence.biz.JdbcSectorStatusEventStore;
import com.sdp.enterprise.persistence.biz.JdbcSectorStatusStore;
import com.sdp.enterprise.status.SectorStatusEventDispatcher;
import com.sdp.enterprise.status.SectorStatusService;
import com.sdp.ports.certification.EnterpriseCertificationPort;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.notify.InMemoryNotificationPublisher;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 准入的集成测试共用的一套装配：真的存取对象（连 it_adm_ 临时表），内存里的留痕、通知、企业认证端口，
 * 能拨动的时钟，能改受理范围的大类清单。企业标识都在 K 线专用的 9550000 到 9559999 里。
 */
final class AdmissionFixture {

    static final Instant START = Instant.parse("2026-11-30T02:00:00Z");
    static final String VERSION_1 = "V1.0";

    static final String STEEL = "CONSTRUCTION_STEEL";
    static final String STEEL_2 = "MEDIUM_PLATE";
    static final String NS_ACCEPTED = "AUX_MATERIAL";
    static final String NS_REFUSED = "NS_CEMENT";
    static final String NS_REFUSED_2 = "NS_CABLE";

    private static final AtomicLong NEXT_ENTERPRISE = new AtomicLong(9_550_100L);

    final TestClock clock = new TestClock(START);
    final FakeCertification certification = new FakeCertification();
    final InMemoryAuditLogger audit = new InMemoryAuditLogger();
    final CapturingAudit captured = new CapturingAudit(audit);
    final InMemoryNotificationPublisher notifications = new InMemoryNotificationPublisher();
    final MutableCategories categories = new MutableCategories();
    final AtomicReference<Optional<EnterpriseCertificationPort>> port = new AtomicReference<>();
    final AtomicReference<AdmissionSourceLookup> sources = new AtomicReference<>(enterpriseId -> Optional.empty());

    final JdbcAdmissionStore admissions;
    final JdbcAgreementStore agreementStore;
    final JdbcOnboardingStore steps;
    final JdbcSectorStatusStore statuses;
    final EnterpriseProfileService profiles;
    final SectorStatusService sectorStatus;
    final OnboardingProgressService onboarding;
    final AgreementService agreements;
    final AdmissionApplicationService applications;
    final AdmissionReviewService reviews;

    private final AdmissionItDb db;
    private final TestIds ids = new TestIds();

    AdmissionFixture(AdmissionItDb db) {
        this.db = db;
        port.set(Optional.of(certification));
        admissions = new JdbcAdmissionStore(db.app(), db.tables());
        agreementStore = new JdbcAgreementStore(db.app(), db.tables());
        steps = new JdbcOnboardingStore(db.app(), db.tables());
        statuses = new JdbcSectorStatusStore(db.app(), db.enterpriseTables());
        JdbcSectorStatusEventStore events = new JdbcSectorStatusEventStore(db.app(), db.enterpriseTables());
        SectorStatusEventDispatcher dispatcher = new SectorStatusEventDispatcher(events, List::of,
                db.appTransaction(), Duration.ofSeconds(60));
        profiles = new EnterpriseProfileService(new JdbcEnterpriseStore(db.app(), db.enterpriseTables()),
                new JdbcBuyerStore(db.app(), db.enterpriseTables()), ids, captured, db.appTransaction(), port::get,
                clock);
        sectorStatus = new SectorStatusService(statuses, events, dispatcher, profiles, ids, captured,
                db.appTransaction(), clock, Duration.ofDays(7));
        onboarding = new OnboardingProgressService(steps, admissions, db.appTransaction(), clock);
        agreements = new AgreementService(agreementStore, onboarding, ids, captured, db.appTransaction(), clock);
        applications = new AdmissionApplicationService(admissions, categories, onboarding,
                new AdmissionNotifier(notifications), enterpriseId -> sources.get().sourceOf(enterpriseId),
                port::get, ids, captured, db.appTransaction(), clock);
        reviews = reviews(AdmissionPolicy.DEFAULT);
    }

    /** 用另一种“已纳入的企业类型”的口径建审核服务。 */
    AdmissionReviewService reviews(AdmissionPolicy policy) {
        return new AdmissionReviewService(admissions, categories, agreements, onboarding,
                new AdmissionNotifier(notifications), sectorStatus, port::get, policy, captured, db.appTransaction(),
                clock);
    }

    LocalDateTime now() {
        return EnterpriseTime.now(clock);
    }

    /** 登记《数据授权协议》的一个版本。 */
    void publishAgreement(String version, LocalDateTime effectiveAt) {
        agreementStore.insertVersion(new AgreementVersion(AgreementType.DATA_AUTHORIZATION, version, "数据授权协议",
                null, null, effectiveAt), now());
    }

    /** 一家新的、企业认证已通过的企业。 */
    long newCertified() {
        long enterpriseId = NEXT_ENTERPRISE.incrementAndGet();
        certification.certified(enterpriseId);
        return enterpriseId;
    }

    /** 企业管理员提交申请：贸易企业，第一个大类是主营。 */
    AdmissionView submit(long enterpriseId, String... codes) {
        return submit(enterpriseId, BusinessForm.TRADER, codes);
    }

    AdmissionView submit(long enterpriseId, BusinessForm form, String... codes) {
        AtomicReference<AdmissionView> view = new AtomicReference<>();
        as(downstreamAdmin(enterpriseId), () -> view.set(applications.submit(submission(form, codes))));
        return view.get();
    }

    static AdmissionSubmission submission(BusinessForm form, String... codes) {
        List<DeclaredCategory> declared = new ArrayList<>();
        for (String code : codes) {
            declared.add(new DeclaredCategory(code, declared.isEmpty()));
        }
        return new AdmissionSubmission(declared, form, null, null, null);
    }

    /** 企业管理员确认现行的《数据授权协议》。 */
    void confirmAgreement(long enterpriseId) {
        as(downstreamAdmin(enterpriseId), () -> agreements.confirm(AgreementType.DATA_AUTHORIZATION, VERSION_1, true));
    }

    /** 运营（用户 501）下结论。 */
    AdmissionDetail review(long applicationId, AdmissionConclusion conclusion, SupplementItem... items) {
        AtomicReference<AdmissionDetail> detail = new AtomicReference<>();
        as(operator(501), () -> detail.set(reviews.review(applicationId, conclusion, List.of(items), null)));
        return detail.get();
    }

    AdmissionApplication application(long applicationId) {
        return admissions.find(applicationId).orElseThrow();
    }

    OnboardingStepState step(long enterpriseId, OnboardingStep step) {
        return onboarding.of(enterpriseId).steps().stream().filter(state -> state.step() == step).findFirst()
                .orElseThrow();
    }

    /** 能改受理范围的大类清单，开始时和原型那份一样。 */
    static final class MutableCategories implements AcceptedCategoryLookup {

        private final Map<String, CategoryAcceptance> byCode = new ConcurrentHashMap<>();
        private final List<String> order = new ArrayList<>();

        MutableCategories() {
            for (CategoryAcceptance category : InMemoryAcceptedCategoryLookup.prototypeCatalog().declarable()) {
                byCode.put(category.categoryCode(), category);
                order.add(category.categoryCode());
            }
        }

        /** 把一个大类纳入受理范围。 */
        void accept(String code) {
            byCode.computeIfPresent(code, (key, old) -> new CategoryAcceptance(key, old.name(), true, true, true,
                    old.steel()));
        }

        /** 把一个大类停用。 */
        void disable(String code) {
            byCode.computeIfPresent(code, (key, old) -> new CategoryAcceptance(key, old.name(), true, false, false,
                    old.steel()));
        }

        @Override
        public Map<String, CategoryAcceptance> lookup(Collection<String> categoryCodes) {
            Map<String, CategoryAcceptance> found = new LinkedHashMap<>();
            for (String code : categoryCodes) {
                CategoryAcceptance category = byCode.get(code);
                found.put(code, category == null ? CategoryAcceptance.unknown(code) : category);
            }
            return found;
        }

        @Override
        public List<CategoryAcceptance> declarable() {
            return order.stream().map(byCode::get).filter(CategoryAcceptance::declarable).toList();
        }
    }
}
