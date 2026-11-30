package com.sdp.enterprise.listing;

import static com.sdp.enterprise.EnterpriseTestKit.as;
import static com.sdp.enterprise.EnterpriseTestKit.operator;
import static com.sdp.enterprise.listing.ListingFixture.steelProfile;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.enterprise.EnterpriseProfileService;
import com.sdp.enterprise.EnterpriseTestKit.FakeCertification;
import com.sdp.enterprise.EnterpriseTestKit.TestIds;
import com.sdp.enterprise.IdentityType;
import com.sdp.enterprise.buyer.AffiliationBasis;
import com.sdp.enterprise.buyer.Buyer;
import com.sdp.enterprise.buyer.BuyerActivationListener;
import com.sdp.enterprise.buyer.BuyerActivations;
import com.sdp.enterprise.buyer.BuyerMember;
import com.sdp.enterprise.buyer.BuyerService;
import com.sdp.enterprise.buyer.BuyerStatus;
import com.sdp.enterprise.buyer.MemberRole;
import com.sdp.enterprise.persistence.biz.JdbcBuyerStore;
import com.sdp.enterprise.persistence.biz.JdbcEnterpriseStore;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 审核通过以后才成为有效的购买主体，已上架的企业在它那里也有匿名编号（T-M1-11 交付项 1，PV-73）：
 * 购买主体成为有效的两个时刻（企业第一次取得上游身份、解除归并以后恢复）都会回调到上架这边补编号，已有的编号不变。
 *
 * <p>连真的 TiDB，用 it_cls_act_ 开头的临时表。企业档案和购买主体的服务是真的（{@link EnterpriseProfileService}、
 * {@link BuyerService}），回调点照自动配置的样子装上。厂家的企业标识在 S 线专用的一段里（9600301 起）。
 */
@SdpIntegrationTest
class ListingBuyerActivationIT {

    private static final long GROUP_MILL = 9_600_301L;
    private static final long MILL = 9_600_302L;
    private static final long LATER_MILL = 9_600_303L;

    private static ListingItDb db;

    private ListingFixture fx;
    private FakeCertification certification;
    private JdbcBuyerStore buyerStore;
    private EnterpriseProfileService profiles;
    private BuyerService buyerService;
    private final List<Long> activated = new ArrayList<>();
    private final AtomicReference<BuyerActivationListener> extraListener = new AtomicReference<>();

    @BeforeAll
    static void createTables() {
        db = ListingItDb.create("it_cls_act_");
    }

    @AfterAll
    static void dropTables() {
        db.close();
    }

    @BeforeEach
    void setUp() {
        db.truncate();
        activated.clear();
        extraListener.set(null);
        fx = new ListingFixture(db);
        certification = new FakeCertification();
        JdbcEnterpriseStore enterprises = new JdbcEnterpriseStore(db.app(), db.enterpriseTables());
        buyerStore = new JdbcBuyerStore(db.app(), db.enterpriseTables());
        TestIds ids = new TestIds();
        profiles = new EnterpriseProfileService(enterprises, buyerStore, ids, fx.captured, db.appTransaction(),
                () -> Optional.of(certification), fx.clock);
        buyerService = new BuyerService(buyerStore, enterprises, ids, fx.captured, db.appTransaction(), fx.clock);
        ListingBuyerActivationListener backfill = new ListingBuyerActivationListener(fx.anonymousCodes,
                db.appTransaction().getTransactionManager());
        BuyerActivations activations = new BuyerActivations(() -> {
            List<BuyerActivationListener> listeners = new ArrayList<>();
            listeners.add(activated::add);
            if (extraListener.get() != null) {
                listeners.add(extraListener.get());
            }
            listeners.add(backfill);
            return listeners;
        });
        profiles.setBuyerActivations(activations);
        buyerService.setBuyerActivations(activations);
    }

    /** 这家厂家取得上游身份，返回它的购买主体。 */
    private Buyer grantUpstream(long enterpriseId) {
        certification.certified(enterpriseId);
        as(operator(501), () -> profiles.grantUpstreamIdentity(enterpriseId, null));
        return buyerStore.findBuyerByPrincipal(enterpriseId).orElseThrow();
    }

