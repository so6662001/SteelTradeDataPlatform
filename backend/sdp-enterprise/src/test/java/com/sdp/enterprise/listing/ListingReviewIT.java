package com.sdp.enterprise.listing;

import static com.sdp.enterprise.EnterpriseTestKit.as;
import static com.sdp.enterprise.EnterpriseTestKit.assertError;
import static com.sdp.enterprise.EnterpriseTestKit.downstreamAdmin;
import static com.sdp.enterprise.EnterpriseTestKit.operator;
import static com.sdp.enterprise.EnterpriseTestKit.platform;
import static com.sdp.enterprise.EnterpriseTestKit.upstreamAdmin;
import static com.sdp.enterprise.listing.ListingFixture.STEEL;
import static com.sdp.enterprise.listing.ListingFixture.STEEL_2;
import static com.sdp.enterprise.listing.ListingFixture.steelProfile;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.auth.Role;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCode;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.common.paging.KeysetPage;
import com.sdp.enterprise.listing.ListingReviewService.CodeItem;
import com.sdp.enterprise.listing.ListingReviewService.Detail;
import com.sdp.enterprise.listing.ListingReviewService.Item;
import com.sdp.enterprise.status.SectorStatus;
import com.sdp.enterprise.status.SectorStatusChangedEvent;
import com.sdp.enterprise.status.SectorTransition;
import com.sdp.enterprise.status.StatusActorType;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 运营对上架的审核和下架、企业退出时的自动下架、匿名编号，在真的 TiDB 上：SM-05 里运营和系统触发的转换
 * （待审核 → 已上架、待审核 → 未上架、已上架 → 已下架）和各自不允许的情况；审核通过时按购买主体分别生成匿名编号（PV-73）；
 * 列表、详情、权限、通知、留痕、并发。表是照迁移脚本建的临时表（it_lst_rev_ 开头）。
 */
@SdpIntegrationTest
class ListingReviewIT {

    private static ListingItDb db;

    private ListingFixture fx;

    @BeforeAll
    static void createTables() {
        db = ListingItDb.create("it_lst_rev_");
    }

    @AfterAll
    static void dropTables() {
        db.close();
    }

    @BeforeEach
    void setUp() {
        db.truncate();
        fx = new ListingFixture(db);
    }

    // ------------------------------------------------------------ 审核通过

    @Test
    void 审核通过_待审核到已上架_申请的方式和画像生效_申报生效_通知企业_留痕填被操作的企业() {
        long enterpriseId = fx.newAdmitted(STEEL);
        long buyerA = fx.newBuyer("华东钢铁集团");
        long buyerB = fx.newBuyer("北方特钢");
        fx.apply(enterpriseId, ListingMode.DESIGNATED, List.of(buyerA), steelProfile(STEEL, STEEL_2));
        fx.clock.advance(Duration.ofHours(3));
        fx.notifications.clear();
        fx.published.clear();

        Detail detail = fx.review(enterpriseId, ReviewConclusion.APPROVE, " 资料齐全 ");

        Listing listing = fx.listing(enterpriseId);
        assertThat(detail.view().listing()).isEqualTo(listing);
        assertThat(detail.enterpriseName()).isEqualTo(ListingFixture.nameOf(enterpriseId));
        assertThat(detail.canReview()).isFalse();
        assertThat(detail.canDelist()).isTrue();
        assertThat(listing.status()).isEqualTo(ListingStatus.LISTED);
        assertThat(listing.version()).isEqualTo(2);
        assertThat(listing.statusChangedAt()).isEqualTo(fx.now());
        assertThat(listing.mode()).isEqualTo(ListingMode.DESIGNATED);
        assertThat(listing.requestedMode()).isNull();
        assertThat(listing.profileVersion()).isEqualTo(1);
        assertThat(listing.pendingProfileVersion()).isNull();
        assertThat(listing.reviewConclusion()).isEqualTo(ReviewConclusion.APPROVE);
        assertThat(listing.reviewNote()).isEqualTo("资料齐全");
        assertThat(listing.reviewedBy()).isEqualTo(501L);
        assertThat(listing.reviewedAt()).isEqualTo(fx.now());
        assertThat(listing.listedAt()).isEqualTo(fx.now());

        ListingProfile profile = fx.listings.findProfile(enterpriseId, 1).orElseThrow();
        assertThat(profile.state()).isEqualTo(ProfileState.EFFECTIVE);
        assertThat(profile.effectiveAt()).isEqualTo(fx.now());
        assertThat(detail.view().profile().profile()).isEqualTo(profile);
        assertThat(detail.view().pendingProfile()).isNull();
        assertThat(fx.listings.targets(enterpriseId)).containsExactly(buyerA);
        assertThat(fx.queries.listedFor(enterpriseId, buyerA)).isTrue();
        assertThat(fx.queries.listedFor(enterpriseId, buyerB)).isFalse();

        List<CategoryDeclaration> declared = fx.queries.declaredAt(enterpriseId, fx.now());
        assertThat(declared).extracting(CategoryDeclaration::categoryCode).containsExactlyInAnyOrder(STEEL, STEEL_2);
        assertThat(declared).extracting(CategoryDeclaration::version).containsOnly(1);
        assertThat(declared).allMatch(row -> row.effectiveFrom().equals(fx.now()) && row.effectiveTo() == null);

        ListingChange change = fx.changes(enterpriseId).get(0);
        assertThat(change.type()).isEqualTo(ListingChangeType.STATUS);
        assertThat(change.transition()).isEqualTo(ListingTransition.APPROVE);
        assertThat(change.fromStatus()).isEqualTo(ListingStatus.PENDING);
        assertThat(change.toStatus()).isEqualTo(ListingStatus.LISTED);
        assertThat(change.mode()).isEqualTo(ListingMode.DESIGNATED);
        assertThat(change.profileVersion()).isEqualTo(1);
        assertThat(change.effectiveAt()).isEqualTo(fx.now());
        assertThat(change.actorType()).isEqualTo(ListingActor.OPERATOR);
        assertThat(change.actorUserId()).isEqualTo(501L);
        assertThat(change.summary()).isEqualTo("上架审核通过：只对指定厂家可见（1 家）；画像第 1 版生效");
        assertThat(fx.published).containsExactly(change);

        assertThat(fx.notifications.published()).hasSize(1);
        NotificationRequest notice = fx.notifications.published().get(0);
        assertThat(notice.event()).isEqualTo(NotifyEvent.DN_ADMISSION_REVIEW_RESULT);
        assertThat(notice.enterpriseId()).isEqualTo(enterpriseId);
        assertThat(notice.variables()).containsEntry("item", "上架").containsEntry("result", "通过");
        assertThat(notice.dedupKey()).isEqualTo("listing-" + enterpriseId + "-review-2");

        InMemoryAuditLogger.Row audit = lastSuccess(AuditAction.LISTING_REVIEW);
        assertThat(audit.event().targetEnterpriseId()).isEqualTo(enterpriseId);
        assertThat(audit.event().summary()).isEqualTo("上架审核：通过");
        assertThat(audit.event().reason()).isEqualTo("资料齐全");
        assertThat(audit.actor().userId()).isEqualTo(501L);
        assertThat(fx.captured.last().before()).containsEntry("上架状态", "PENDING");
        assertThat(fx.captured.last().after()).containsEntry("上架状态", "LISTED").containsEntry("上架方式", "DESIGNATED");
    }

