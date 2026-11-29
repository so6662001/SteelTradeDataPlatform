package com.sdp.enterprise.buyer;

import static com.sdp.enterprise.EnterpriseTestKit.as;
import static com.sdp.enterprise.EnterpriseTestKit.assertError;
import static com.sdp.enterprise.EnterpriseTestKit.operator;
import static com.sdp.enterprise.EnterpriseTestKit.platform;
import static com.sdp.enterprise.EnterpriseTestKit.upstreamAdmin;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditActors;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.auth.Role;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.enterprise.EnterpriseErrorCode;
import com.sdp.enterprise.EnterpriseItDb;
import com.sdp.enterprise.EnterpriseProfileService;
import com.sdp.enterprise.EnterpriseTestKit.CapturingAudit;
import com.sdp.enterprise.EnterpriseTestKit.FakeCertification;
import com.sdp.enterprise.EnterpriseTestKit.TestClock;
import com.sdp.enterprise.EnterpriseTestKit.TestIds;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.IdentityType;
import com.sdp.enterprise.persistence.biz.JdbcBuyerStore;
import com.sdp.enterprise.persistence.biz.JdbcEnterpriseStore;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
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
 * 购买主体和集团归并在真的 TiDB 上：PRD 和原型写明的每条约束、归并对“家数”的影响、给后面任务留的查询入口。
 * 每个测试开始前清空临时表，所以“家数”可以直接对绝对值。
 */
@SdpIntegrationTest
class BuyerServiceIT {

    private static final AtomicLong NEXT_ENTERPRISE = new AtomicLong(9_532_000L);
    private static final long REGISTRANT = 501;
    private static final long REVIEWER = 502;
    private static EnterpriseItDb db;

    private final TestClock clock = new TestClock(Instant.parse("2026-11-29T02:00:00Z"));
    private final FakeCertification certification = new FakeCertification();
    private final InMemoryAuditLogger audit = new InMemoryAuditLogger();
    private final CapturingAudit captured = new CapturingAudit(audit);
    private JdbcBuyerStore store;
    private EnterpriseProfileService profiles;
    private BuyerService service;
    private BuyerQueries queries;

    @BeforeAll
    static void createTables() {
        db = EnterpriseItDb.create("it_ent_buy_");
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
        store = new JdbcBuyerStore(db.app(), db.tables());
        profiles = new EnterpriseProfileService(enterprises, store, ids, audit, db.appTransaction(),
                () -> Optional.of(certification), clock);
        service = new BuyerService(store, enterprises, ids, captured, db.appTransaction(), clock);
        queries = new BuyerQueries(store);
    }

    // ------------------------------------------------------------ 登记、复核、生效

    @Test
    void 登记以后是待复核_不算成员_不影响家数_另一个人复核通过才归并() {
        long group = upstream();
        long mill = upstream();
        long groupBuyer = buyerIdOf(group);
        long millBuyer = buyerIdOf(mill);
        assertThat(queries.countActiveBuyers()).isEqualTo(2);

        BuyerMember pending = register(groupBuyer, mill, MemberRole.AFFILIATED_MILL);

        assertThat(pending.status()).isEqualTo(MemberStatus.PENDING_REVIEW);
        assertThat(pending.registeredBy()).isEqualTo(REGISTRANT);
        assertThat(pending.registeredAt()).isEqualTo(now());
        assertThat(queries.affiliationOf(mill)).as("待复核的不算归并").isEmpty();
        assertThat(queries.buyerOf(mill).orElseThrow().buyerId()).isEqualTo(millBuyer);
        assertThat(queries.enterpriseIdsOf(groupBuyer)).containsExactly(group);
        assertThat(queries.membersOf(groupBuyer)).extracting(BuyerMember::status)
                .containsExactly(MemberStatus.PENDING_REVIEW);
        assertThat(queries.find(groupBuyer).orElseThrow().type()).isEqualTo(BuyerType.SINGLE);
        assertThat(queries.countActiveBuyers()).isEqualTo(2);

        as(operator(REGISTRANT), () -> assertError(() -> service.confirmAffiliate(pending.memberId()),
                EnterpriseErrorCode.AFFILIATION_REVIEW_BY_REGISTRANT));
        BuyerMember[] confirmed = new BuyerMember[1];
        as(operator(REVIEWER), () -> confirmed[0] = service.confirmAffiliate(pending.memberId()));

        assertThat(confirmed[0].status()).isEqualTo(MemberStatus.ACTIVE);
        assertThat(confirmed[0].reviewedBy()).isEqualTo(REVIEWER);
        assertThat(confirmed[0].reviewedAt()).isEqualTo(now());
        assertThat(queries.find(groupBuyer).orElseThrow().type()).isEqualTo(BuyerType.GROUP);
        Buyer merged = queries.find(millBuyer).orElseThrow();
        assertThat(merged.status()).isEqualTo(BuyerStatus.MERGED);
        assertThat(merged.mergedIntoBuyerId()).isEqualTo(groupBuyer);
        assertThat(queries.buyerOf(mill).orElseThrow().buyerId()).as("归并以后算在集团的购买主体下")
                .isEqualTo(groupBuyer);
        assertThat(queries.buyerOf(group).orElseThrow().buyerId()).isEqualTo(groupBuyer);
        assertThat(queries.affiliationOf(mill).orElseThrow().role()).isEqualTo(MemberRole.AFFILIATED_MILL);
        assertThat(queries.enterpriseIdsOf(groupBuyer)).containsExactly(group, mill);
        assertThat(queries.countActiveBuyers()).as("一个集团算一家").isEqualTo(1);
        assertThat(queries.countActiveMembers(List.of(groupBuyer, millBuyer))).containsEntry(groupBuyer, 1)
                .doesNotContainKey(millBuyer);
    }

