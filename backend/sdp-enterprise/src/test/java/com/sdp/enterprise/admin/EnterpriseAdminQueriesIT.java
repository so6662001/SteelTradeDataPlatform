package com.sdp.enterprise.admin;

import static com.sdp.enterprise.EnterpriseTestKit.as;
import static com.sdp.enterprise.EnterpriseTestKit.assertError;
import static com.sdp.enterprise.EnterpriseTestKit.downstreamAdmin;
import static com.sdp.enterprise.EnterpriseTestKit.operator;
import static com.sdp.enterprise.EnterpriseTestKit.platform;
import static com.sdp.enterprise.EnterpriseTestKit.upstreamAdmin;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.auth.Role;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.paging.KeysetPage;
import com.sdp.enterprise.DownstreamEnterpriseFilter;
import com.sdp.enterprise.EnterpriseErrorCode;
import com.sdp.enterprise.EnterpriseItDb;
import com.sdp.enterprise.EnterpriseProfileService;
import com.sdp.enterprise.EnterpriseQueries;
import com.sdp.enterprise.EnterpriseSource;
import com.sdp.enterprise.EnterpriseTestKit.FakeCertification;
import com.sdp.enterprise.EnterpriseTestKit.TestClock;
import com.sdp.enterprise.EnterpriseTestKit.TestIds;
import com.sdp.enterprise.admin.EnterpriseAdminQueries.BuyerDetail;
import com.sdp.enterprise.admin.EnterpriseAdminQueries.BuyerItem;
import com.sdp.enterprise.admin.EnterpriseAdminQueries.EnterpriseDetail;
import com.sdp.enterprise.admin.EnterpriseAdminQueries.EnterpriseItem;
import com.sdp.enterprise.buyer.AffiliationBasis;
import com.sdp.enterprise.buyer.BuyerMember;
import com.sdp.enterprise.buyer.BuyerQueries;
import com.sdp.enterprise.buyer.BuyerService;
import com.sdp.enterprise.buyer.BuyerType;
import com.sdp.enterprise.buyer.MemberRole;
import com.sdp.enterprise.buyer.MemberStatus;
import com.sdp.enterprise.persistence.biz.JdbcBuyerStore;
import com.sdp.enterprise.persistence.biz.JdbcEnterpriseStore;
import com.sdp.enterprise.persistence.biz.JdbcSectorStatusEventStore;
import com.sdp.enterprise.persistence.biz.JdbcSectorStatusStore;
import com.sdp.enterprise.status.SectorStatus;
import com.sdp.enterprise.status.SectorStatusEventDispatcher;
import com.sdp.enterprise.status.SectorStatusService;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 运营后台的查询入口在真的 TiDB 上：权限（只有平台运营和超级管理员能看）、看详情留痕填被操作企业、
 * 列表里的“关联集团”、购买主体下的企业数。
 */
@SdpIntegrationTest
class EnterpriseAdminQueriesIT {

    private static final AtomicLong NEXT_ENTERPRISE = new AtomicLong(9_533_000L);
    private static final CurrentUser OPERATOR = operator(501);
    private static EnterpriseItDb db;

    private final TestClock clock = new TestClock(Instant.parse("2026-11-29T02:00:00Z"));
    private final FakeCertification certification = new FakeCertification();
    private final InMemoryAuditLogger audit = new InMemoryAuditLogger();
    private EnterpriseProfileService profiles;
    private SectorStatusService statusService;
    private BuyerService buyerService;
    private JdbcBuyerStore buyerStore;
    private EnterpriseAdminQueries queries;

    @BeforeAll
    static void createTables() {
        db = EnterpriseItDb.create("it_ent_adm_");
    }

    @AfterAll
    static void dropTables() {
        db.close();
    }

    @BeforeEach
    void setUp() {
        db.truncate();
        TestIds ids = new TestIds();
        JdbcEnterpriseStore enterprises = new JdbcEnterpriseStore(db.app(), db.tables());
        JdbcSectorStatusStore statuses = new JdbcSectorStatusStore(db.app(), db.tables());
        JdbcSectorStatusEventStore events = new JdbcSectorStatusEventStore(db.app(), db.tables());
        buyerStore = new JdbcBuyerStore(db.app(), db.tables());
        profiles = new EnterpriseProfileService(enterprises, buyerStore, ids, audit, db.appTransaction(),
                () -> Optional.of(certification), clock);
        statusService = new SectorStatusService(statuses, events,
                new SectorStatusEventDispatcher(events, List::of, db.appTransaction(), Duration.ofSeconds(60)),
                profiles, ids, audit, db.appTransaction(), clock, Duration.ofDays(7));
        buyerService = new BuyerService(buyerStore, enterprises, ids, audit, db.appTransaction(), clock);
        queries = new EnterpriseAdminQueries(new EnterpriseQueries(enterprises, statuses),
                new BuyerQueries(buyerStore), enterprises, audit);
    }