    @Test
    void 审核通过_给每个有效的购买主体各生成一个匿名编号_互不通用_失效的购买主体没有() {
        long enterpriseId = fx.newAdmitted();
        long buyerA = fx.newBuyer("华东钢铁集团");
        long buyerB = fx.newBuyer("北方特钢");
        long merged = fx.newBuyer("已归并的主体", "MERGED");
        fx.apply(enterpriseId, ListingMode.REAL_NAME, null, steelProfile());
        assertThat(count("listing_anonymous_code")).as("审核通过以前没有编号").isZero();

        fx.review(enterpriseId, ReviewConclusion.APPROVE, null);

        String codeA = fx.codes.find(enterpriseId, buyerA).orElseThrow();
        String codeB = fx.codes.find(enterpriseId, buyerB).orElseThrow();
        assertThat(AnonymousCodes.validSuffix(codeA)).isTrue();
        assertThat(AnonymousCodes.validSuffix(codeB)).isTrue();
        assertThat(codeA).as("同一家企业在两个购买主体那里的编号不一样").isNotEqualTo(codeB);
        assertThat(fx.codes.find(enterpriseId, merged)).isEmpty();
        assertThat(count("listing_anonymous_code")).isEqualTo(2);

        // 编号定了不变：换成匿名、下架再重新上架，还是原来的
        as(downstreamAdmin(enterpriseId), () -> fx.service.changeMode(ListingMode.ANONYMOUS, null, true));
        as(downstreamAdmin(enterpriseId), () -> fx.service.changeMode(ListingMode.NONE, null, true));
        fx.apply(enterpriseId, ListingMode.ANONYMOUS, null, steelProfile());
        fx.review(enterpriseId, ReviewConclusion.APPROVE, null);
        assertThat(fx.codes.find(enterpriseId, buyerA)).contains(codeA);
        assertThat(fx.codes.find(enterpriseId, buyerB)).contains(codeB);
        assertThat(count("listing_anonymous_code")).isEqualTo(2);
    }

