package com.sdp.enterprise;

import static com.sdp.enterprise.EnterpriseTestKit.as;
import static com.sdp.enterprise.EnterpriseTestKit.assertError;
import static com.sdp.enterprise.EnterpriseTestKit.downstreamAdmin;
import static com.sdp.enterprise.EnterpriseTestKit.operator;
import static com.sdp.enterprise.EnterpriseTestKit.platform;
import static com.sdp.enterprise.EnterpriseTestKit.upstreamAdmin;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditActors;
import com.sdp.common.auth.Role;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.enterprise.EnterpriseTestKit.CapturingAudit;
import com.sdp.enterprise.EnterpriseTestKit.FakeCertification;
import com.sdp.enterprise.EnterpriseTestKit.TestClock;
import com.sdp.enterprise.EnterpriseTestKit.TestIds;
import com.sdp.enterprise.buyer.Buyer;
import com.sdp.enterprise.buyer.BuyerStatus;
import com.sdp.enterprise.buyer.BuyerType;
import com.sdp.enterprise.persistence.biz.JdbcBuyerStore;
import com.sdp.enterprise.persistence.biz.JdbcEnterpriseStore;
import com.sdp.ports.PortErrorCode;
import com.sdp.ports.certification.CertificationStatus;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

/**
 * 企业档案在真的 TiDB 上：建档、身份类型、企业类型、和企业认证的同步，以及企业标识、信用代码的唯一约束。
 */
@SdpIntegrationTest
class EnterpriseProfileServiceIT {

    private static final AtomicLong NEXT_ENTERPRISE = new AtomicLong(9_531_000L);
    private static EnterpriseItDb db;

    private final TestClock clock = new TestClock(Instant.parse("2026-11-29T02:00:00Z"));
    private final FakeCertification certification = new FakeCertification();
    private final InMemoryAuditLogger audit = new InMemoryAuditLogger();
    private final CapturingAudit captured = new CapturingAudit(audit);
    private JdbcEnterpriseStore enterprises;
    private JdbcBuyerStore buyers;
    private EnterpriseProfileService service;

    @BeforeAll
    static void createTables() {
        db = EnterpriseItDb.create("it_ent_prof_");
    }

    @AfterAll
    static void dropTables() {
        db.close();
    }

    @BeforeEach
    void setUp() {
        enterprises = new JdbcEnterpriseStore(db.app(), db.tables());
        buyers = new JdbcBuyerStore(db.app(), db.tables());
        service = new EnterpriseProfileService(enterprises, buyers, new TestIds(), captured, db.appTransaction(),
                () -> Optional.of(certification), clock);
    }

    @Test
    void 取得上游身份_建档并建一个以它为本部的购买主体_再调用一次没有变化() {
        long enterpriseId = newCertified();

        as(operator(501), () -> service.grantUpstreamIdentity(enterpriseId, EnterpriseSource.PLATFORM_INVITE));

        EnterpriseProfile profile = service.require(enterpriseId);
        assertThat(profile.identities()).containsExactly(IdentityType.UPSTREAM);
        assertThat(profile.enterpriseType()).isEqualTo(EnterpriseType.UNDETERMINED);
        assertThat(profile.profileVersion()).isEqualTo(1);
        Buyer buyer = buyers.findBuyerByPrincipal(enterpriseId).orElseThrow();
        assertThat(buyer.type()).isEqualTo(BuyerType.SINGLE);
        assertThat(buyer.status()).isEqualTo(BuyerStatus.ACTIVE);
        assertThat(buyer.name()).isEqualTo(profile.name());
        assertThat(buyer.mergedIntoBuyerId()).isNull();

        as(operator(501), () -> service.grantUpstreamIdentity(enterpriseId, EnterpriseSource.SELF_REGISTERED));

        assertThat(service.require(enterpriseId)).isEqualTo(profile);
        assertThat(buyers.findBuyerByPrincipal(enterpriseId).orElseThrow()).isEqualTo(buyer);
        assertThat(audit.of(AuditAction.ENTERPRISE_PROFILE_CHANGE)).hasSize(4)
                .allSatisfy(row -> assertThat(row.event().targetEnterpriseId()).isEqualTo(enterpriseId));
        assertThat(audit.text()).doesNotContain("测试企业").doesNotContain(EnterpriseTestKit.creditCode(enterpriseId));
    }