    @Test
    void 关联贸易公司没有上游身份_归并以后可以查到它是哪个集团的关联企业() {
        long group = upstream();
        long trader = downstreamOnly();
        long groupBuyer = buyerIdOf(group);
        assertThat(queries.buyerOf(trader)).as("没有上游身份、没有被归并的企业没有购买主体").isEmpty();

        activate(groupBuyer, trader, MemberRole.AFFILIATED_TRADER);

        assertThat(queries.affiliationOf(trader).orElseThrow().buyerId()).isEqualTo(groupBuyer);
        assertThat(queries.affiliationsOf(List.of(trader, group))).extracting(BuyerMember::enterpriseId)
                .containsExactly(trader);
        assertThat(queries.buyerOf(trader).orElseThrow().buyerId()).isEqualTo(groupBuyer);
        assertThat(queries.countActiveBuyers()).isEqualTo(1);
    }

    @Test
    void 关联贸易公司后来取得上游身份_它的购买主体一建出来就是已归并_不多算一家() {
        long group = upstream();
        long trader = downstreamOnly();
        long groupBuyer = buyerIdOf(group);
        BuyerMember member = activate(groupBuyer, trader, MemberRole.AFFILIATED_TRADER);

        as(operator(REGISTRANT), () -> profiles.grantUpstreamIdentity(trader, null));

        Buyer own = store.findBuyerByPrincipal(trader).orElseThrow();
        assertThat(own.status()).isEqualTo(BuyerStatus.MERGED);
        assertThat(own.mergedIntoBuyerId()).isEqualTo(groupBuyer);
        assertThat(queries.buyerOf(trader).orElseThrow().buyerId()).isEqualTo(groupBuyer);
        assertThat(queries.countActiveBuyers()).isEqualTo(1);

        as(operator(REGISTRANT), () -> service.removeAffiliate(member.memberId(), "股权已转让"));
        assertThat(store.findBuyerByPrincipal(trader).orElseThrow().status()).isEqualTo(BuyerStatus.ACTIVE);
        assertThat(queries.countActiveBuyers()).isEqualTo(2);
    }

    // ------------------------------------------------------------ 约束