    private long downstream(EnterpriseSource source) {
        long enterpriseId = NEXT_ENTERPRISE.incrementAndGet();
        certification.certified(enterpriseId);
        as(OPERATOR, () -> statusService.admit(enterpriseId, source));
        return enterpriseId;
    }

    private long upstream() {
        long enterpriseId = NEXT_ENTERPRISE.incrementAndGet();
        certification.certified(enterpriseId);
        as(OPERATOR, () -> profiles.grantUpstreamIdentity(enterpriseId, null));
        return enterpriseId;
    }

    private long buyerIdOf(long enterpriseId) {
        return buyerStore.findBuyerByPrincipal(enterpriseId).orElseThrow().buyerId();
    }

    private BuyerMember register(long buyerId, long enterpriseId) {
        return call(OPERATOR, () -> buyerService.registerAffiliate(buyerId, enterpriseId,
                MemberRole.AFFILIATED_TRADER, AffiliationBasis.EQUITY, null));
    }

    private static <T> T call(CurrentUser user, Supplier<T> work) {
        Object[] result = new Object[1];
        as(user, () -> result[0] = work.get());
        @SuppressWarnings("unchecked")
        T value = (T) result[0];
        return value;
    }

    @Test
    void 下游企业列表_新入驻的在前_带板块状态和关联集团_只有上游身份的不在里面() {
        long first = downstream(EnterpriseSource.MILL_REFERRAL);
        long second = downstream(EnterpriseSource.AGENT_REFERRAL);
        long mill = upstream();
        long groupBuyer = buyerIdOf(mill);
        BuyerMember pending = register(groupBuyer, second);
        audit.clear();

        KeysetPage<EnterpriseItem> page = call(OPERATOR,
                () -> queries.pageEnterprises(DownstreamEnterpriseFilter.NONE, null, 20));

        assertThat(page.items()).extracting(item -> item.enterprise().enterpriseId()).containsExactly(second, first);
        assertThat(page.hasMore()).isFalse();
        EnterpriseItem item = page.items().get(0);
        assertThat(item.enterprise().status().status()).isEqualTo(SectorStatus.ONBOARDING);
        assertThat(item.enterprise().profile().source()).isEqualTo(EnterpriseSource.AGENT_REFERRAL);
        assertThat(item.group()).as("待复核的归并不算关联集团").isNull();
        assertThat(audit.rows()).as("列表不逐次留痕").isEmpty();

        as(operator(502), () -> buyerService.confirmAffiliate(pending.memberId()));
        KeysetPage<EnterpriseItem> after = call(OPERATOR,
                () -> queries.pageEnterprises(DownstreamEnterpriseFilter.NONE, null, 20));
        assertThat(after.items().get(0).group().buyerId()).isEqualTo(groupBuyer);
        assertThat(after.items().get(1).group()).isNull();

        KeysetPage<EnterpriseItem> onePage = call(OPERATOR,
                () -> queries.pageEnterprises(DownstreamEnterpriseFilter.NONE, null, 1));
        assertThat(onePage.items()).hasSize(1);
        KeysetPage<EnterpriseItem> next = call(OPERATOR,
                () -> queries.pageEnterprises(DownstreamEnterpriseFilter.NONE, onePage.nextCursor(), 1));
        assertThat(next.items()).extracting(i -> i.enterprise().enterpriseId()).containsExactly(first);
    }

    @Test
    void 下游企业详情_留一条查询审计_被操作企业填这家企业_带出没结束的归并关系() {
        long enterpriseId = downstream(EnterpriseSource.SELF_REGISTERED);
        long mill = upstream();
        BuyerMember pending = register(buyerIdOf(mill), enterpriseId);
        audit.clear();

        EnterpriseDetail detail = call(OPERATOR, () -> queries.enterpriseDetail(enterpriseId));

        assertThat(detail.enterprise().profile().name()).isEqualTo("测试企业" + enterpriseId);
        assertThat(detail.enterprise().status().status()).isEqualTo(SectorStatus.ONBOARDING);
        assertThat(detail.affiliation().memberId()).isEqualTo(pending.memberId());
        assertThat(detail.affiliation().status()).isEqualTo(MemberStatus.PENDING_REVIEW);
        assertThat(detail.group().buyerId()).isEqualTo(buyerIdOf(mill));
        assertThat(audit.of(AuditAction.DATA_QUERY)).singleElement().satisfies(row -> {
            assertThat(row.event().targetEnterpriseId()).isEqualTo(enterpriseId);
            assertThat(row.event().objectType()).isEqualTo(EnterpriseAdminQueries.OBJECT_ENTERPRISE);
            assertThat(row.event().objectId()).isEqualTo(String.valueOf(enterpriseId));
            assertThat(row.actor().userId()).isEqualTo(501L);
        });
        assertThat(audit.text()).as("留痕里不带企业名称和统一社会信用代码").doesNotContain("测试企业")
                .doesNotContain(detail.enterprise().profile().creditCode());
    }