    /** 编号表里的全部行，用另一个连接（迁移账号）读：读得到就是已经提交了的。 */
    private List<Map<String, Object>> codeRows() {
        return db.admin().queryForList("SELECT * FROM " + db.table("listing_anonymous_code")
                + " ORDER BY enterprise_id, buyer_id");
    }

    private Optional<String> code(long enterpriseId, long buyerId) {
        List<String> found = db.admin().queryForList("SELECT code_suffix FROM " + db.table("listing_anonymous_code")
                + " WHERE enterprise_id = ? AND buyer_id = ?", String.class, enterpriseId, buyerId);
        return found.stream().findFirst();
    }

    @Test
    void 企业第一次取得上游身份_新建的购买主体一生效_已上架的企业就在它那里有编号_已有的编号不变() {
        long existing = fx.newBuyer("原有的厂家");
        long listedA = fx.newListed();
        long listedB = fx.newListed();
        long pending = fx.newAdmitted();
        fx.apply(pending, ListingMode.REAL_NAME, null, steelProfile());
        long neverApplied = fx.newAdmitted();
        List<Map<String, Object>> before = codeRows();
        assertThat(before).as("两家已上架的企业在原有的购买主体那里各有一个").hasSize(2);

        Buyer created = grantUpstream(MILL);

        assertThat(created.status()).isEqualTo(BuyerStatus.ACTIVE);
        assertThat(activated).containsExactly(created.buyerId());
        String codeA = code(listedA, created.buyerId()).orElseThrow();
        String codeB = code(listedB, created.buyerId()).orElseThrow();
        assertThat(AnonymousCodes.validSuffix(codeA)).isTrue();
        assertThat(AnonymousCodes.validSuffix(codeB)).isTrue();
        assertThat(codeA).as("同一个购买主体下面两家企业的编号不一样").isNotEqualTo(codeB);
        assertThat(codeA).as("同一家企业在两个购买主体那里的编号各是各的")
                .isNotEqualTo(code(listedA, existing).orElseThrow());
        assertThat(code(pending, created.buyerId())).as("还没有通过审核的不补").isEmpty();
        assertThat(code(neverApplied, created.buyerId())).isEmpty();
        List<Map<String, Object>> after = codeRows();
        assertThat(after).hasSize(4).containsAll(before);

        // 已经有上游身份了再认定一次：没有新的购买主体，不回调，编号一行不变
        as(operator(501), () -> profiles.grantUpstreamIdentity(MILL, null));
        assertThat(activated).hasSize(1);
        assertThat(codeRows()).isEqualTo(after);

        // 之后才上架的企业：审核通过时给全部有效的购买主体各生成一个，新的购买主体也在里面
        long listedLater = fx.newListed();
        assertThat(code(listedLater, created.buyerId())).isPresent();
        assertThat(code(listedLater, existing)).isPresent();
        assertThat(codeRows()).hasSize(6).containsAll(after);
    }

    @Test
    void 解除归并以后恢复的购买主体_归并期间上架的企业补上编号_原来就有的编号不变() {
        long listedBefore = fx.newListed();
        Buyer group = grantUpstream(GROUP_MILL);
        Buyer own = grantUpstream(MILL);
        String original = code(listedBefore, own.buyerId()).orElseThrow();
        assertThat(code(listedBefore, group.buyerId())).isPresent();

        AtomicReference<BuyerMember> member = new AtomicReference<>();
        as(operator(501), () -> member.set(buyerService.registerAffiliate(group.buyerId(), MILL,
                MemberRole.AFFILIATED_MILL, AffiliationBasis.EQUITY, null)));
        as(operator(502), () -> buyerService.confirmAffiliate(member.get().memberId()));
        assertThat(buyerStore.findBuyer(own.buyerId()).orElseThrow().status()).isEqualTo(BuyerStatus.MERGED);
        assertThat(activated).as("归并生效不是“成为有效”").containsExactly(group.buyerId(), own.buyerId());

        long listedDuring = fx.newListed();
        assertThat(code(listedDuring, group.buyerId())).isPresent();
        assertThat(code(listedDuring, own.buyerId())).as("归并期间它不是有效的购买主体，审核通过时不给它生成").isEmpty();
        List<Map<String, Object>> before = codeRows();

        as(operator(501), () -> buyerService.removeAffiliate(member.get().memberId(), "股权关系已经解除"));

        assertThat(buyerStore.findBuyer(own.buyerId()).orElseThrow().status()).isEqualTo(BuyerStatus.ACTIVE);
        assertThat(activated).containsExactly(group.buyerId(), own.buyerId(), own.buyerId());
        assertThat(code(listedDuring, own.buyerId())).as("恢复以后补上").isPresent();
        assertThat(code(listedBefore, own.buyerId())).as("归并以前就有的编号还是原来那个").contains(original);
        assertThat(codeRows()).hasSize(before.size() + 1).containsAll(before);
    }