    @Test
    void 匿名编号_后来才有的购买主体_给已上架的企业补上_没上架的不补_读的时候没有也当场补() {
        long listedA = fx.newListed();
        long listedB = fx.newListed();
        long pending = fx.newAdmitted();
        fx.apply(pending, ListingMode.REAL_NAME, null, steelProfile());
        long neverApplied = fx.newAdmitted();
        long later = fx.newBuyer("后来认证的厂家");

        assertThat(fx.anonymousCodes.backfillForBuyer(later)).isEqualTo(2);

        assertThat(fx.codes.find(listedA, later)).isPresent();
        assertThat(fx.codes.find(listedB, later)).isPresent();
        assertThat(fx.codes.find(pending, later)).isEmpty();
        assertThat(fx.anonymousCodes.backfillForBuyer(later)).as("再补一次什么都不写").isZero();

        long another = fx.newBuyer("又一家厂家");
        assertThat(fx.anonymousCodes.codeOf(listedA, another)).as("读的时候还没有：当场生成").isPresent();
        assertThat(fx.anonymousCodes.codeOf(listedA, another)).isEqualTo(fx.codes.find(listedA, another));
        assertThat(fx.anonymousCodes.codeOf(pending, another)).as("没有通过过审核的企业没有编号").isEmpty();
        assertThat(fx.anonymousCodes.codeOf(neverApplied, another)).isEmpty();
        long merged = fx.newBuyer("已归并的主体", "MERGED");
        assertThat(fx.anonymousCodes.codeOf(listedA, merged)).as("失效的购买主体不生成").isEmpty();
    }

    @Test
    void 匿名编号_同一个购买主体下面一百二十家企业的序号都不一样() {
        long buyer = fx.newBuyer("华东钢铁集团");
        List<Long> enterpriseIds = new ArrayList<>();
        for (int i = 0; i < 120; i++) {
            long enterpriseId = fx.newEnterprise();
            enterpriseIds.add(enterpriseId);
            db.admin().update("INSERT INTO " + db.table("listing") + " (enterprise_id, status, version, "
                    + "status_changed_at, mode, profile_version, latest_profile_version, listed_at, created_at, "
                    + "updated_at) VALUES (?, 'LISTED', 1, ?, 'REAL_NAME', 1, 1, ?, ?, ?)", enterpriseId, fx.now(),
                    fx.now(), fx.now(), fx.now());
        }

        assertThat(fx.anonymousCodes.backfillForBuyer(buyer)).as("一批 100 家，要翻两批").isEqualTo(120);

        Set<String> suffixes = new HashSet<>(fx.codes.findForEnterprises(enterpriseIds.subList(0, 100), buyer).values());
        suffixes.addAll(fx.codes.findForEnterprises(enterpriseIds.subList(100, 120), buyer).values());
        assertThat(suffixes).hasSize(120).allMatch(AnonymousCodes::validSuffix);
    }

    @Test
    void 运营看一家企业的匿名编号_带购买主体的名称_翻页不重不漏_每次查看留痕() {
        long enterpriseId = fx.newAdmitted();
        List<Long> buyerIds = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            buyerIds.add(fx.newBuyer("厂家" + i));
        }
        fx.apply(enterpriseId, ListingMode.ANONYMOUS, null, steelProfile());
        fx.review(enterpriseId, ReviewConclusion.APPROVE, null);

        List<CodeItem> seen = new ArrayList<>();
        as(operator(501), () -> {
            String cursor = null;
            do {
                KeysetPage<CodeItem> page = fx.reviews.anonymousCodes(enterpriseId, cursor, 2);
                assertThat(page.items().size()).isLessThanOrEqualTo(2);
                seen.addAll(page.items());
                cursor = page.nextCursor();
            } while (cursor != null);
        });

        assertThat(seen).extracting(CodeItem::buyerId).containsExactlyElementsOf(buyerIds);
        assertThat(seen).extracting(CodeItem::buyerName).containsExactly("厂家1", "厂家2", "厂家3", "厂家4", "厂家5");
        assertThat(seen).allMatch(item -> AnonymousCodes.validSuffix(item.codeSuffix()));
        List<InMemoryAuditLogger.Row> queries = succeeded(AuditAction.DATA_QUERY);
        assertThat(queries).hasSize(3);
        assertThat(queries).allMatch(row -> row.event().targetEnterpriseId() == enterpriseId
                && row.event().summary().equals("查看下游企业在各生产厂家那里的匿名编号"));