    @Test
    void 系统任务也可以给企业上游身份_没有操作主体不行() {
        long enterpriseId = newCertified();

        assertError(() -> service.grantUpstreamIdentity(enterpriseId, null), CommonErrorCode.UNAUTHENTICATED);
        assertThat(service.find(enterpriseId)).isEmpty();

        AuditActors.runAs(AuditActor.system("it-enterprise"), () -> service.grantUpstreamIdentity(enterpriseId, null));
        assertThat(service.require(enterpriseId).upstream()).isTrue();
        assertThat(service.require(enterpriseId).source()).isNull();
    }

    @Test
    void 企业认证没通过或者端口没接_不建档() {
        long inReview = NEXT_ENTERPRISE.incrementAndGet();
        certification.put(inReview, "审核中的企业", EnterpriseTestKit.creditCode(inReview),
                CertificationStatus.IN_REVIEW);
        long certified = newCertified();
        EnterpriseProfileService noPort = new EnterpriseProfileService(enterprises, buyers, new TestIds(), audit,
                db.appTransaction(), Optional::empty, clock);

        as(operator(501), () -> {
            assertError(() -> service.grantUpstreamIdentity(inReview, null), PortErrorCode.ENTERPRISE_NOT_CERTIFIED);
            assertError(() -> noPort.grantUpstreamIdentity(certified, null),
                    EnterpriseErrorCode.CERTIFICATION_NOT_CONNECTED);
        });

        assertThat(service.find(inReview)).isEmpty();
        assertThat(service.find(certified)).isEmpty();
        assertThat(buyers.findBuyerByPrincipal(inReview)).isEmpty();
    }

    @Test
    void 统一社会信用代码不能登记在两家企业名下() {
        long first = newCertified();
        long second = NEXT_ENTERPRISE.incrementAndGet();
        certification.put(second, "信用代码相同的另一家", EnterpriseTestKit.creditCode(first),
                CertificationStatus.CERTIFIED);
        as(operator(501), () -> service.grantUpstreamIdentity(first, null));

        as(operator(501), () -> assertError(() -> service.grantUpstreamIdentity(second, null),
                EnterpriseErrorCode.CREDIT_CODE_OCCUPIED));

        assertThat(service.find(second)).isEmpty();
        assertThat(buyers.findBuyerByPrincipal(second)).as("建档没成，购买主体也不留").isEmpty();
        assertThat(service.findByCreditCode(EnterpriseTestKit.creditCode(first)).orElseThrow().enterpriseId())
                .isEqualTo(first);
    }