    @Test
    void 撤回还在待复核的登记_购买主体建出来就是已归并的_都不是成为有效_不回调() {
        long listed = fx.newListed();
        Buyer group = grantUpstream(GROUP_MILL);
        Buyer own = grantUpstream(MILL);
        activated.clear();
        List<Map<String, Object>> before = codeRows();

        // 登记了还没有复核就撤回：被归并企业自己的购买主体一直是有效的
        AtomicReference<BuyerMember> withdrawn = new AtomicReference<>();
        as(operator(501), () -> withdrawn.set(buyerService.registerAffiliate(group.buyerId(), MILL,
                MemberRole.AFFILIATED_MILL, AffiliationBasis.EQUITY, null)));
        as(operator(501), () -> buyerService.removeAffiliate(withdrawn.get().memberId(), null));
        assertThat(buyerStore.findBuyer(own.buyerId()).orElseThrow().status()).isEqualTo(BuyerStatus.ACTIVE);

        // 一家还没有上游身份的企业先归并进集团，之后才取得上游身份：它自己的购买主体一建出来就是“已归并”
        certification.certified(LATER_MILL);
        as(operator(501), () -> db.appTransaction().executeWithoutResult(tx -> profiles.ensureIdentityInTransaction(
                profiles.requireCertified(LATER_MILL), IdentityType.DOWNSTREAM, null, fx.now())));
        AtomicReference<BuyerMember> member = new AtomicReference<>();
        as(operator(501), () -> member.set(buyerService.registerAffiliate(group.buyerId(), LATER_MILL,
                MemberRole.AFFILIATED_MILL, AffiliationBasis.EQUITY, null)));
        as(operator(502), () -> buyerService.confirmAffiliate(member.get().memberId()));
        as(operator(501), () -> profiles.grantUpstreamIdentity(LATER_MILL, null));
        Buyer merged = buyerStore.findBuyerByPrincipal(LATER_MILL).orElseThrow();
        assertThat(merged.status()).isEqualTo(BuyerStatus.MERGED);

        assertThat(activated).isEmpty();
        assertThat(code(listed, merged.buyerId())).isEmpty();
        assertThat(codeRows()).isEqualTo(before);
    }

    @Test
    void 那次改动回滚了不补_订阅方出错不影响已经做完的改动_读的时候没有当场补() {
        long listed = fx.newListed();
        certification.certified(MILL);

        as(operator(501), () -> db.appTransaction().executeWithoutResult(tx -> {
            profiles.ensureIdentityInTransaction(profiles.requireCertified(MILL), IdentityType.UPSTREAM, null,
                    fx.now());
            assertThat(activated).as("事务还没有提交，不回调").isEmpty();
            tx.setRollbackOnly();
        }));
        assertThat(buyerStore.findBuyerByPrincipal(MILL)).as("回滚了，购买主体没有建出来").isEmpty();
        assertThat(activated).isEmpty();
        assertThat(codeRows()).isEmpty();

        // 排在补编号前面的一个订阅方出错：不影响取得上游身份，也不影响后面的订阅方补编号
        extraListener.set(buyerId -> {
            throw new IllegalStateException("订阅方出错");
        });
        Buyer created = grantUpstream(MILL);
        assertThat(created.status()).isEqualTo(BuyerStatus.ACTIVE);
        assertThat(code(listed, created.buyerId())).isPresent();

        // 补编号这一步自己没做成（这里直接把那一行删掉来模拟）：读的时候发现没有，当场补一个
        db.admin().update("DELETE FROM " + db.table("listing_anonymous_code") + " WHERE buyer_id = ?",
                created.buyerId());
        assertThat(fx.anonymousCodes.codeOf(listed, created.buyerId())).isPresent();
        assertThat(code(listed, created.buyerId())).isPresent();
    }
}