        as(operator(501), () -> assertError(() -> fx.reviews.anonymousCodes(9_529_998L, null, 10),
                ListingErrorCode.LISTING_NOT_FOUND));
    }

    // ------------------------------------------------------------ 审核不通过

    @Test
    void 审核不通过_要写原因_回到未上架_画像是已驳回_名单清掉_不生成编号_企业可以再申请() {
        long enterpriseId = fx.newAdmitted();
        long buyer = fx.newBuyer("华东钢铁集团");
        fx.apply(enterpriseId, ListingMode.DESIGNATED, List.of(buyer), steelProfile());
        Listing pending = fx.listing(enterpriseId);
        fx.notifications.clear();
        fx.published.clear();

        as(operator(501), () -> {
            assertError(() -> fx.reviews.review(enterpriseId, ReviewConclusion.REJECT, null),
                    ListingErrorCode.LISTING_REASON_REQUIRED);
            assertError(() -> fx.reviews.review(enterpriseId, ReviewConclusion.REJECT, "   "),
                    ListingErrorCode.LISTING_REASON_REQUIRED);
            assertError(() -> fx.reviews.review(enterpriseId, ReviewConclusion.REJECT, "字".repeat(501)),
                    CommonErrorCode.INVALID_FIELD_FORMAT);
        });
        assertThat(fx.listing(enterpriseId)).isEqualTo(pending);
        assertThat(fx.notifications.published()).isEmpty();

        fx.clock.advance(Duration.ofHours(1));
        Detail detail = fx.review(enterpriseId, ReviewConclusion.REJECT, "所在地和营业执照不一致");

        Listing listing = fx.listing(enterpriseId);
        assertThat(detail.view().listing()).isEqualTo(listing);
        assertThat(detail.canReview()).isFalse();
        assertThat(detail.canDelist()).isFalse();
        assertThat(listing.status()).isEqualTo(ListingStatus.NOT_LISTED);
        assertThat(listing.mode()).isEqualTo(ListingMode.NONE);
        assertThat(listing.requestedMode()).isNull();
        assertThat(listing.profileVersion()).isZero();
        assertThat(listing.pendingProfileVersion()).isNull();
        assertThat(listing.latestProfileVersion()).isEqualTo(1);
        assertThat(listing.reviewConclusion()).isEqualTo(ReviewConclusion.REJECT);
        assertThat(listing.reviewNote()).isEqualTo("所在地和营业执照不一致");
        assertThat(listing.listedAt()).isNull();
        assertThat(fx.listings.findProfile(enterpriseId, 1).orElseThrow().state()).isEqualTo(ProfileState.REJECTED);
        assertThat(fx.listings.targets(enterpriseId)).isEmpty();
        assertThat(count("listing_anonymous_code")).isZero();
        assertThat(count("listing_category_declaration")).isZero();
        assertThat(fx.queries.listedFor(enterpriseId, buyer)).isFalse();

        ListingChange change = fx.changes(enterpriseId).get(0);
        assertThat(change.transition()).isEqualTo(ListingTransition.REJECT);
        assertThat(change.toStatus()).isEqualTo(ListingStatus.NOT_LISTED);
        assertThat(change.effectiveAt()).isNull();
        assertThat(change.summary()).isEqualTo("上架审核不通过：所在地和营业执照不一致");
        assertThat(fx.published).containsExactly(change);
        NotificationRequest notice = fx.notifications.published().get(0);
        assertThat(notice.event()).isEqualTo(NotifyEvent.DN_ADMISSION_REVIEW_RESULT);
        assertThat(notice.variables()).containsEntry("result", "不通过");
        assertThat(lastSuccess(AuditAction.LISTING_REVIEW).event().reason()).isEqualTo("所在地和营业执照不一致");

        // 企业看得到原因，可以再申请：未上架 → 待审核，画像是第 2 版
        assertThat(fx.mine(enterpriseId).listing().reviewNote()).isEqualTo("所在地和营业执照不一致");
        ListingView again = fx.apply(enterpriseId, ListingMode.REAL_NAME, null, steelProfile());
        assertThat(again.listing().status()).isEqualTo(ListingStatus.PENDING);
        assertThat(again.listing().pendingProfileVersion()).isEqualTo(2);
        assertThat(fx.changes(enterpriseId).get(0).transition()).isEqualTo(ListingTransition.APPLY);
    }

    @Test
    void 只有待审核的能审核_未上架_已上架_已下架的都报不允许_没有上架记录的报不存在() {
        long noneChosen = fx.newAdmitted();
        as(downstreamAdmin(noneChosen), () -> fx.service.changeMode(ListingMode.NONE, null, true));
        long listed = fx.newListed();
        long delisted = fx.newListed();
        as(downstreamAdmin(delisted), () -> fx.service.changeMode(ListingMode.NONE, null, true));
        long noRecord = fx.newAdmitted();
        int changes = (int) count("listing_change_log");

        as(operator(501), () -> {
            for (long enterpriseId : List.of(noneChosen, listed, delisted)) {
                for (ReviewConclusion conclusion : ReviewConclusion.values()) {
                    assertError(() -> fx.reviews.review(enterpriseId, conclusion, "原因"),
                            ListingErrorCode.LISTING_TRANSITION_NOT_ALLOWED);
                }
            }
            assertError(() -> fx.reviews.review(noRecord, ReviewConclusion.APPROVE, null),
                    ListingErrorCode.LISTING_NOT_FOUND);
            assertError(() -> fx.reviews.detail(noRecord), ListingErrorCode.LISTING_NOT_FOUND);
            assertError(() -> fx.reviews.delist(noRecord, "原因"), ListingErrorCode.LISTING_NOT_FOUND);
        });

        assertThat(fx.listing(noneChosen).status()).isEqualTo(ListingStatus.NOT_LISTED);
        assertThat(fx.listing(listed).status()).isEqualTo(ListingStatus.LISTED);
        assertThat(fx.listing(delisted).status()).isEqualTo(ListingStatus.DELISTED);
        assertThat(count("listing_change_log")).isEqualTo(changes);
    }

    @Test
    void 企业已经退出或者在退出冷静期_申请不能通过_可以不通过() {
        long exiting = fx.newAdmitted();
        fx.apply(exiting, ListingMode.REAL_NAME, null, steelProfile());
        fx.sectorStatus(exiting, SectorStatus.EXITING);
        long exited = fx.newAdmitted();
        fx.apply(exited, ListingMode.REAL_NAME, null, steelProfile());
        fx.sectorStatus(exited, SectorStatus.EXITED);
        long paused = fx.newAdmitted();
        fx.apply(paused, ListingMode.REAL_NAME, null, steelProfile());
        fx.sectorStatus(paused, SectorStatus.PAUSED);

        as(operator(501), () -> {
            assertError(() -> fx.reviews.review(exiting, ReviewConclusion.APPROVE, null),
                    ListingErrorCode.LISTING_ENTERPRISE_EXITED);
            assertError(() -> fx.reviews.review(exited, ReviewConclusion.APPROVE, null),
                    ListingErrorCode.LISTING_ENTERPRISE_EXITED);
        });
        assertThat(fx.listing(exiting).status()).isEqualTo(ListingStatus.PENDING);

        fx.review(exited, ReviewConclusion.REJECT, "企业已经退出板块");
        assertThat(fx.listing(exited).status()).isEqualTo(ListingStatus.NOT_LISTED);
        fx.review(paused, ReviewConclusion.APPROVE, null);
        assertThat(fx.listing(paused).status()).as("暂停的不拦").isEqualTo(ListingStatus.LISTED);
    }

    // ------------------------------------------------------------ 运营下架

    @Test
    void 运营下架_要写原因_已上架到已下架_名单清掉_写变更记录_留痕_不发通知() {
        long enterpriseId = fx.newListed();
        long buyer = fx.newBuyer("华东钢铁集团");
        as(downstreamAdmin(enterpriseId), () -> fx.service.changeMode(ListingMode.DESIGNATED, List.of(buyer), true));
        Listing before = fx.listing(enterpriseId);
        fx.notifications.clear();
        fx.published.clear();

        as(operator(501), () -> {
            assertError(() -> fx.reviews.delist(enterpriseId, null), ListingErrorCode.LISTING_REASON_REQUIRED);
            assertError(() -> fx.reviews.delist(enterpriseId, "  "), ListingErrorCode.LISTING_REASON_REQUIRED);
            assertError(() -> fx.reviews.delist(enterpriseId, "字".repeat(501)),
                    CommonErrorCode.INVALID_FIELD_FORMAT);
        });
        assertThat(fx.listing(enterpriseId)).isEqualTo(before);

        fx.clock.advance(Duration.ofDays(2));
        AtomicReference<Detail> detail = new AtomicReference<>();
        as(operator(502), () -> detail.set(fx.reviews.delist(enterpriseId, "画像与实际经营不符，核实后下架")));

        Listing listing = fx.listing(enterpriseId);
        assertThat(detail.get().view().listing()).isEqualTo(listing);
        assertThat(detail.get().canDelist()).isFalse();
        assertThat(listing.status()).isEqualTo(ListingStatus.DELISTED);
        assertThat(listing.mode()).isEqualTo(ListingMode.NONE);
        assertThat(listing.version()).isEqualTo(before.version() + 1);
        assertThat(listing.statusChangedAt()).isEqualTo(fx.now());
        assertThat(listing.delistReason()).isEqualTo(DelistReason.OPERATOR);
        assertThat(listing.delistNote()).isEqualTo("画像与实际经营不符，核实后下架");
        assertThat(listing.delistedAt()).isEqualTo(fx.now());
        assertThat(listing.profileVersion()).as("画像留着").isEqualTo(before.profileVersion());
        assertThat(fx.listings.targets(enterpriseId)).isEmpty();
        assertThat(fx.queries.listedFor(enterpriseId, buyer)).isFalse();

        ListingChange change = fx.changes(enterpriseId).get(0);
        assertThat(change.transition()).isEqualTo(ListingTransition.DELIST);
        assertThat(change.fromStatus()).isEqualTo(ListingStatus.LISTED);
        assertThat(change.toStatus()).isEqualTo(ListingStatus.DELISTED);
        assertThat(change.actorType()).isEqualTo(ListingActor.OPERATOR);
        assertThat(change.actorUserId()).isEqualTo(502L);
        assertThat(change.effectiveAt()).isEqualTo(fx.now());
        assertThat(change.summary()).isEqualTo("运营下架，从名录下架：画像与实际经营不符，核实后下架");
        assertThat(fx.published).containsExactly(change);
        assertThat(fx.notifications.published()).as("PRD 08 第 8 节没有运营下架的通知事件").isEmpty();
        InMemoryAuditLogger.Row audit = lastSuccess(AuditAction.LISTING_REVIEW);
        assertThat(audit.event().targetEnterpriseId()).isEqualTo(enterpriseId);
        assertThat(audit.event().reason()).isEqualTo("画像与实际经营不符，核实后下架");
        assertThat(fx.captured.last().after()).containsEntry("上架状态", "DELISTED");

        // 企业看得到原因，可以重新申请
        ListingView mine = fx.mine(enterpriseId);
        assertThat(mine.listing().delistNote()).isEqualTo("画像与实际经营不符，核实后下架");
        assertThat(fx.service.canApply(mine.listing())).isTrue();
    }

    @Test
    void 只有已上架的能下架_未上架_待审核_已下架的都报不允许() {
        long noneChosen = fx.newAdmitted();
        as(downstreamAdmin(noneChosen), () -> fx.service.changeMode(ListingMode.NONE, null, true));
        long pending = fx.newAdmitted();
        fx.apply(pending, ListingMode.REAL_NAME, null, steelProfile());
        long delisted = fx.newListed();
        as(operator(501), () -> fx.reviews.delist(delisted, "第一次下架"));
        long version = fx.listing(delisted).version();

        as(operator(501), () -> {
            for (long enterpriseId : List.of(noneChosen, pending, delisted)) {
                assertError(() -> fx.reviews.delist(enterpriseId, "原因"),
                        ListingErrorCode.LISTING_TRANSITION_NOT_ALLOWED);
            }
        });

        assertThat(fx.listing(pending).status()).isEqualTo(ListingStatus.PENDING);
        assertThat(fx.listing(delisted).version()).isEqualTo(version);
    }

    // ------------------------------------------------------------ 企业退出板块

    @Test
    void 企业退出板块_已上架的自动下架_记在系统名下_重复收到没有影响_冷静期里不下架() {
        long enterpriseId = fx.newListed();
        ListingExitListener listener = new ListingExitListener(fx.reviews);
        fx.published.clear();
        fx.notifications.clear();

        listener.onSectorStatusChanged(statusEvent(enterpriseId, SectorTransition.REQUEST_EXIT, SectorStatus.NORMAL,
                SectorStatus.EXITING));
        assertThat(fx.listing(enterpriseId).status()).as("退出冷静期里还在名录里").isEqualTo(ListingStatus.LISTED);

        fx.clock.advance(Duration.ofDays(30));
        listener.onSectorStatusChanged(statusEvent(enterpriseId, SectorTransition.COMPLETE_EXIT, SectorStatus.EXITING,
                SectorStatus.EXITED));

        Listing listing = fx.listing(enterpriseId);
        assertThat(listing.status()).isEqualTo(ListingStatus.DELISTED);
        assertThat(listing.delistReason()).isEqualTo(DelistReason.EXIT);
        assertThat(listing.delistNote()).isNull();
        assertThat(listing.delistedAt()).isEqualTo(fx.now());
        ListingChange change = fx.changes(enterpriseId).get(0);
        assertThat(change.transition()).isEqualTo(ListingTransition.DELIST);
        assertThat(change.actorType()).isEqualTo(ListingActor.SYSTEM);
        assertThat(change.actorUserId()).isNull();
        assertThat(change.summary()).isEqualTo("企业退出板块，从名录下架");
        assertThat(fx.published).containsExactly(change);
        assertThat(fx.notifications.published()).isEmpty();
        InMemoryAuditLogger.Row audit = lastSuccess(AuditAction.LISTING_REVIEW);
        assertThat(audit.actor().name()).isEqualTo(ListingReviewService.TASK_EXIT_DELIST);
        assertThat(audit.actor().userId()).isNull();
        assertThat(audit.event().targetEnterpriseId()).isEqualTo(enterpriseId);

        // 重复收到：什么都不写
        long version = listing.version();
        listener.onSectorStatusChanged(statusEvent(enterpriseId, SectorTransition.COMPLETE_EXIT, SectorStatus.EXITING,
                SectorStatus.EXITED));
        assertThat(fx.listing(enterpriseId).version()).isEqualTo(version);
        assertThat(fx.changes(enterpriseId)).hasSize(3);
    }

    @Test
    void 企业退出板块_没有上架记录_待审核_已下架的都不动() {
        long noRecord = fx.newAdmitted();
        long pending = fx.newAdmitted();
        fx.apply(pending, ListingMode.REAL_NAME, null, steelProfile());
        long delisted = fx.newListed();
        as(downstreamAdmin(delisted), () -> fx.service.changeMode(ListingMode.NONE, null, true));
        int audits = fx.audit.rows().size();

        assertThat(fx.reviews.delistOnExit(noRecord)).isFalse();
        assertThat(fx.reviews.delistOnExit(pending)).isFalse();
        assertThat(fx.reviews.delistOnExit(delisted)).isFalse();

        assertThat(fx.listings.find(noRecord)).isEmpty();
        assertThat(fx.listing(pending).status()).isEqualTo(ListingStatus.PENDING);
        assertThat(fx.listing(delisted).delistReason()).isEqualTo(DelistReason.ENTERPRISE);
        assertThat(fx.audit.rows()).hasSize(audits);
    }

    // ------------------------------------------------------------ 列表、详情

    @Test
    void 列表_按状态看是按进入状态的时间从新到旧_翻页不重不漏_带企业名称和画像_待审核的带的是等审核的那一版() {
        List<Long> pendingIds = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            long enterpriseId = fx.newAdmitted();
            fx.apply(enterpriseId, ListingMode.REAL_NAME, null, steelProfile());
            pendingIds.add(0, enterpriseId);
            if (i != 2) {
                fx.clock.advance(Duration.ofMinutes(1));
            }
        }
        // 第 3、第 4 家是同一时刻申请的：按企业标识从大到小
        long listed = fx.newListed(STEEL, STEEL_2);

        List<Item> pending = pages(ListingStatus.PENDING, 2);

        assertThat(pending).extracting(item -> item.listing().enterpriseId()).containsExactlyElementsOf(pendingIds);
        assertThat(pending).allSatisfy(item -> {
            assertThat(item.enterpriseName()).isEqualTo(ListingFixture.nameOf(item.listing().enterpriseId()));
            assertThat(item.profile().profile().version()).isEqualTo(1);
            assertThat(item.profile().profile().state()).isEqualTo(ProfileState.PENDING);
            assertThat(item.profile().region().cityName()).isEqualTo("无锡市");
        });

        List<Item> listedItems = pages(ListingStatus.LISTED, 2);
        assertThat(listedItems).extracting(item -> item.listing().enterpriseId()).containsExactly(listed);
        assertThat(listedItems.get(0).profile().profile().state()).isEqualTo(ProfileState.EFFECTIVE);
        assertThat(listedItems.get(0).profile().categories()).extracting(ListingView.CategoryView::name)
                .containsExactly("建筑钢材", "中厚板");
        assertThat(pages(ListingStatus.DELISTED, 2)).isEmpty();

        List<Item> all = pages(null, 4);
        List<Long> expected = new ArrayList<>(pendingIds);
        expected.add(listed);
        expected.sort((a, b) -> Long.compare(b, a));
        assertThat(all).extracting(item -> item.listing().enterpriseId()).as("不分状态：按企业标识从大到小")
                .containsExactlyElementsOf(expected);

        as(operator(501), () -> {
            assertThatThrownBy(() -> fx.reviews.page(null, null, 0)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> fx.reviews.page(null, null, ListingReviewService.MAX_PAGE_SIZE + 1))
                    .isInstanceOf(IllegalArgumentException.class);
        });
    }

    @Test
    void 详情_待审核的能审核不能下架_已上架的反过来_查看留痕_变更记录翻得到() {
        long enterpriseId = fx.newAdmitted();
        fx.apply(enterpriseId, ListingMode.ANONYMOUS, null, steelProfile());

        as(operator(501), () -> {
            Detail pending = fx.reviews.detail(enterpriseId);
            assertThat(pending.canReview()).isTrue();
            assertThat(pending.canDelist()).isFalse();
            assertThat(pending.view().pendingProfile().profile().version()).isEqualTo(1);
            assertThat(pending.view().profile()).isNull();
        });
        fx.review(enterpriseId, ReviewConclusion.APPROVE, null);
        as(platform(900, Role.OP_SUPER), () -> {
            Detail listed = fx.reviews.detail(enterpriseId);
            assertThat(listed.canReview()).isFalse();
            assertThat(listed.canDelist()).isTrue();
            assertThat(fx.reviews.changes(enterpriseId, null, 10).items()).extracting(ListingChange::transition)
                    .containsExactly(ListingTransition.APPROVE, ListingTransition.APPLY);
        });

        List<InMemoryAuditLogger.Row> queries = succeeded(AuditAction.DATA_QUERY);
        assertThat(queries).hasSize(2);
        assertThat(queries).allMatch(row -> row.event().targetEnterpriseId() == enterpriseId
                && row.event().summary().equals("查看下游企业的上架情况和画像"));
    }

    // ------------------------------------------------------------ 权限

    @Test
    void 权限_只有运营和超级管理员进得来_别的平台角色_企业的人都进不来() {
        long enterpriseId = fx.newAdmitted();
        fx.apply(enterpriseId, ListingMode.REAL_NAME, null, steelProfile());
        Listing before = fx.listing(enterpriseId);

        for (var user : List.of(platform(601, Role.OP_MASTER), platform(602, Role.OP_QUALITY),
                platform(603, Role.OP_FINANCE), platform(604, Role.OP_AUDITOR), downstreamAdmin(enterpriseId),
                upstreamAdmin(enterpriseId))) {
            as(user, () -> {
                assertError(() -> fx.reviews.page(null, null, 10), CommonErrorCode.FORBIDDEN);
                assertError(() -> fx.reviews.detail(enterpriseId), CommonErrorCode.FORBIDDEN);
                assertError(() -> fx.reviews.changes(enterpriseId, null, 10), CommonErrorCode.FORBIDDEN);
                assertError(() -> fx.reviews.anonymousCodes(enterpriseId, null, 10), CommonErrorCode.FORBIDDEN);
                assertError(() -> fx.reviews.review(enterpriseId, ReviewConclusion.APPROVE, null),
                        CommonErrorCode.FORBIDDEN);
                assertError(() -> fx.reviews.delist(enterpriseId, "原因"), CommonErrorCode.FORBIDDEN);
            });
        }

        assertThat(fx.listing(enterpriseId)).isEqualTo(before);
        assertThat(fx.audit.of(AuditAction.DATA_QUERY)).isEmpty();
    }

    // ------------------------------------------------------------ 并发

    @Test
    void 八个人同时审核同一份申请_只有一个成功_编号一个购买主体只有一个() throws Exception {
        long enterpriseId = fx.newAdmitted();
        long buyerA = fx.newBuyer("华东钢铁集团");
        long buyerB = fx.newBuyer("北方特钢");
        fx.apply(enterpriseId, ListingMode.ANONYMOUS, null, steelProfile());
        fx.notifications.clear();

        List<Object> results = ListingServiceIT.concurrently(8, () -> {
            AtomicReference<Detail> detail = new AtomicReference<>();
            as(operator(501), () -> detail.set(fx.reviews.review(enterpriseId, ReviewConclusion.APPROVE, null)));
            return detail.get();
        });

        assertThat(results).filteredOn(result -> result instanceof Detail).hasSize(1);
        assertThat(results).filteredOn(result -> result instanceof ErrorCode).hasSize(7).allMatch(
                code -> code == ListingErrorCode.LISTING_STATUS_CONFLICT
                        || code == ListingErrorCode.LISTING_TRANSITION_NOT_ALLOWED);
        assertThat(fx.listing(enterpriseId).version()).isEqualTo(2);
        assertThat(fx.changes(enterpriseId)).hasSize(2);
        assertThat(fx.notifications.of(NotifyEvent.DN_ADMISSION_REVIEW_RESULT)).hasSize(1);
        assertThat(count("listing_anonymous_code")).isEqualTo(2);
        assertThat(fx.codes.find(enterpriseId, buyerA)).isPresent();
        assertThat(fx.codes.find(enterpriseId, buyerB)).isPresent();
        assertThat(fx.queries.declaredAt(enterpriseId, fx.now())).hasSize(1);
    }

    @Test
    void 运营下架和企业退出同时发生_只下架一次() throws Exception {
        long enterpriseId = fx.newListed();

        List<Object> results = ListingServiceIT.concurrently(6, new Callable<>() {
            private final AtomicInteger turn = new AtomicInteger();

            @Override
            public Object call() {
                if (turn.getAndIncrement() % 2 == 0) {
                    return fx.reviews.delistOnExit(enterpriseId);
                }
                AtomicReference<Detail> detail = new AtomicReference<>();
                as(operator(501), () -> detail.set(fx.reviews.delist(enterpriseId, "同时下架")));
                return detail.get();
            }
        });

        long done = results.stream().filter(result -> result instanceof Detail || Boolean.TRUE.equals(result)).count();
        assertThat(done).isEqualTo(1);
        assertThat(fx.listing(enterpriseId).status()).isEqualTo(ListingStatus.DELISTED);
        assertThat(fx.changes(enterpriseId)).hasSize(3);
    }

    // ------------------------------------------------------------ 辅助

    private List<Item> pages(ListingStatus status, int pageSize) {
        List<Item> seen = new ArrayList<>();
        as(operator(501), () -> {
            String cursor = null;
            do {
                KeysetPage<Item> page = fx.reviews.page(status, cursor, pageSize);
                assertThat(page.items().size()).isLessThanOrEqualTo(pageSize);
                seen.addAll(page.items());
                cursor = page.nextCursor();
            } while (cursor != null);
        });
        return seen;
    }

    private List<InMemoryAuditLogger.Row> succeeded(AuditAction action) {
        return fx.audit.of(action).stream().filter(row -> row.outcome() == AuditOutcome.SUCCESS).toList();
    }

    private InMemoryAuditLogger.Row lastSuccess(AuditAction action) {
        List<InMemoryAuditLogger.Row> rows = succeeded(action);
        assertThat(rows).isNotEmpty();
        return rows.get(rows.size() - 1);
    }

    private SectorStatusChangedEvent statusEvent(long enterpriseId, SectorTransition transition, SectorStatus from,
            SectorStatus to) {
        return new SectorStatusChangedEvent(1L, enterpriseId, transition, from, to, 2L, fx.now(),
                StatusActorType.SYSTEM, null, null);
    }

    private long count(String table) {
        Long count = db.admin().queryForObject("SELECT COUNT(*) FROM " + db.table(table), Long.class);
        return count == null ? 0 : count;
    }
}