    @Test
    void 下游企业详情_不是下游企业的查不到_也不留痕() {
        long mill = upstream();
        audit.clear();

        as(OPERATOR, () -> {
            assertError(() -> queries.enterpriseDetail(mill), EnterpriseErrorCode.ENTERPRISE_NOT_FOUND);
            assertError(() -> queries.enterpriseDetail(9_533_999L), EnterpriseErrorCode.ENTERPRISE_NOT_FOUND);
        });
        assertThat(audit.rows()).isEmpty();
    }

    @Test
    void 购买主体列表和详情_企业数含本部和已生效的关联企业_详情留痕填本部企业() {
        long group = upstream();
        long single = upstream();
        long trader = downstream(EnterpriseSource.MILL_REFERRAL);
        long waiting = downstream(EnterpriseSource.MILL_REFERRAL);
        long groupBuyer = buyerIdOf(group);
        BuyerMember active = register(groupBuyer, trader);
        as(operator(502), () -> buyerService.confirmAffiliate(active.memberId()));
        register(groupBuyer, waiting);
        audit.clear();

        KeysetPage<BuyerItem> page = call(OPERATOR, () -> queries.pageBuyers(null, 20));

        assertThat(page.items()).extracting(item -> item.buyer().principalEnterpriseId())
                .containsExactly(single, group);
        assertThat(page.items()).extracting(BuyerItem::enterpriseCount).containsExactly(1, 2);
        assertThat(page.items().get(1).buyer().type()).isEqualTo(BuyerType.GROUP);
        assertThat(audit.rows()).isEmpty();

        BuyerDetail detail = call(OPERATOR, () -> queries.buyerDetail(groupBuyer));

        assertThat(detail.principal().enterpriseId()).isEqualTo(group);
        assertThat(detail.members()).extracting(view -> view.member().enterpriseId()).containsExactly(trader, waiting);
        assertThat(detail.members()).extracting(view -> view.member().status())
                .containsExactly(MemberStatus.ACTIVE, MemberStatus.PENDING_REVIEW);
        assertThat(detail.members()).extracting(view -> view.profile().name())
                .containsExactly("测试企业" + trader, "测试企业" + waiting);
        assertThat(audit.of(AuditAction.DATA_QUERY)).singleElement().satisfies(row -> {
            assertThat(row.event().targetEnterpriseId()).isEqualTo(group);
            assertThat(row.event().objectType()).isEqualTo(EnterpriseAdminQueries.OBJECT_BUYER);
        });

        as(OPERATOR, () -> assertError(() -> queries.buyerDetail(1L), EnterpriseErrorCode.BUYER_NOT_FOUND));
    }

    @Test
    void 只有平台运营和超级管理员能看_别的平台角色_上游_下游_没登录的都拿不到_也不留痕() {
        long enterpriseId = downstream(EnterpriseSource.MILL_REFERRAL);
        long mill = upstream();
        long buyerId = buyerIdOf(mill);
        audit.clear();

        List<CurrentUser> refused = List.of(platform(601, Role.OP_MASTER), platform(602, Role.OP_QUALITY),
                platform(603, Role.OP_FINANCE), platform(604, Role.OP_AUDITOR), upstreamAdmin(mill),
                downstreamAdmin(enterpriseId));
        for (CurrentUser user : refused) {
            as(user, () -> {
                assertError(() -> queries.pageEnterprises(DownstreamEnterpriseFilter.NONE, null, 20),
                        CommonErrorCode.FORBIDDEN);
                assertError(() -> queries.enterpriseDetail(enterpriseId), CommonErrorCode.FORBIDDEN);
                assertError(() -> queries.pageBuyers(null, 20), CommonErrorCode.FORBIDDEN);
                assertError(() -> queries.buyerDetail(buyerId), CommonErrorCode.FORBIDDEN);
            });
        }
        assertError(() -> queries.pageEnterprises(DownstreamEnterpriseFilter.NONE, null, 20),
                CommonErrorCode.UNAUTHENTICATED);
        assertError(() -> queries.enterpriseDetail(enterpriseId), CommonErrorCode.UNAUTHENTICATED);
        assertError(() -> queries.pageBuyers(null, 20), CommonErrorCode.UNAUTHENTICATED);
        assertError(() -> queries.buyerDetail(buyerId), CommonErrorCode.UNAUTHENTICATED);
        assertThat(audit.rows()).isEmpty();

        EnterpriseDetail detail = call(platform(605, Role.OP_SUPER), () -> queries.enterpriseDetail(enterpriseId));
        assertThat(detail.enterprise().enterpriseId()).isEqualTo(enterpriseId);
    }
}