    @Test
    void 一家企业同一时间只能归并在一个购买主体下_待复核的也占着() {
        long first = upstream();
        long second = upstream();
        long trader = downstreamOnly();
        BuyerMember pending = register(buyerIdOf(first), trader, MemberRole.AFFILIATED_TRADER);

        as(operator(REGISTRANT), () -> {
            assertError(() -> service.registerAffiliate(buyerIdOf(second), trader, MemberRole.AFFILIATED_TRADER,
                    AffiliationBasis.EQUITY, null), EnterpriseErrorCode.AFFILIATION_ALREADY_OPEN);
            assertError(() -> service.registerAffiliate(buyerIdOf(first), trader, MemberRole.AFFILIATED_TRADER,
                    AffiliationBasis.EQUITY, null), EnterpriseErrorCode.AFFILIATION_ALREADY_OPEN);
        });
        as(operator(REVIEWER), () -> service.confirmAffiliate(pending.memberId()));
        as(operator(REGISTRANT), () -> assertError(() -> service.registerAffiliate(buyerIdOf(second), trader,
                MemberRole.AFFILIATED_TRADER, AffiliationBasis.EQUITY, null),
                EnterpriseErrorCode.AFFILIATION_ALREADY_OPEN));

        // 解除以后可以归并到别的购买主体；旧的一行留作历史
        as(operator(REGISTRANT), () -> service.removeAffiliate(pending.memberId(), null));
        BuyerMember again = activate(buyerIdOf(second), trader, MemberRole.AFFILIATED_TRADER);
        assertThat(queries.buyerOf(trader).orElseThrow().buyerId()).isEqualTo(buyerIdOf(second));
        assertThat(again.memberId()).isNotEqualTo(pending.memberId());
        assertThat(store.findMember(pending.memberId()).orElseThrow().status()).isEqualTo(MemberStatus.REMOVED);
    }

    @Test
    void 库里的唯一约束兜底_同一家企业插不进第二条没结束的关系_结束了的不限() {
        long first = upstream();
        long second = upstream();
        long trader = downstreamOnly();
        BuyerMember open = register(buyerIdOf(first), trader, MemberRole.AFFILIATED_TRADER);

        BuyerMember another = new BuyerMember(open.memberId() + 1000, buyerIdOf(second), trader,
                MemberRole.AFFILIATED_TRADER, AffiliationBasis.EQUITY, null, MemberStatus.ACTIVE, REGISTRANT, now(),
                REVIEWER, now(), null, null, null);
        assertThatThrownBy(() -> store.insertMember(another, now())).isInstanceOf(DuplicateKeyException.class);

        BuyerMember ended = new BuyerMember(open.memberId() + 2000, buyerIdOf(second), trader,
                MemberRole.AFFILIATED_TRADER, AffiliationBasis.EQUITY, null, MemberStatus.REMOVED, REGISTRANT, now(),
                REVIEWER, now(), REGISTRANT, now(), null);
        store.insertMember(ended, now());
        store.insertMember(new BuyerMember(open.memberId() + 3000, buyerIdOf(second), trader,
                MemberRole.AFFILIATED_TRADER, AffiliationBasis.EQUITY, null, MemberStatus.REJECTED, REGISTRANT, now(),
                REVIEWER, now(), null, null, null), now());
        assertThat(store.findOpenMemberOf(trader).orElseThrow().memberId()).isEqualTo(open.memberId());
    }

    @Test
    void 本部企业不能登记成自己这个购买主体的关联企业() {
        long group = upstream();

        as(operator(REGISTRANT), () -> assertError(() -> service.registerAffiliate(buyerIdOf(group), group,
                MemberRole.AFFILIATED_MILL, AffiliationBasis.EQUITY, null),
                EnterpriseErrorCode.AFFILIATION_OF_PRINCIPAL));
    }