    @Test
    void 企业标识和信用代码在库里各有唯一约束() {
        long enterpriseId = newCertified();
        as(operator(501), () -> service.grantUpstreamIdentity(enterpriseId, null));
        EnterpriseProfile existing = service.require(enterpriseId);

        EnterpriseProfile sameId = new EnterpriseProfile(enterpriseId, "同一个企业标识", "91T000000000000XYZ", true,
                false, EnterpriseType.UNDETERMINED, null, existing.joinedAt(), existing.certifiedAt(),
                existing.certSyncedAt(), 1);
        EnterpriseProfile sameCode = new EnterpriseProfile(NEXT_ENTERPRISE.incrementAndGet(), "同一个信用代码",
                existing.creditCode(), true, false, EnterpriseType.UNDETERMINED, null, existing.joinedAt(),
                existing.certifiedAt(), existing.certSyncedAt(), 1);

        assertThatThrownBy(() -> enterprises.insert(sameId, existing.joinedAt()))
                .isInstanceOf(DuplicateKeyException.class);
        assertThatThrownBy(() -> enterprises.insert(sameCode, existing.joinedAt()))
                .isInstanceOf(DuplicateKeyException.class);
        Buyer buyer = buyers.findBuyerByPrincipal(enterpriseId).orElseThrow();
        assertThatThrownBy(() -> buyers.insertBuyer(new Buyer(buyer.buyerId() + 1, BuyerType.SINGLE, "第二个购买主体",
                enterpriseId, BuyerStatus.ACTIVE, null, 1), existing.joinedAt()))
                .as("一家企业只能是一个购买主体的本部").isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void 十个请求同时给同一家企业上游身份_只有一份档案一个购买主体() throws Exception {
        long enterpriseId = newCertified();
        int threads = 10;
        CyclicBarrier barrier = new CyclicBarrier(threads);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Integer> codes = new ArrayList<>();
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                long userId = 700 + i;
                Callable<Integer> call = () -> {
                    barrier.await();
                    int[] code = {0};
                    as(operator(userId), () -> {
                        try {
                            service.grantUpstreamIdentity(enterpriseId, null);
                        } catch (BizException e) {
                            code[0] = e.errorCode().code();
                        }
                    });
                    return code[0];
                };
                results.add(pool.submit(call));
            }
            for (Future<Integer> result : results) {
                codes.add(result.get());
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(codes).contains(0);
        assertThat(codes).allMatch(code -> code == 0 || code == EnterpriseErrorCode.ENTERPRISE_PROFILE_CONFLICT.code());
        assertThat(db.admin().queryForObject("SELECT COUNT(*) FROM " + db.tables().enterprise()
                + " WHERE enterprise_id = ?", Long.class, enterpriseId)).isEqualTo(1);
        assertThat(db.admin().queryForObject("SELECT COUNT(*) FROM " + db.tables().buyer()
                + " WHERE principal_enterprise_id = ?", Long.class, enterpriseId)).isEqualTo(1);
        assertThat(service.require(enterpriseId).profileVersion()).isEqualTo(1);
    }

    @Test
    void 认定企业类型_要有企业管理的操作权限_留痕记前后值() {
        long enterpriseId = newCertified();
        as(operator(501), () -> service.grantUpstreamIdentity(enterpriseId, null));
        audit.clear();

        for (Role role : List.of(Role.OP_MASTER, Role.OP_QUALITY, Role.OP_FINANCE, Role.OP_AUDITOR)) {
            as(platform(502, role), () -> assertError(
                    () -> service.setEnterpriseType(enterpriseId, EnterpriseType.MANUFACTURER),
                    CommonErrorCode.FORBIDDEN));
        }
        as(upstreamAdmin(enterpriseId), () -> assertError(
                () -> service.setEnterpriseType(enterpriseId, EnterpriseType.MANUFACTURER),
                CommonErrorCode.FORBIDDEN));
        as(downstreamAdmin(enterpriseId), () -> assertError(
                () -> service.setEnterpriseType(enterpriseId, EnterpriseType.MANUFACTURER),
                CommonErrorCode.FORBIDDEN));
        assertError(() -> service.setEnterpriseType(enterpriseId, EnterpriseType.MANUFACTURER),
                CommonErrorCode.UNAUTHENTICATED);
        assertThat(audit.rows()).isEmpty();

        as(operator(501), () -> service.setEnterpriseType(enterpriseId, EnterpriseType.MANUFACTURER));

        EnterpriseProfile profile = service.require(enterpriseId);
        assertThat(profile.enterpriseType()).isEqualTo(EnterpriseType.MANUFACTURER);
        assertThat(profile.profileVersion()).isEqualTo(2);
        assertThat(audit.of(AuditAction.ENTERPRISE_PROFILE_CHANGE)).last()
                .satisfies(row -> assertThat(row.event().targetEnterpriseId()).isEqualTo(enterpriseId));
        assertThat(captured.last().before()).containsEntry("企业类型", "UNDETERMINED");
        assertThat(captured.last().after()).containsEntry("企业类型", "MANUFACTURER");
        as(operator(501), () -> assertError(
                () -> service.setEnterpriseType(NEXT_ENTERPRISE.incrementAndGet(), EnterpriseType.TRADER),
                EnterpriseErrorCode.ENTERPRISE_NOT_FOUND));
    }

    @Test
    void 从企业认证同步名称和信用代码_购买主体的名称跟着变_留痕不带名称和代码() {
        long enterpriseId = newCertified();
        as(operator(501), () -> service.grantUpstreamIdentity(enterpriseId, null));
        audit.clear();
        clock.advance(Duration.ofHours(5));
        String newCode = "91T99" + EnterpriseTestKit.creditCode(enterpriseId).substring(5);
        certification.put(enterpriseId, "改名以后的测试企业", newCode, CertificationStatus.CERTIFIED);

        AuditActors.runAs(AuditActor.system("it-enterprise"), () -> service.refreshFromCertification(enterpriseId));

        EnterpriseProfile profile = service.require(enterpriseId);
        assertThat(profile.name()).isEqualTo("改名以后的测试企业");
        assertThat(profile.creditCode()).isEqualTo(newCode);
        assertThat(profile.certSyncedAt()).isEqualTo(EnterpriseTime.now(clock));
        assertThat(profile.upstream()).isTrue();
        assertThat(buyers.findBuyerByPrincipal(enterpriseId).orElseThrow().name()).isEqualTo("改名以后的测试企业");
        assertThat(audit.of(AuditAction.ENTERPRISE_PROFILE_CHANGE)).hasSize(2);
        assertThat(audit.text()).doesNotContain("改名以后").doesNotContain(newCode);
        assertThat(captured.last().after()).containsEntry("企业名称有变化", "是")
                .containsEntry("统一社会信用代码有变化", "是");
        assertThat(captured.last().after().toString()).doesNotContain("改名以后").doesNotContain(newCode);

        // 没有变化：只更新同步时间，不留痕
        audit.clear();
        clock.advance(Duration.ofHours(1));
        service.refreshFromCertification(enterpriseId);
        assertThat(service.require(enterpriseId).certSyncedAt()).isEqualTo(EnterpriseTime.now(clock));
        assertThat(audit.rows()).isEmpty();
    }

    @Test
    void 认证失效以后同步_档案不动_报认证没通过() {
        long enterpriseId = newCertified();
        as(operator(501), () -> service.grantUpstreamIdentity(enterpriseId, null));
        EnterpriseProfile before = service.require(enterpriseId);
        certification.put(enterpriseId, "认证失效的企业", EnterpriseTestKit.creditCode(enterpriseId),
                CertificationStatus.NOT_SUBMITTED);

        assertError(() -> service.refreshFromCertification(enterpriseId), PortErrorCode.ENTERPRISE_NOT_CERTIFIED);

        assertThat(service.require(enterpriseId)).isEqualTo(before);
    }

    @Test
    void 档案的文字形式不带企业名称和信用代码() {
        long enterpriseId = newCertified();
        as(operator(501), () -> service.grantUpstreamIdentity(enterpriseId, null));

        assertThat(service.require(enterpriseId).toString()).doesNotContain("测试企业")
                .doesNotContain(EnterpriseTestKit.creditCode(enterpriseId)).contains(String.valueOf(enterpriseId));
        assertThat(buyers.findBuyerByPrincipal(enterpriseId).orElseThrow().toString()).doesNotContain("测试企业");
    }

    @Test
    void 按一组企业标识取名称_没有档案的不在结果里_超过一批也取得全() {
        long first = newCertified();
        long second = newCertified();
        as(operator(501), () -> {
            service.grantUpstreamIdentity(first, null);
            service.grantUpstreamIdentity(second, null);
        });
        List<Long> asked = new ArrayList<>(List.of(first, second, first));
        for (long missing = 9_538_000L; missing < 9_538_000L + JdbcEnterpriseStore.MAX_IDS + 5; missing++) {
            asked.add(missing);
        }

        Map<Long, String> names = service.namesOf(asked);

        assertThat(names).containsOnlyKeys(first, second);
        assertThat(names.get(first)).isEqualTo(service.require(first).name()).isNotBlank();
        assertThat(names.get(second)).isEqualTo(service.require(second).name());
        assertThat(service.namesOf(List.of())).isEmpty();
    }

    private long newCertified() {
        long enterpriseId = NEXT_ENTERPRISE.incrementAndGet();
        certification.certified(enterpriseId);
        return enterpriseId;
    }
}