    @Test
    void 集团不套集团() {
        long top = upstream();
        long middle = upstream();
        long leaf = downstreamOnly();
        long other = upstream();
        // middle 名下有关联企业（哪怕还在待复核），就不能再被归并到 top 下
        BuyerMember leafUnderMiddle = register(buyerIdOf(middle), leaf, MemberRole.AFFILIATED_TRADER);
        as(operator(REGISTRANT), () -> assertError(() -> service.registerAffiliate(buyerIdOf(top), middle,
                MemberRole.AFFILIATED_MILL, AffiliationBasis.EQUITY, null), EnterpriseErrorCode.AFFILIATION_NESTED));

        // other 正在等复核归并到 top：它名下不能再登记关联企业
        BuyerMember otherUnderTop = register(buyerIdOf(top), other, MemberRole.AFFILIATED_MILL);
        long another = downstreamOnly();
        as(operator(REGISTRANT), () -> assertError(() -> service.registerAffiliate(buyerIdOf(other), another,
                MemberRole.AFFILIATED_TRADER, AffiliationBasis.EQUITY, null), EnterpriseErrorCode.AFFILIATION_NESTED));

        // other 归并生效以后，它自己的购买主体是“已归并”，更不能往下挂
        as(operator(REVIEWER), () -> service.confirmAffiliate(otherUnderTop.memberId()));
        as(operator(REGISTRANT), () -> assertError(() -> service.registerAffiliate(buyerIdOf(other), another,
                MemberRole.AFFILIATED_TRADER, AffiliationBasis.EQUITY, null), EnterpriseErrorCode.BUYER_NOT_ACTIVE));

        // 登记的时候还没有冲突、复核的时候有了：复核也拦
        long late = upstream();
        BuyerMember lateUnderTop = register(buyerIdOf(top), late, MemberRole.AFFILIATED_MILL);
        store.insertMember(new BuyerMember(lateUnderTop.memberId() + 5000, buyerIdOf(late), downstreamOnly(),
                MemberRole.AFFILIATED_TRADER, AffiliationBasis.EQUITY, null, MemberStatus.PENDING_REVIEW, REGISTRANT,
                now(), null, null, null, null, null), now());
        as(operator(REVIEWER), () -> assertError(() -> service.confirmAffiliate(lateUnderTop.memberId()),
                EnterpriseErrorCode.AFFILIATION_NESTED));
        assertThat(store.findBuyerByPrincipal(late).orElseThrow().status()).isEqualTo(BuyerStatus.ACTIVE);
        assertThat(leafUnderMiddle.status()).isEqualTo(MemberStatus.PENDING_REVIEW);
    }

    @Test
    void 购买主体_企业_关系不存在各有明确的错误码() {
        long group = upstream();
        long trader = downstreamOnly();

        as(operator(REGISTRANT), () -> {
            assertError(() -> service.registerAffiliate(123456789L, trader, MemberRole.AFFILIATED_TRADER,
                    AffiliationBasis.EQUITY, null), EnterpriseErrorCode.BUYER_NOT_FOUND);
            assertError(() -> service.registerAffiliate(buyerIdOf(group), NEXT_ENTERPRISE.incrementAndGet(),
                    MemberRole.AFFILIATED_TRADER, AffiliationBasis.EQUITY, null),
                    EnterpriseErrorCode.ENTERPRISE_NOT_FOUND);
            assertError(() -> service.confirmAffiliate(987654321L), EnterpriseErrorCode.AFFILIATION_NOT_FOUND);
            assertError(() -> service.rejectAffiliate(987654321L, null), EnterpriseErrorCode.AFFILIATION_NOT_FOUND);
            assertError(() -> service.removeAffiliate(987654321L, null), EnterpriseErrorCode.AFFILIATION_NOT_FOUND);
        });
    }

    @Test
    void 一个购买主体下登记的关联企业有上限() {
        long group = upstream();
        long groupBuyer = buyerIdOf(group);
        List<Object[]> rows = new ArrayList<>();
        for (int i = 0; i < BuyerQueries.MAX_MEMBERS; i++) {
            rows.add(new Object[] {9_000_000_000L + i, groupBuyer, 9_539_000L + i, i % 2 == 0 ? "ACTIVE"
                    : "PENDING_REVIEW", now(), now()});
        }
        db.admin().batchUpdate("INSERT INTO " + db.tables().member() + " (member_id, buyer_id, enterprise_id, "
                + "member_role, basis, status, open_marker, registered_by, registered_at, updated_at) "
                + "VALUES (?, ?, ?, 'AFFILIATED_TRADER', 'EQUITY', ?, 1, 501, ?, ?)", rows);
        long trader = downstreamOnly();

        as(operator(REGISTRANT), () -> assertError(() -> service.registerAffiliate(groupBuyer, trader,
                MemberRole.AFFILIATED_TRADER, AffiliationBasis.EQUITY, null),
                EnterpriseErrorCode.TOO_MANY_AFFILIATES));
        assertThat(queries.membersOf(groupBuyer)).hasSize(BuyerQueries.MAX_MEMBERS);
        assertThat(queries.enterpriseIdsOf(groupBuyer)).hasSize(1 + BuyerQueries.MAX_MEMBERS / 2);
    }

    // ------------------------------------------------------------ 复核不通过、解除

    @Test
    void 复核不通过_关系结束_可以重新登记_不通过以后不能再复核通过() {
        long group = upstream();
        long trader = downstreamOnly();
        BuyerMember pending = register(buyerIdOf(group), trader, MemberRole.AFFILIATED_TRADER);

        as(operator(REGISTRANT), () -> assertError(() -> service.rejectAffiliate(pending.memberId(), "自己不能复核"),
                EnterpriseErrorCode.AFFILIATION_REVIEW_BY_REGISTRANT));
        BuyerMember[] rejected = new BuyerMember[1];
        as(operator(REVIEWER), () -> rejected[0] = service.rejectAffiliate(pending.memberId(), " 证明材料不全 "));

        assertThat(rejected[0].status()).isEqualTo(MemberStatus.REJECTED);
        assertThat(rejected[0].endReason()).isEqualTo("证明材料不全");
        assertThat(rejected[0].reviewedBy()).isEqualTo(REVIEWER);
        assertThat(queries.membersOf(buyerIdOf(group))).isEmpty();
        as(operator(REVIEWER), () -> {
            assertError(() -> service.confirmAffiliate(pending.memberId()),
                    EnterpriseErrorCode.AFFILIATION_STATE_NOT_ALLOWED);
            assertError(() -> service.removeAffiliate(pending.memberId(), null),
                    EnterpriseErrorCode.AFFILIATION_STATE_NOT_ALLOWED);
        });
        assertThat(register(buyerIdOf(group), trader, MemberRole.AFFILIATED_TRADER).status())
                .isEqualTo(MemberStatus.PENDING_REVIEW);
    }

    @Test
    void 登记人可以撤回还没复核的登记() {
        long group = upstream();
        long trader = downstreamOnly();
        BuyerMember pending = register(buyerIdOf(group), trader, MemberRole.AFFILIATED_TRADER);

        BuyerMember[] removed = new BuyerMember[1];
        as(operator(REGISTRANT), () -> removed[0] = service.removeAffiliate(pending.memberId(), null));

        assertThat(removed[0].status()).isEqualTo(MemberStatus.REMOVED);
        assertThat(removed[0].endedBy()).isEqualTo(REGISTRANT);
        assertThat(queries.find(buyerIdOf(group)).orElseThrow().type()).isEqualTo(BuyerType.SINGLE);
        assertThat(store.findOpenMemberOf(trader)).isEmpty();
    }

    @Test
    void 解除归并_被归并企业的购买主体恢复_标识不变_家数加回来_没有关联企业了变回单一企业() {
        long group = upstream();
        long mill = upstream();
        long trader = downstreamOnly();
        long groupBuyer = buyerIdOf(group);
        long millBuyer = buyerIdOf(mill);
        BuyerMember millMember = activate(groupBuyer, mill, MemberRole.AFFILIATED_MILL);
        BuyerMember traderMember = activate(groupBuyer, trader, MemberRole.AFFILIATED_TRADER);
        assertThat(queries.countActiveBuyers()).isEqualTo(1);
        assertThat(queries.membersOf(groupBuyer)).hasSize(2);

        as(operator(REVIEWER), () -> service.removeAffiliate(millMember.memberId(), " 已不属于同一实际控制人 "));

        BuyerMember removed = store.findMember(millMember.memberId()).orElseThrow();
        assertThat(removed.status()).isEqualTo(MemberStatus.REMOVED);
        assertThat(removed.endReason()).isEqualTo("已不属于同一实际控制人");
        assertThat(removed.endedAt()).isEqualTo(now());
        Buyer restored = queries.find(millBuyer).orElseThrow();
        assertThat(restored.status()).isEqualTo(BuyerStatus.ACTIVE);
        assertThat(restored.mergedIntoBuyerId()).isNull();
        assertThat(queries.buyerOf(mill).orElseThrow().buyerId()).isEqualTo(millBuyer);
        assertThat(queries.find(groupBuyer).orElseThrow().type()).as("还有一家关联企业").isEqualTo(BuyerType.GROUP);
        assertThat(queries.countActiveBuyers()).isEqualTo(2);

        as(operator(REVIEWER), () -> service.removeAffiliate(traderMember.memberId(), null));
        assertThat(queries.find(groupBuyer).orElseThrow().type()).isEqualTo(BuyerType.SINGLE);
        assertThat(queries.enterpriseIdsOf(groupBuyer)).containsExactly(group);
        as(operator(REVIEWER), () -> assertError(() -> service.removeAffiliate(traderMember.memberId(), null),
                EnterpriseErrorCode.AFFILIATION_STATE_NOT_ALLOWED));
    }

    // ------------------------------------------------------------ 权限、留痕、并发

    @Test
    void 登记_复核_解除都要有企业管理的操作权限() {
        long group = upstream();
        long trader = downstreamOnly();
        BuyerMember pending = register(buyerIdOf(group), trader, MemberRole.AFFILIATED_TRADER);
        long another = downstreamOnly();
        audit.clear();

        List<Runnable> attempts = List.of(
                () -> service.registerAffiliate(buyerIdOf(group), another, MemberRole.AFFILIATED_TRADER,
                        AffiliationBasis.EQUITY, null),
                () -> service.confirmAffiliate(pending.memberId()),
                () -> service.rejectAffiliate(pending.memberId(), null),
                () -> service.removeAffiliate(pending.memberId(), null));
        for (Runnable attempt : attempts) {
            for (Role role : List.of(Role.OP_MASTER, Role.OP_QUALITY, Role.OP_FINANCE, Role.OP_AUDITOR)) {
                as(platform(503, role), () -> assertError(attempt::run, CommonErrorCode.FORBIDDEN));
            }
            as(upstreamAdmin(group), () -> assertError(attempt::run, CommonErrorCode.FORBIDDEN));
            assertError(attempt::run, CommonErrorCode.UNAUTHENTICATED);
        }
        AuditActors.runAs(AuditActor.system("it-enterprise"), () -> assertError(
                () -> service.confirmAffiliate(pending.memberId()), CommonErrorCode.UNAUTHENTICATED));

        assertThat(audit.rows()).isEmpty();
        assertThat(store.findMember(pending.memberId()).orElseThrow().status())
                .isEqualTo(MemberStatus.PENDING_REVIEW);
        as(platform(504, Role.OP_SUPER), () -> service.confirmAffiliate(pending.memberId()));
        assertThat(queries.affiliationOf(trader)).isPresent();
    }

    @Test
    void 归并关系的每次变更都留痕_被操作企业填被归并的那家() {
        long group = upstream();
        long trader = downstreamOnly();
        audit.clear();

        BuyerMember member = activate(buyerIdOf(group), trader, MemberRole.AFFILIATED_TRADER);
        as(operator(REGISTRANT), () -> service.removeAffiliate(member.memberId(), "解除的依据"));

        assertThat(audit.of(AuditAction.BUYER_GROUPING_CHANGE)).hasSize(6).allSatisfy(row -> {
            assertThat(row.event().targetEnterpriseId()).isEqualTo(trader);
            assertThat(row.event().objectType()).isEqualTo("BUYER_MEMBER");
            assertThat(row.event().objectId()).isEqualTo(String.valueOf(member.memberId()));
        });
        assertThat(audit.of(AuditAction.BUYER_GROUPING_CHANGE).stream()
                .filter(row -> row.outcome() == AuditOutcome.SUCCESS).map(row -> row.event().summary()))
                .containsExactly("登记关联企业", "复核通过关联企业登记，归并生效", "解除关联企业的归并关系");
        assertThat(audit.of(AuditAction.BUYER_GROUPING_CHANGE)).last()
                .satisfies(row -> assertThat(row.event().reason()).isEqualTo("解除的依据"));
        assertThat(captured.last().before()).containsEntry("状态", "ACTIVE").containsEntry("角色", "AFFILIATED_TRADER");
        assertThat(captured.last().after()).containsEntry("状态", "REMOVED");
        assertThat(audit.text()).doesNotContain("测试企业");
    }

    @Test
    void 两个购买主体同时登记同一家企业_只有一个成功() throws Exception {
        long trader = downstreamOnly();
        int threads = 6;
        List<Long> buyerIds = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            buyerIds.add(buyerIdOf(upstream()));
        }
        CyclicBarrier barrier = new CyclicBarrier(threads);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Integer> codes = new ArrayList<>();
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (long buyerId : buyerIds) {
                Callable<Integer> call = () -> {
                    barrier.await();
                    int[] code = {0};
                    as(operator(REGISTRANT), () -> {
                        try {
                            service.registerAffiliate(buyerId, trader, MemberRole.AFFILIATED_TRADER,
                                    AffiliationBasis.SAME_CONTROLLER, null);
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

        assertThat(codes).filteredOn(code -> code == 0).as("成功的只有一个：" + codes).hasSize(1);
        assertThat(codes).filteredOn(code -> code != 0)
                .allMatch(code -> code == EnterpriseErrorCode.AFFILIATION_ALREADY_OPEN.code());
        assertThat(db.admin().queryForObject("SELECT COUNT(*) FROM " + db.tables().member()
                + " WHERE enterprise_id = ?", Long.class, trader)).isEqualTo(1);
    }

    @Test
    void 说明太长按参数错误拒绝_不截断() {
        long group = upstream();
        long trader = downstreamOnly();

        as(operator(REGISTRANT), () -> assertError(() -> service.registerAffiliate(buyerIdOf(group), trader,
                MemberRole.AFFILIATED_TRADER, AffiliationBasis.SELF_DECLARED, "长".repeat(501)),
                CommonErrorCode.INVALID_FIELD_FORMAT));
        BuyerMember[] member = new BuyerMember[1];
        as(operator(REGISTRANT), () -> member[0] = service.registerAffiliate(buyerIdOf(group), trader,
                MemberRole.AFFILIATED_TRADER, AffiliationBasis.SELF_DECLARED, " 企业提供了股权证明 "));

        assertThat(store.findMember(member[0].memberId()).orElseThrow().note()).isEqualTo("企业提供了股权证明");
        assertThat(member[0].basis()).isEqualTo(AffiliationBasis.SELF_DECLARED);
    }

    @Test
    void 购买主体列表_只列有效的_新建的在前_可以翻页() {
        List<Long> created = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            created.add(buyerIdOf(upstream()));
        }
        long mill = upstream();
        activate(created.get(0), mill, MemberRole.AFFILIATED_MILL);

        var first = queries.pageActiveBuyers(null, 2);
        var second = queries.pageActiveBuyers(first.nextCursor(), 2);
        var third = queries.pageActiveBuyers(second.nextCursor(), 2);

        List<Long> listed = new ArrayList<>();
        first.items().forEach(buyer -> listed.add(buyer.buyerId()));
        second.items().forEach(buyer -> listed.add(buyer.buyerId()));
        third.items().forEach(buyer -> listed.add(buyer.buyerId()));
        List<Long> expected = new ArrayList<>(created);
        Collections.reverse(expected);
        assertThat(listed).as("被归并的那一个不在列表里").containsExactlyElementsOf(expected);
        assertThat(first.hasMore()).isTrue();
        assertThat(third.hasMore()).isFalse();
        assertThat(queries.countActiveBuyers()).isEqualTo(5);
        assertThat(queries.findByIds(created)).hasSize(5);
    }

    // ------------------------------------------------------------ 辅助

    /** 一家有上游身份的企业（有自己的购买主体）。 */
    private long upstream() {
        long enterpriseId = NEXT_ENTERPRISE.incrementAndGet();
        certification.certified(enterpriseId);
        as(operator(REGISTRANT), () -> profiles.grantUpstreamIdentity(enterpriseId, null));
        return enterpriseId;
    }

    /** 一家只有下游身份的企业（没有购买主体）。 */
    private long downstreamOnly() {
        long enterpriseId = NEXT_ENTERPRISE.incrementAndGet();
        certification.certified(enterpriseId);
        db.appTransaction().executeWithoutResult(tx -> profiles.ensureIdentityInTransaction(
                certification.findByEnterpriseId(enterpriseId).orElseThrow(), IdentityType.DOWNSTREAM, null, now()));
        return enterpriseId;
    }

    private long buyerIdOf(long enterpriseId) {
        return store.findBuyerByPrincipal(enterpriseId).orElseThrow().buyerId();
    }

    private BuyerMember register(long buyerId, long enterpriseId, MemberRole role) {
        BuyerMember[] member = new BuyerMember[1];
        as(operator(REGISTRANT), () -> member[0] = service.registerAffiliate(buyerId, enterpriseId, role,
                AffiliationBasis.EQUITY, null));
        return member[0];
    }

    private BuyerMember activate(long buyerId, long enterpriseId, MemberRole role) {
        BuyerMember pending = register(buyerId, enterpriseId, role);
        BuyerMember[] member = new BuyerMember[1];
        as(operator(REVIEWER), () -> member[0] = service.confirmAffiliate(pending.memberId()));
        return member[0];
    }

    private LocalDateTime now() {
        return EnterpriseTime.now(clock);
    }
}
