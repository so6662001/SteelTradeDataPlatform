package com.sdp.enterprise.listing;

import static com.sdp.enterprise.EnterpriseTestKit.as;
import static com.sdp.enterprise.EnterpriseTestKit.assertError;
import static com.sdp.enterprise.EnterpriseTestKit.downstream;
import static com.sdp.enterprise.EnterpriseTestKit.downstreamAdmin;
import static com.sdp.enterprise.EnterpriseTestKit.operator;
import static com.sdp.enterprise.EnterpriseTestKit.upstreamAdmin;
import static com.sdp.enterprise.listing.ListingFixture.BAND_LOW;
import static com.sdp.enterprise.listing.ListingFixture.BAND_MID;
import static com.sdp.enterprise.listing.ListingFixture.BRAND;
import static com.sdp.enterprise.listing.ListingFixture.CITY;
import static com.sdp.enterprise.listing.ListingFixture.CITY_2;
import static com.sdp.enterprise.listing.ListingFixture.NON_STEEL;
import static com.sdp.enterprise.listing.ListingFixture.REFUSED;
import static com.sdp.enterprise.listing.ListingFixture.STEEL;
import static com.sdp.enterprise.listing.ListingFixture.STEEL_2;
import static com.sdp.enterprise.listing.ListingFixture.STEEL_3;
import static com.sdp.enterprise.listing.ListingFixture.declared;
import static com.sdp.enterprise.listing.ListingFixture.mixedProfile;
import static com.sdp.enterprise.listing.ListingFixture.steelProfile;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.auth.Role;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCode;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.common.paging.KeysetPage;
import com.sdp.enterprise.EnterpriseTestKit.CapturingAudit;
import com.sdp.enterprise.admission.DeclaredCategory;
import com.sdp.enterprise.listing.ListingRegionLookup.RegionFacts;
import com.sdp.enterprise.status.SectorStatus;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 下游企业自己管上架方式和画像，在真的 TiDB 上：申请上架、换上架方式、改为不上架、重新申请、改画像（SM-05 里企业触发的四条转换）
 * 和各自不允许的情况；经营大类增加即生效、去掉的下一周期才失效（DN-129）；权限、通知、留痕、变更记录、并发。
 * 表是照迁移脚本建的临时表（it_lst_svc_ 开头），读写用业务后台服务的真实账号。
 */
@SdpIntegrationTest
class ListingServiceIT {

    private static ListingItDb db;

    private ListingFixture fx;

    @BeforeAll
    static void createTables() {
        db = ListingItDb.create("it_lst_svc_");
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

    // ------------------------------------------------------------ 还没有上架记录

    @Test
    void 没有选过上架方式的企业_是未上架_准入通过了就可以申请() {
        long enterpriseId = fx.newAdmitted();

        ListingView view = fx.mine(enterpriseId);

        assertThat(view.listing().status()).isEqualTo(ListingStatus.NOT_LISTED);
        assertThat(view.listing().stored()).isFalse();
        assertThat(view.listing().mode()).isEqualTo(ListingMode.NONE);
        assertThat(view.profile()).isNull();
        assertThat(view.pendingProfile()).isNull();
        assertThat(view.targets()).isEmpty();
        assertThat(view.anonymousMask()).isNull();
        assertThat(fx.service.canApply(view.listing())).isTrue();
        assertThat(fx.listings.find(enterpriseId)).as("只是看，不写库").isEmpty();
    }

    // ------------------------------------------------------------ 申请上架

    @Test
    void 申请上架_实名_进入待审核_画像随申请等审核_写变更记录_通知运营_留痕() {
        long enterpriseId = fx.newAdmitted(STEEL, STEEL_2);

        ListingView view = fx.apply(enterpriseId, ListingMode.REAL_NAME, null, steelProfile(STEEL, STEEL_2));

        Listing listing = fx.listing(enterpriseId);
        assertThat(view.listing()).isEqualTo(listing);
        assertThat(listing.status()).isEqualTo(ListingStatus.PENDING);
        assertThat(listing.version()).isEqualTo(1);
        assertThat(listing.statusChangedAt()).isEqualTo(fx.now());
        assertThat(listing.mode()).as("审核通过以前上架方式还没有生效").isEqualTo(ListingMode.NONE);
        assertThat(listing.requestedMode()).isEqualTo(ListingMode.REAL_NAME);
        assertThat(listing.profileVersion()).isZero();
        assertThat(listing.pendingProfileVersion()).isEqualTo(1);
        assertThat(listing.latestProfileVersion()).isEqualTo(1);
        assertThat(listing.appliedBy()).isEqualTo(enterpriseId * 10 + 1);
        assertThat(listing.appliedAt()).isEqualTo(fx.now());

        ListingProfile profile = fx.listings.findProfile(enterpriseId, 1).orElseThrow();
        assertThat(profile.state()).isEqualTo(ProfileState.PENDING);
        assertThat(profile.provinceCode()).isEqualTo("320000");
        assertThat(profile.cityCode()).isEqualTo(CITY);
        assertThat(profile.categoryCodes()).containsExactly(STEEL, STEEL_2);
        assertThat(profile.mainCategoryCode()).isEqualTo(STEEL);
        assertThat(profile.steelScaleBand()).isEqualTo(SteelScaleBand.FROM_5_TO_20);
        assertThat(profile.nonSteelBand()).isNull();
        assertThat(profile.coverage()).isEqualTo(ListingCoverage.FULL);
        assertThat(profile.confirmedBy()).isEqualTo(enterpriseId * 10 + 1);
        assertThat(profile.confirmedByName()).isEqualTo("下游企业管理员");
        assertThat(profile.confirmedAt()).isEqualTo(fx.now());
        assertThat(profile.effectiveAt()).isNull();

        assertThat(view.pendingProfile().profile()).isEqualTo(profile);
        assertThat(view.pendingProfile().region().cityName()).isEqualTo("无锡市");
        assertThat(view.pendingProfile().region().provinceName()).isEqualTo("江苏省");
        assertThat(view.pendingProfile().region().area()).isEqualTo("华东");
        assertThat(view.pendingProfile().categories().stream().map(ListingView.CategoryView::name).toList())
                .containsExactly("建筑钢材", "中厚板");
        assertThat(view.profile()).isNull();
        assertThat(view.anonymousMask()).isNull();
        assertThat(fx.service.canApply(listing)).isFalse();

        assertThat(fx.queries.declaredAt(enterpriseId, fx.now())).as("审核通过以前，申报还是准入时的").extracting(
                CategoryDeclaration::version).containsOnly(0);
        assertThat(count("listing_category_declaration")).isZero();
        assertThat(count("listing_anonymous_code")).isZero();

        List<ListingChange> changes = fx.changes(enterpriseId);
        assertThat(changes).hasSize(1);
        ListingChange change = changes.get(0);
        assertThat(change.type()).isEqualTo(ListingChangeType.STATUS);
        assertThat(change.transition()).isEqualTo(ListingTransition.APPLY);
        assertThat(change.fromStatus()).isEqualTo(ListingStatus.NOT_LISTED);
        assertThat(change.toStatus()).isEqualTo(ListingStatus.PENDING);
        assertThat(change.profileVersion()).isEqualTo(1);
        assertThat(change.effectiveAt()).as("等审核，还没有对厂家生效").isNull();
        assertThat(change.actorType()).isEqualTo(ListingActor.ENTERPRISE);
        assertThat(change.actorUserId()).isEqualTo(enterpriseId * 10 + 1);
        assertThat(change.actorName()).isEqualTo("下游企业管理员");
        assertThat(change.summary()).contains("实名上架").contains("画像第 1 版");
        assertThat(change.visibilityChanged()).isFalse();
        assertThat(fx.published).containsExactly(change);

        assertThat(fx.notifications.published()).hasSize(1);
        NotificationRequest notice = fx.notifications.published().get(0);
        assertThat(notice.event()).isEqualTo(NotifyEvent.OP_PENDING_REVIEW);
        assertThat(notice.variables()).containsEntry("item", "上架");
        assertThat(notice.dedupKey()).isEqualTo("listing-" + enterpriseId + "-pending-1");

        assertThat(fx.succeeded(AuditAction.LISTING_CHANGE)).isEqualTo(1);
        CapturingAudit.Values values = fx.captured.last();
        assertThat(values.before()).isEmpty();
        assertThat(values.after()).containsEntry("上架状态", "PENDING").containsEntry("申请的上架方式", "REAL_NAME")
                .containsEntry("主营大类", STEEL).containsEntry("所在地", CITY);
    }

    @Test
    void 申请上架_只对指定厂家可见_名单一起存_去掉重复() {
        long enterpriseId = fx.newAdmitted();
        long buyerA = fx.newBuyer("华东钢铁集团");
        long buyerB = fx.newBuyer("北方特钢");

        ListingView view = fx.apply(enterpriseId, ListingMode.DESIGNATED, List.of(buyerB, buyerA, buyerB),
                steelProfile());

        assertThat(view.listing().requestedMode()).isEqualTo(ListingMode.DESIGNATED);
        assertThat(fx.listings.targets(enterpriseId)).containsExactlyInAnyOrder(buyerA, buyerB);
        assertThat(view.targets().stream().map(buyer -> buyer.name()).toList()).containsExactly("华东钢铁集团",
                "北方特钢");
        assertThat(fx.changes(enterpriseId).get(0).summary()).contains("只对指定厂家可见（2 家）");
        assertThat(fx.captured.last().after()).containsEntry("指定厂家家数", "2");
        assertThat(fx.queries.listedFor(enterpriseId, buyerA)).as("还没有审核通过，谁都看不到").isFalse();
    }

    @Test
    void 申请上架_名单里有不存在的或者已经归并掉的购买主体_拒绝_什么都不写() {
        long enterpriseId = fx.newAdmitted();
        long active = fx.newBuyer("华东钢铁集团");
        long merged = fx.newBuyer("被归并的厂家", "MERGED");

        applyError(enterpriseId, ListingMode.DESIGNATED, List.of(active, 95_259_999L), steelProfile(),
                ListingErrorCode.LISTING_TARGET_INVALID);
        applyError(enterpriseId, ListingMode.DESIGNATED, List.of(active, merged), steelProfile(),
                ListingErrorCode.LISTING_TARGET_INVALID);
        applyError(enterpriseId, ListingMode.DESIGNATED, List.of(), steelProfile(),
                ListingErrorCode.LISTING_TARGET_INVALID);
        applyError(enterpriseId, ListingMode.REAL_NAME, List.of(active), steelProfile(),
                ListingErrorCode.LISTING_TARGET_INVALID);

        assertNothingWritten(enterpriseId);
    }

    @Test
    void 申请上架_两个确认框有一个没勾_拒绝() {
        long enterpriseId = fx.newAdmitted();

        as(downstreamAdmin(enterpriseId), () -> {
            assertError(() -> fx.service.apply(ListingMode.REAL_NAME, null, steelProfile(), false, true),
                    ListingErrorCode.LISTING_CONFIRM_REQUIRED);
            assertError(() -> fx.service.apply(ListingMode.REAL_NAME, null, steelProfile(), true, false),
                    ListingErrorCode.LISTING_CONFIRM_REQUIRED);
        });
        assertNothingWritten(enterpriseId);
    }

    @Test
    void 申请上架_选不上架或者没选方式_拒绝() {
        long enterpriseId = fx.newAdmitted();

        applyError(enterpriseId, ListingMode.NONE, null, steelProfile(), ListingErrorCode.LISTING_MODE_INVALID);
        applyError(enterpriseId, null, null, steelProfile(), ListingErrorCode.LISTING_MODE_INVALID);
        assertNothingWritten(enterpriseId);
    }

    @Test
    void 申请上架_准入还没有通过_拒绝() {
        long noAdmission = fx.newEnterprise();
        long pendingAdmission = fx.newEnterprise();
        fx.admit(pendingAdmission, "PENDING", STEEL);
        long returned = fx.newEnterprise();
        fx.admit(returned, "RETURNED", STEEL);

        for (long enterpriseId : List.of(noAdmission, pendingAdmission, returned)) {
            applyError(enterpriseId, ListingMode.REAL_NAME, null, steelProfile(),
                    ListingErrorCode.LISTING_ADMISSION_REQUIRED);
            assertThat(fx.service.canApply(fx.mine(enterpriseId).listing())).isFalse();
            assertNothingWritten(enterpriseId);
        }
    }

    @Test
    void 申请上架_企业在退出冷静期或者已经退出_拒绝_暂停的不拦() {
        long exiting = fx.newAdmitted();
        fx.sectorStatus(exiting, SectorStatus.EXITING);
        long exited = fx.newAdmitted();
        fx.sectorStatus(exited, SectorStatus.EXITED);
        long paused = fx.newAdmitted();
        fx.sectorStatus(paused, SectorStatus.PAUSED);
        long onboarding = fx.newAdmitted();
        fx.sectorStatus(onboarding, SectorStatus.ONBOARDING);

        applyError(exiting, ListingMode.REAL_NAME, null, steelProfile(), ListingErrorCode.LISTING_ENTERPRISE_EXITED);
        applyError(exited, ListingMode.REAL_NAME, null, steelProfile(), ListingErrorCode.LISTING_ENTERPRISE_EXITED);
        assertThat(fx.service.canApply(fx.mine(exited).listing())).isFalse();
        assertNothingWritten(exiting);
        assertNothingWritten(exited);

        assertThat(fx.apply(paused, ListingMode.REAL_NAME, null, steelProfile()).listing().status())
                .isEqualTo(ListingStatus.PENDING);
        assertThat(fx.apply(onboarding, ListingMode.REAL_NAME, null, steelProfile()).listing().status())
                .isEqualTo(ListingStatus.PENDING);
    }

    @Test
    void 待审核和已上架的不能再申请() {
        long pending = fx.newAdmitted();
        fx.apply(pending, ListingMode.REAL_NAME, null, steelProfile());
        long listed = fx.newListed();

        applyError(pending, ListingMode.ANONYMOUS, null, steelProfile(),
                ListingErrorCode.LISTING_TRANSITION_NOT_ALLOWED);
        applyError(listed, ListingMode.ANONYMOUS, null, steelProfile(),
                ListingErrorCode.LISTING_TRANSITION_NOT_ALLOWED);

        assertThat(fx.listing(pending).version()).isEqualTo(1);
        assertThat(fx.listing(pending).requestedMode()).isEqualTo(ListingMode.REAL_NAME);
        assertThat(fx.listing(listed).mode()).isEqualTo(ListingMode.REAL_NAME);
    }

    @Test
    void 申请上架_画像填得不对_各报各的错误码_什么都不写() {
        long enterpriseId = fx.newAdmitted();

        // 经营大类：不在受理范围内、没有、不存在
        applyError(enterpriseId, profile(CITY, declared(STEEL, REFUSED), SteelScaleBand.BELOW_5, null),
                ListingErrorCode.LISTING_CATEGORY_INVALID);
        applyError(enterpriseId, profile(CITY, List.of(), SteelScaleBand.BELOW_5, null),
                ListingErrorCode.LISTING_CATEGORY_INVALID);
        applyError(enterpriseId, profile(CITY, declared("NO_SUCH"), SteelScaleBand.BELOW_5, null),
                ListingErrorCode.LISTING_CATEGORY_INVALID);
        // 主营大类：没有标、标了两个
        applyError(enterpriseId, profile(CITY, List.of(new DeclaredCategory(STEEL, false)), SteelScaleBand.BELOW_5,
                null), ListingErrorCode.LISTING_MAIN_CATEGORY_INVALID);
        applyError(enterpriseId, profile(CITY, List.of(new DeclaredCategory(STEEL, true),
                new DeclaredCategory(STEEL_2, true)), SteelScaleBand.BELOW_5, null),
                ListingErrorCode.LISTING_MAIN_CATEGORY_INVALID);
        // 规模档：钢材没填、非钢材没填、非钢材的档不是现行的
        applyError(enterpriseId, profile(CITY, declared(STEEL), null, null),
                ListingErrorCode.LISTING_SCALE_BAND_INVALID);
        applyError(enterpriseId, profile(CITY, declared(STEEL, NON_STEEL), SteelScaleBand.BELOW_5, null),
                ListingErrorCode.LISTING_SCALE_BAND_INVALID);
        applyError(enterpriseId, profile(CITY, declared(NON_STEEL), null, new NonSteelBand(0, 800)),
                ListingErrorCode.LISTING_SCALE_BAND_INVALID);
        // 所在地：没填、填的是省、不存在
        applyError(enterpriseId, profile(null, declared(STEEL), SteelScaleBand.BELOW_5, null),
                ListingErrorCode.LISTING_REGION_INVALID);
        applyError(enterpriseId, profile("320000", declared(STEEL), SteelScaleBand.BELOW_5, null),
                ListingErrorCode.LISTING_REGION_INVALID);
        applyError(enterpriseId, profile("999900", declared(STEEL), SteelScaleBand.BELOW_5, null),
                ListingErrorCode.LISTING_REGION_INVALID);
        // 代理品牌：不存在、停用
        applyError(enterpriseId, new ProfileSubmission(CITY, declared(STEEL), List.of("BR_NO_SUCH"),
                SteelScaleBand.BELOW_5, null, ListingCoverage.FULL), ListingErrorCode.LISTING_BRAND_INVALID);
        applyError(enterpriseId, new ProfileSubmission(CITY, declared(STEEL), List.of("BR_OFF"),
                SteelScaleBand.BELOW_5, null, ListingCoverage.FULL), ListingErrorCode.LISTING_BRAND_INVALID);
        // 数据覆盖声明没填、画像整个没给
        applyError(enterpriseId, new ProfileSubmission(CITY, declared(STEEL), List.of(), SteelScaleBand.BELOW_5,
                null, null), CommonErrorCode.REQUIRED_FIELD_MISSING);
        applyError(enterpriseId, ListingMode.REAL_NAME, null, null, CommonErrorCode.REQUIRED_FIELD_MISSING);

        assertNothingWritten(enterpriseId);
        assertThat(fx.audit.rows()).as("内容不对在留痕之前就拒绝了").isEmpty();
    }

    @Test
    void 申请上架_钢材和非钢材都经营_两项规模档分开存_代理品牌带名称() {
        long enterpriseId = fx.newAdmitted(STEEL, NON_STEEL);

        ListingView view = fx.apply(enterpriseId, ListingMode.ANONYMOUS, null, mixedProfile());

        ListingProfile profile = view.pendingProfile().profile();
        assertThat(profile.steelScaleBand()).isEqualTo(SteelScaleBand.FROM_5_TO_20);
        assertThat(profile.nonSteelBand()).isEqualTo(BAND_MID);
        assertThat(profile.brandCodes()).containsExactly(BRAND);
        assertThat(profile.coverage()).isEqualTo(ListingCoverage.MAIN_CATEGORY);
        assertThat(view.pendingProfile().brands().get(0).name()).isEqualTo("沙钢");
        assertThat(view.pendingProfile().nonSteelBand()).isEqualTo(BAND_MID);
        assertThat(view.pendingProfile().nonSteelBandCurrent()).isTrue();
        assertThat(view.pendingProfile().categories()).extracting(ListingView.CategoryView::steel)
                .containsExactly(true, false);
        assertThat(fx.captured.last().after()).containsEntry("规模档（非钢材）", "500–2000 万元");
    }

    @Test
    void 是否提供价格数据_跟着价格上传开关走_不由企业填_只经营非钢材的没有这一项() {
        long open = fx.newAdmitted();
        fx.providesPrice.set(true);
        assertThat(fx.apply(open, ListingMode.REAL_NAME, null, steelProfile()).pendingProfile().profile()
                .providesPrice()).isTrue();

        long closed = fx.newAdmitted();
        fx.providesPrice.set(false);
        assertThat(fx.apply(closed, ListingMode.REAL_NAME, null, steelProfile()).pendingProfile().profile()
                .providesPrice()).isFalse();

        long unknown = fx.newAdmitted();
        fx.providesPrice.set(null);
        assertThat(fx.apply(unknown, ListingMode.REAL_NAME, null, steelProfile()).pendingProfile().profile()
                .providesPrice()).as("价格上传开关还没有接进来").isNull();

        long nonSteelOnly = fx.newAdmitted(NON_STEEL);
        fx.providesPrice.set(true);
        assertThat(fx.apply(nonSteelOnly, ListingMode.REAL_NAME, null, new ProfileSubmission(CITY,
                declared(NON_STEEL), List.of(), null, BAND_LOW, ListingCoverage.FULL)).pendingProfile().profile()
                .providesPrice()).as("价格只有钢材有").isNull();
    }

    @Test
    void 申请上架_画像写不进去_上架记录和名单也不留() {
        long enterpriseId = fx.newAdmitted();
        long buyer = fx.newBuyer("华东钢铁集团");
        // 先占住第 1 版画像的主键，让事务里写画像那一步失败
        db.admin().update("INSERT INTO " + db.table("listing_profile_version") + " (enterprise_id, version, state, "
                + "province_code, city_code, category_codes, brand_codes, coverage, confirmed_by, confirmed_by_name, "
                + "confirmed_at, created_at, updated_at) VALUES (?, 1, 'REJECTED', '320000', '320200', "
                + "'CONSTRUCTION_STEEL', '', 'FULL', 1, 'x', ?, ?, ?)", enterpriseId, fx.now(), fx.now(), fx.now());

        as(downstreamAdmin(enterpriseId), () -> assertThatThrownBy(() -> fx.service.apply(ListingMode.DESIGNATED,
                List.of(buyer), steelProfile(), true, true)).isNotInstanceOf(BizException.class));

        assertThat(fx.listings.find(enterpriseId)).isEmpty();
        assertThat(fx.listings.targets(enterpriseId)).isEmpty();
        assertThat(fx.changes(enterpriseId)).isEmpty();
        assertThat(fx.published).isEmpty();
    }

    // ------------------------------------------------------------ 没有上架时选“不上架”

    @Test
    void 未上架的企业选不上架_只记下选择_状态不变_再选一次什么都不写() {
        long enterpriseId = fx.newAdmitted();

        ListingView view = changeMode(enterpriseId, ListingMode.NONE, null);

        Listing listing = fx.listing(enterpriseId);
        assertThat(view.listing()).isEqualTo(listing);
        assertThat(listing.status()).isEqualTo(ListingStatus.NOT_LISTED);
        assertThat(listing.mode()).isEqualTo(ListingMode.NONE);
        assertThat(listing.version()).isEqualTo(1);
        List<ListingChange> changes = fx.changes(enterpriseId);
        assertThat(changes).hasSize(1);
        assertThat(changes.get(0).type()).isEqualTo(ListingChangeType.MODE);
        assertThat(changes.get(0).transition()).as("没有走 SM-05 的任何一条转换").isNull();
        assertThat(changes.get(0).fromStatus()).isEqualTo(ListingStatus.NOT_LISTED);
        assertThat(changes.get(0).toStatus()).isEqualTo(ListingStatus.NOT_LISTED);
        assertThat(fx.notifications.published()).isEmpty();
        assertThat(fx.service.canApply(listing)).as("选了不上架以后还可以改主意").isTrue();

        changeMode(enterpriseId, ListingMode.NONE, null);
        assertThat(fx.listing(enterpriseId).version()).isEqualTo(1);
        assertThat(fx.changes(enterpriseId)).hasSize(1);
        assertThat(fx.succeeded(AuditAction.LISTING_CHANGE)).isEqualTo(1);
    }

    @Test
    void 没有上架的企业不能直接换成在名录里的方式_要走申请上架() {
        long enterpriseId = fx.newAdmitted();

        changeModeError(enterpriseId, ListingMode.REAL_NAME, null, ListingErrorCode.LISTING_MODE_INVALID);
        changeModeError(enterpriseId, ListingMode.ANONYMOUS, null, ListingErrorCode.LISTING_MODE_INVALID);
        changeModeError(enterpriseId, null, null, ListingErrorCode.LISTING_MODE_INVALID);
        assertNothingWritten(enterpriseId);
    }

    @Test
    void 待审核期间不能换上架方式_也不能改为不上架() {
        long enterpriseId = fx.newAdmitted();
        fx.apply(enterpriseId, ListingMode.REAL_NAME, null, steelProfile());

        changeModeError(enterpriseId, ListingMode.ANONYMOUS, null, ListingErrorCode.LISTING_TRANSITION_NOT_ALLOWED);
        changeModeError(enterpriseId, ListingMode.NONE, null, ListingErrorCode.LISTING_TRANSITION_NOT_ALLOWED);

        assertThat(fx.listing(enterpriseId).version()).isEqualTo(1);
    }

    @Test
    void 换上架方式_影响确认框没勾_拒绝() {
        long enterpriseId = fx.newListed();

        as(downstreamAdmin(enterpriseId), () -> assertError(
                () -> fx.service.changeMode(ListingMode.ANONYMOUS, null, false),
                ListingErrorCode.LISTING_CONFIRM_REQUIRED));
        assertThat(fx.listing(enterpriseId).mode()).isEqualTo(ListingMode.REAL_NAME);
    }

    // ------------------------------------------------------------ 已上架：换方式

    @Test
    void 已上架_换成匿名_立即生效_不再审核_状态和进入状态的时间不变() {
        long enterpriseId = fx.newListed();
        Listing before = fx.listing(enterpriseId);
        fx.notifications.clear();
        fx.published.clear();
        fx.clock.advance(Duration.ofHours(2));

        ListingView view = changeMode(enterpriseId, ListingMode.ANONYMOUS, null);

        Listing after = fx.listing(enterpriseId);
        assertThat(view.listing()).isEqualTo(after);
        assertThat(after.status()).isEqualTo(ListingStatus.LISTED);
        assertThat(after.mode()).isEqualTo(ListingMode.ANONYMOUS);
        assertThat(after.version()).isEqualTo(before.version() + 1);
        assertThat(after.statusChangedAt()).as("状态没有变").isEqualTo(before.statusChangedAt());
        assertThat(after.profileVersion()).isEqualTo(before.profileVersion());
        ListingChange change = fx.changes(enterpriseId).get(0);
        assertThat(change.type()).isEqualTo(ListingChangeType.MODE);
        assertThat(change.transition()).isEqualTo(ListingTransition.CHANGE);
        assertThat(change.effectiveAt()).isEqualTo(fx.now());
        assertThat(change.summary()).isEqualTo("上架方式：实名上架 → 匿名带编号");
        assertThat(change.visibilityChanged()).isTrue();
        assertThat(fx.published).containsExactly(change);
        assertThat(fx.notifications.published()).as("立即生效，不用通知运营审核").isEmpty();
        assertThat(fx.captured.last().before()).containsEntry("上架方式", "REAL_NAME");
        assertThat(fx.captured.last().after()).containsEntry("上架方式", "ANONYMOUS");
        assertThat(view.anonymousMask()).as("企业自己看到的编号，序号打码").isEqualTo("华东·建材·*****");
    }

    @Test
    void 已上架_换成只对指定厂家可见_再改名单_名单以外的厂家看不到() {
        long enterpriseId = fx.newListed();
        long buyerA = fx.newBuyer("华东钢铁集团");
        long buyerB = fx.newBuyer("北方特钢");
        long buyerC = fx.newBuyer("西南钢铁");
        assertThat(fx.queries.listedFor(enterpriseId, buyerC)).as("实名上架，谁都看得到").isTrue();

        ListingView designated = changeMode(enterpriseId, ListingMode.DESIGNATED, List.of(buyerA, buyerB));

        assertThat(designated.listing().mode()).isEqualTo(ListingMode.DESIGNATED);
        assertThat(designated.targets()).extracting(buyer -> buyer.buyerId()).containsExactly(buyerA, buyerB);
        assertThat(fx.queries.listedFor(enterpriseId, buyerA)).isTrue();
        assertThat(fx.queries.listedFor(enterpriseId, buyerC)).isFalse();
        assertThat(fx.changes(enterpriseId).get(0).summary())
                .isEqualTo("上架方式：实名上架 → 只对指定厂家可见（2 家）");

        ListingView changed = changeMode(enterpriseId, ListingMode.DESIGNATED, List.of(buyerB, buyerC));

        assertThat(changed.targets()).extracting(buyer -> buyer.buyerId()).containsExactly(buyerB, buyerC);
        assertThat(fx.queries.listedFor(enterpriseId, buyerA)).isFalse();
        assertThat(fx.queries.listedFor(enterpriseId, buyerC)).isTrue();
        assertThat(fx.changes(enterpriseId).get(0).summary()).isEqualTo("指定厂家的名单：2 家 → 2 家");

        // 名单里的厂家不存在：拒绝，名单不变
        changeModeError(enterpriseId, ListingMode.DESIGNATED, List.of(buyerB, 95_259_998L),
                ListingErrorCode.LISTING_TARGET_INVALID);
        assertThat(fx.listings.targets(enterpriseId)).containsExactlyInAnyOrder(buyerB, buyerC);

        // 换回实名：名单清掉
        changeMode(enterpriseId, ListingMode.REAL_NAME, null);
        assertThat(fx.listings.targets(enterpriseId)).isEmpty();
        assertThat(fx.queries.listedFor(enterpriseId, buyerA)).isTrue();
    }

    @Test
    void 已上架_方式和名单都没有变_什么都不写() {
        long enterpriseId = fx.newListed();
        long buyer = fx.newBuyer("华东钢铁集团");
        changeMode(enterpriseId, ListingMode.DESIGNATED, List.of(buyer));
        long version = fx.listing(enterpriseId).version();
        int changes = fx.changes(enterpriseId).size();
        int audits = fx.audit.rows().size();

        changeMode(enterpriseId, ListingMode.DESIGNATED, List.of(buyer, buyer));

        assertThat(fx.listing(enterpriseId).version()).isEqualTo(version);
        assertThat(fx.changes(enterpriseId)).hasSize(changes);
        assertThat(fx.audit.rows()).hasSize(audits);
    }

    // ------------------------------------------------------------ 已上架：改为不上架，再重新申请

    @Test
    void 已上架_改为不上架_下架_名单清掉_可以重新申请_重新申请还要审核() {
        long enterpriseId = fx.newListed();
        long buyer = fx.newBuyer("华东钢铁集团");
        changeMode(enterpriseId, ListingMode.DESIGNATED, List.of(buyer));
        fx.clock.advance(Duration.ofDays(1));
        fx.notifications.clear();

        ListingView delisted = changeMode(enterpriseId, ListingMode.NONE, null);

        Listing listing = fx.listing(enterpriseId);
        assertThat(delisted.listing()).isEqualTo(listing);
        assertThat(listing.status()).isEqualTo(ListingStatus.DELISTED);
        assertThat(listing.mode()).isEqualTo(ListingMode.NONE);
        assertThat(listing.statusChangedAt()).isEqualTo(fx.now());
        assertThat(listing.delistReason()).isEqualTo(DelistReason.ENTERPRISE);
        assertThat(listing.delistNote()).isNull();
        assertThat(listing.delistedAt()).isEqualTo(fx.now());
        assertThat(listing.profileVersion()).as("画像留着").isEqualTo(1);
        assertThat(fx.listings.targets(enterpriseId)).isEmpty();
        assertThat(delisted.anonymousMask()).isNull();
        assertThat(fx.queries.listedFor(enterpriseId, buyer)).isFalse();
        ListingChange change = fx.changes(enterpriseId).get(0);
        assertThat(change.type()).isEqualTo(ListingChangeType.STATUS);
        assertThat(change.transition()).isEqualTo(ListingTransition.DELIST);
        assertThat(change.toStatus()).isEqualTo(ListingStatus.DELISTED);
        assertThat(change.actorType()).isEqualTo(ListingActor.ENTERPRISE);
        assertThat(change.summary()).isEqualTo("上架方式：只对指定厂家可见（1 家） → 不上架，从名录下架");
        assertThat(fx.notifications.published()).isEmpty();
        assertThat(fx.queries.declaredAt(enterpriseId, fx.now())).as("下架不动经营大类的申报")
                .extracting(CategoryDeclaration::categoryCode).containsExactly(STEEL);

        // 已下架的再选不上架：什么都不写；不能直接换成别的方式
        changeMode(enterpriseId, ListingMode.NONE, null);
        assertThat(fx.listing(enterpriseId).version()).isEqualTo(listing.version());
        changeModeError(enterpriseId, ListingMode.REAL_NAME, null, ListingErrorCode.LISTING_MODE_INVALID);

        // 重新申请：已下架 → 待审核，画像是新的一版
        assertThat(fx.service.canApply(listing)).isTrue();
        ListingView reapplied = fx.apply(enterpriseId, ListingMode.ANONYMOUS, null, steelProfile(STEEL, STEEL_2));
        assertThat(reapplied.listing().status()).isEqualTo(ListingStatus.PENDING);
        assertThat(reapplied.listing().pendingProfileVersion()).isEqualTo(2);
        assertThat(reapplied.listing().profileVersion()).isEqualTo(1);
        assertThat(fx.changes(enterpriseId).get(0).transition()).isEqualTo(ListingTransition.REAPPLY);
        assertThat(fx.notifications.of(NotifyEvent.OP_PENDING_REVIEW)).hasSize(1);

        fx.review(enterpriseId, ReviewConclusion.APPROVE, null);
        Listing relisted = fx.listing(enterpriseId);
        assertThat(relisted.status()).isEqualTo(ListingStatus.LISTED);
        assertThat(relisted.mode()).isEqualTo(ListingMode.ANONYMOUS);
        assertThat(relisted.profileVersion()).isEqualTo(2);
        assertThat(fx.listings.findProfile(enterpriseId, 1).orElseThrow().state()).isEqualTo(ProfileState.SUPERSEDED);
        assertThat(fx.listings.findProfile(enterpriseId, 2).orElseThrow().state()).isEqualTo(ProfileState.EFFECTIVE);
    }

    // ------------------------------------------------------------ 已上架：改画像

    @Test
    void 已上架_改画像_新的一版立即生效_增加的大类马上算_去掉的大类下一个周期才失效() {
        long enterpriseId = fx.newListed(STEEL, STEEL_2);
        fx.notifications.clear();
        fx.published.clear();
        fx.clock.advance(Duration.ofHours(3));
        LocalDateTime nextCycle = LocalDateTime.of(2026, 12, 1, 0, 0);

        // 去掉中厚板，增加管材
        ListingView view = confirmProfile(enterpriseId, steelProfile(STEEL, STEEL_3));

        Listing listing = fx.listing(enterpriseId);
        assertThat(listing.status()).isEqualTo(ListingStatus.LISTED);
        assertThat(listing.profileVersion()).isEqualTo(2);
        assertThat(listing.latestProfileVersion()).isEqualTo(2);
        assertThat(listing.pendingProfileVersion()).isNull();
        ListingProfile old = fx.listings.findProfile(enterpriseId, 1).orElseThrow();
        ListingProfile current = fx.listings.findProfile(enterpriseId, 2).orElseThrow();
        assertThat(old.state()).isEqualTo(ProfileState.SUPERSEDED);
        assertThat(current.state()).isEqualTo(ProfileState.EFFECTIVE);
        assertThat(current.effectiveAt()).isEqualTo(fx.now());
        assertThat(current.categoryCodes()).containsExactly(STEEL, STEEL_3);
        assertThat(view.profile().profile()).isEqualTo(current);

        // 此刻：三个大类都算；下一个周期开始：只剩两个
        assertThat(fx.queries.declaredAt(enterpriseId, fx.now())).extracting(CategoryDeclaration::categoryCode)
                .containsExactly(STEEL, STEEL_2, STEEL_3);
        assertThat(fx.queries.declaredAt(enterpriseId, nextCycle.minusSeconds(1)))
                .extracting(CategoryDeclaration::categoryCode).containsExactly(STEEL, STEEL_2, STEEL_3);
        assertThat(fx.queries.declaredAt(enterpriseId, nextCycle)).extracting(CategoryDeclaration::categoryCode)
                .containsExactly(STEEL, STEEL_3);
        assertThat(fx.queries.declaredAt(enterpriseId, fx.now())).filteredOn(row -> row.categoryCode().equals(STEEL))
                .extracting(CategoryDeclaration::version).as("两版都有的大类，取新的一版").containsExactly(2);
        assertThat(view.retiring()).hasSize(1);
        assertThat(view.retiring().get(0).categoryCode()).isEqualTo(STEEL_2);
        assertThat(view.retiring().get(0).name()).isEqualTo("中厚板");
        assertThat(view.retiring().get(0).effectiveTo()).isEqualTo(nextCycle);

        ListingChange change = fx.changes(enterpriseId).get(0);
        assertThat(change.type()).isEqualTo(ListingChangeType.PROFILE);
        assertThat(change.transition()).isEqualTo(ListingTransition.CHANGE);
        assertThat(change.profileVersion()).isEqualTo(2);
        assertThat(change.effectiveAt()).isEqualTo(fx.now());
        assertThat(change.summary()).isEqualTo("企业画像第 2 版：经营大类增加：管材（确认后即生效）；"
                + "经营大类去掉：中厚板（自 2026-12-01 起失效）");
        assertThat(fx.published).containsExactly(change);
        assertThat(fx.notifications.published()).as("已上架以后改画像不再审核").isEmpty();
        assertThat(fx.captured.last().before()).containsEntry("画像版本", "1");
        assertThat(fx.captured.last().after()).containsEntry("画像版本", "2");
    }

    @Test
    void 池变更频率是每季度一次时_去掉的大类到下个季度第一天才失效() {
        long enterpriseId = fx.newListed(STEEL, STEEL_2);
        fx.params.set(() -> ListingTestParams.reader("QUARTERLY", 3, 10));

        ListingView view = confirmProfile(enterpriseId, steelProfile(STEEL));

        assertThat(view.retiring().get(0).effectiveTo()).isEqualTo(LocalDateTime.of(2027, 1, 1, 0, 0));
        assertThat(fx.queries.declaredAt(enterpriseId, LocalDateTime.of(2026, 12, 15, 0, 0)))
                .extracting(CategoryDeclaration::categoryCode).containsExactly(STEEL, STEEL_2);
        assertThat(fx.queries.declaredAt(enterpriseId, LocalDateTime.of(2027, 1, 1, 0, 0)))
                .extracting(CategoryDeclaration::categoryCode).containsExactly(STEEL);
    }

    @Test
    void 去掉的大类在失效以前又加回来_马上接上_不再失效() {
        long enterpriseId = fx.newListed(STEEL, STEEL_2);
        confirmProfile(enterpriseId, steelProfile(STEEL));
        fx.clock.advance(Duration.ofHours(1));

        ListingView view = confirmProfile(enterpriseId, steelProfile(STEEL, STEEL_2));

        assertThat(view.retiring()).isEmpty();
        assertThat(fx.queries.declaredAt(enterpriseId, LocalDateTime.of(2027, 6, 1, 0, 0)))
                .extracting(CategoryDeclaration::categoryCode).containsExactly(STEEL, STEEL_2);
        assertThat(fx.queries.declaredAt(enterpriseId, fx.now())).extracting(CategoryDeclaration::version)
                .containsOnly(3);
    }

    @Test
    void 已上架_改画像_换主营_换所在地_换覆盖声明_变更记录里都写了() {
        long enterpriseId = fx.newListed(STEEL, STEEL_2);

        ListingView view = confirmProfile(enterpriseId, new ProfileSubmission(CITY_2,
                List.of(new DeclaredCategory(STEEL, false), new DeclaredCategory(STEEL_2, true)), List.of(BRAND),
                SteelScaleBand.FROM_20_TO_50, null, ListingCoverage.DESIGNATED_WAREHOUSE));

        assertThat(view.profile().mainCategory().categoryCode()).isEqualTo(STEEL_2);
        assertThat(view.profile().region().cityName()).isEqualTo("杭州市");
        assertThat(view.anonymousMask()).isEqualTo("华东·中板·*****");
        assertThat(fx.changes(enterpriseId).get(0).summary()).isEqualTo("企业画像第 2 版：所在地改为 杭州市；"
                + "主营大类改为 中厚板；代理品牌：1 个；规模档（钢材）：年销量 20–50 万吨；"
                + "数据覆盖声明：“全量上传” → “部分上传：指定仓库”");
        assertThat(fx.queries.declaredAt(enterpriseId, fx.now())).filteredOn(CategoryDeclaration::main)
                .extracting(CategoryDeclaration::categoryCode).containsExactly(STEEL_2);
    }

    @Test
    void 已上架_内容没有变也可以重新确认_算新的一版() {
        long enterpriseId = fx.newListed();

        confirmProfile(enterpriseId, steelProfile());

        assertThat(fx.listing(enterpriseId).profileVersion()).isEqualTo(2);
        assertThat(fx.changes(enterpriseId).get(0).summary()).isEqualTo("企业画像第 2 版：内容没有变，重新确认");
    }

    @Test
    void 没有上架的企业不能单独改画像_要走申请上架_确认框没勾也不行() {
        long notListed = fx.newAdmitted();
        long pending = fx.newAdmitted();
        fx.apply(pending, ListingMode.REAL_NAME, null, steelProfile());
        long listed = fx.newListed();

        confirmProfileError(notListed, steelProfile(), true, ListingErrorCode.LISTING_TRANSITION_NOT_ALLOWED);
        confirmProfileError(pending, steelProfile(), true, ListingErrorCode.LISTING_TRANSITION_NOT_ALLOWED);
        confirmProfileError(listed, steelProfile(), false, ListingErrorCode.LISTING_CONFIRM_REQUIRED);
        confirmProfileError(listed, profile(CITY, declared(STEEL, REFUSED), SteelScaleBand.BELOW_5, null), true,
                ListingErrorCode.LISTING_CATEGORY_INVALID);

        assertThat(fx.listing(listed).profileVersion()).isEqualTo(1);
        assertThat(fx.listing(pending).version()).isEqualTo(1);
    }

    @Test
    void 规模档的分界值调整以后_以前申报的档落不进现行任何一档_提示重新选择() {
        long enterpriseId = fx.newAdmitted(STEEL, NON_STEEL);
        fx.apply(enterpriseId, ListingMode.REAL_NAME, null, mixedProfile());
        fx.review(enterpriseId, ReviewConclusion.APPROVE, null);
        assertThat(fx.mine(enterpriseId).profile().nonSteelBandCurrent()).isTrue();

        // 分界值改成 1000/5000：原来申报的“500–2000 万”跨了 1000
        fx.bands.set(new CurrentScaleBands(new NonSteelScaleBands(List.of(1000, 5000)), 1, fx.now()));
        ListingView crossing = fx.mine(enterpriseId);
        assertThat(crossing.profile().nonSteelBand()).isEqualTo(BAND_MID);
        assertThat(crossing.profile().nonSteelBandCurrent()).isFalse();
        // 这时再用旧的档确认画像：拒绝
        confirmProfileError(enterpriseId, mixedProfile(), true, ListingErrorCode.LISTING_SCALE_BAND_INVALID);

        // 分界值改成 2000/10000：原来的档整个落在“2000 万以下”里，按新的档显示
        fx.bands.set(new CurrentScaleBands(new NonSteelScaleBands(List.of(2000, 10_000)), 2, fx.now()));
        ListingView within = fx.mine(enterpriseId);
        assertThat(within.profile().nonSteelBand()).isEqualTo(new NonSteelBand(0, 2000));
        assertThat(within.profile().nonSteelBandCurrent()).isTrue();
        as(downstreamAdmin(enterpriseId), () -> assertThat(fx.service.options().bands())
                .containsExactly(new NonSteelBand(0, 2000), new NonSteelBand(2000, 10_000),
                        new NonSteelBand(10_000, null)));
    }

    // ------------------------------------------------------------ 可选项、厂家、变更记录

    @Test
    void 可选项_经营大类只有启用且在受理范围内的_规模档是现行的各档() {
        long enterpriseId = fx.newAdmitted();

        as(downstreamAdmin(enterpriseId), () -> {
            ListingService.Options options = fx.service.options();
            assertThat(options.categories()).hasSize(9).allMatch(category -> category.accepted());
            assertThat(options.categories().stream().map(category -> category.categoryCode()).toList())
                    .contains(STEEL, NON_STEEL).doesNotContain(REFUSED);
            assertThat(options.bands()).hasSize(4);
            assertThat(options.brands()).extracting(brand -> brand.brandCode()).containsExactly(BRAND);
        });
    }

    @Test
    void 所在地的选项_先省后市_没有这个省报错() {
        long enterpriseId = fx.newAdmitted();

        as(downstreamAdmin(enterpriseId), () -> {
            assertThat(fx.service.regionOptions(null)).extracting(RegionFacts::code).contains("320000", "130000")
                    .doesNotContain("320200");
            assertThat(fx.service.regionOptions(" ")).isNotEmpty();
            assertThat(fx.service.regionOptions("320000")).extracting(RegionFacts::name).containsExactly("南京市",
                    "无锡市", "苏州市");
            assertError(() -> fx.service.regionOptions("320200"), ListingErrorCode.LISTING_REGION_INVALID);
            assertError(() -> fx.service.regionOptions("990000"), ListingErrorCode.LISTING_REGION_INVALID);
        });
    }

    @Test
    void 可以指定的厂家_只有有效的购买主体_翻页不重不漏_带资格大类有没有重合() {
        long enterpriseId = fx.newListed();
        List<Long> buyers = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            buyers.add(fx.newBuyer("厂家" + i));
        }
        fx.newBuyer("被归并的厂家", "MERGED");
        fx.overlap.put(buyers.get(0), true);
        fx.overlap.put(buyers.get(1), false);

        as(downstreamAdmin(enterpriseId), () -> {
            List<ListingService.TargetOption> seen = new ArrayList<>();
            String cursor = null;
            int pages = 0;
            do {
                KeysetPage<ListingService.TargetOption> page = fx.service.targetOptions(cursor, 2);
                assertThat(page.items().size()).isLessThanOrEqualTo(2);
                seen.addAll(page.items());
                cursor = page.nextCursor();
                pages++;
            } while (cursor != null);

            assertThat(pages).isEqualTo(3);
            assertThat(seen).extracting(option -> option.buyer().buyerId()).containsExactlyInAnyOrderElementsOf(buyers);
            assertThat(seen).filteredOn(option -> option.buyer().buyerId() == buyers.get(0))
                    .extracting(ListingService.TargetOption::overlap).containsExactly(true);
            assertThat(seen).filteredOn(option -> option.buyer().buyerId() == buyers.get(1))
                    .extracting(ListingService.TargetOption::overlap).containsExactly(false);
            assertThat(seen).filteredOn(option -> option.buyer().buyerId() == buyers.get(2))
                    .extracting(ListingService.TargetOption::overlap).as("不知道有没有重合").containsOnlyNulls();
            assertThatThrownBy(() -> fx.service.targetOptions(null, 0)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> fx.service.targetOptions(null, 101)).isInstanceOf(IllegalArgumentException.class);
        });
    }

    @Test
    void 变更记录_新的在前_翻页不重不漏_只有自己企业的() {
        long enterpriseId = fx.newListed();
        long other = fx.newListed();
        for (int i = 0; i < 4; i++) {
            fx.clock.advance(Duration.ofMinutes(1));
            changeMode(enterpriseId, i % 2 == 0 ? ListingMode.ANONYMOUS : ListingMode.REAL_NAME, null);
        }

        as(downstreamAdmin(enterpriseId), () -> {
            List<ListingChange> seen = new ArrayList<>();
            String cursor = null;
            do {
                KeysetPage<ListingChange> page = fx.service.changes(cursor, 4);
                seen.addAll(page.items());
                cursor = page.nextCursor();
            } while (cursor != null);

            // 申请、审核通过、四次换方式
            assertThat(seen).hasSize(6).allMatch(change -> change.enterpriseId() == enterpriseId);
            assertThat(seen).extracting(ListingChange::changeId).isSortedAccordingTo((a, b) -> Long.compare(b, a));
            assertThat(seen.get(5).transition()).isEqualTo(ListingTransition.APPLY);
            assertThat(seen.get(4).transition()).isEqualTo(ListingTransition.APPROVE);
        });
        as(downstreamAdmin(other), () -> assertThat(fx.service.changes(null, 10).items()).hasSize(2));
    }

    // ------------------------------------------------------------ 权限

    @Test
    void 权限_数据管理员能看不能改_接口对接员_只读成员_厂家_运营都进不来() {
        long enterpriseId = fx.newAdmitted();

        as(downstream(enterpriseId, Role.DN_DATA), () -> {
            assertThat(fx.service.mine().listing().status()).isEqualTo(ListingStatus.NOT_LISTED);
            assertThat(fx.service.options().categories()).isNotEmpty();
            assertThat(fx.service.changes(null, 10).items()).isEmpty();
            assertError(() -> fx.service.apply(ListingMode.REAL_NAME, null, steelProfile(), true, true),
                    CommonErrorCode.FORBIDDEN);
            assertError(() -> fx.service.changeMode(ListingMode.NONE, null, true), CommonErrorCode.FORBIDDEN);
            assertError(() -> fx.service.confirmProfile(steelProfile(), true), CommonErrorCode.FORBIDDEN);
        });
        for (var user : List.of(downstream(enterpriseId, Role.DN_INTEGRATOR),
                downstream(enterpriseId, Role.DN_READONLY), upstreamAdmin(enterpriseId), operator(501))) {
            as(user, () -> {
                assertError(() -> fx.service.mine(), CommonErrorCode.FORBIDDEN);
                assertError(() -> fx.service.options(), CommonErrorCode.FORBIDDEN);
                assertError(() -> fx.service.regionOptions(null), CommonErrorCode.FORBIDDEN);
                assertError(() -> fx.service.targetOptions(null, 10), CommonErrorCode.FORBIDDEN);
                assertError(() -> fx.service.changes(null, 10), CommonErrorCode.FORBIDDEN);
                assertError(() -> fx.service.apply(ListingMode.REAL_NAME, null, steelProfile(), true, true),
                        CommonErrorCode.FORBIDDEN);
            });
        }
        assertNothingWritten(enterpriseId);
    }

    @Test
    void 企业标识只取登录态_一家企业动不了另一家的上架() {
        long mine = fx.newListed();
        long other = fx.newListed();

        changeMode(mine, ListingMode.NONE, null);

        assertThat(fx.listing(mine).status()).isEqualTo(ListingStatus.DELISTED);
        assertThat(fx.listing(other).status()).isEqualTo(ListingStatus.LISTED);
        assertThat(fx.changes(other)).hasSize(2);
    }

    // ------------------------------------------------------------ 并发

    @Test
    void 同一家企业同时提交八次申请_只有一次成功_别的报状态冲突或者不允许() throws Exception {
        long enterpriseId = fx.newAdmitted();

        List<Object> results = concurrently(8, () -> {
            AtomicReference<ListingView> view = new AtomicReference<>();
            as(downstreamAdmin(enterpriseId),
                    () -> view.set(fx.service.apply(ListingMode.REAL_NAME, null, steelProfile(), true, true)));
            return view.get();
        });

        assertThat(results).filteredOn(result -> result instanceof ListingView).hasSize(1);
        assertThat(results).filteredOn(result -> result instanceof ErrorCode).hasSize(7).allMatch(
                code -> code == ListingErrorCode.LISTING_STATUS_CONFLICT
                        || code == ListingErrorCode.LISTING_TRANSITION_NOT_ALLOWED);
        assertThat(fx.listing(enterpriseId).version()).isEqualTo(1);
        assertThat(count("listing_profile_version")).isEqualTo(1);
        assertThat(fx.changes(enterpriseId)).hasSize(1);
        assertThat(fx.notifications.of(NotifyEvent.OP_PENDING_REVIEW)).hasSize(1);
    }

    @Test
    void 已上架的企业同时改八次画像_版本号一个接一个_没有丢也没有重() throws Exception {
        long enterpriseId = fx.newListed(STEEL, STEEL_2);

        List<Object> results = concurrently(8, () -> {
            AtomicReference<ListingView> view = new AtomicReference<>();
            as(downstreamAdmin(enterpriseId),
                    () -> view.set(fx.service.confirmProfile(steelProfile(STEEL, STEEL_2), true)));
            return view.get();
        });

        long succeeded = results.stream().filter(result -> result instanceof ListingView).count();
        assertThat(succeeded).isGreaterThanOrEqualTo(1);
        assertThat(results).filteredOn(result -> result instanceof ErrorCode)
                .allMatch(code -> code == ListingErrorCode.LISTING_STATUS_CONFLICT);
        Listing listing = fx.listing(enterpriseId);
        assertThat(listing.profileVersion()).isEqualTo((int) (1 + succeeded));
        assertThat(listing.latestProfileVersion()).isEqualTo(listing.profileVersion());
        assertThat(count("listing_profile_version")).isEqualTo(1 + succeeded);
        Integer effective = db.admin().queryForObject("SELECT COUNT(*) FROM " + db.table("listing_profile_version")
                + " WHERE enterprise_id = ? AND state = 'EFFECTIVE'", Integer.class, enterpriseId);
        assertThat(effective).as("现行的画像只有一版").isEqualTo(1);
        assertThat(fx.queries.declaredAt(enterpriseId, fx.now())).hasSize(2);
    }

    // ------------------------------------------------------------ 辅助

    private static ProfileSubmission profile(String cityCode, List<DeclaredCategory> categories,
            SteelScaleBand steel, NonSteelBand nonSteel) {
        return new ProfileSubmission(cityCode, categories, List.of(), steel, nonSteel, ListingCoverage.FULL);
    }

    private void applyError(long enterpriseId, ProfileSubmission profile, ErrorCode expected) {
        applyError(enterpriseId, ListingMode.REAL_NAME, null, profile, expected);
    }

    private void applyError(long enterpriseId, ListingMode mode, List<Long> targets, ProfileSubmission profile,
            ErrorCode expected) {
        as(downstreamAdmin(enterpriseId),
                () -> assertError(() -> fx.service.apply(mode, targets, profile, true, true), expected));
    }

    private ListingView changeMode(long enterpriseId, ListingMode mode, List<Long> targets) {
        AtomicReference<ListingView> view = new AtomicReference<>();
        as(downstreamAdmin(enterpriseId), () -> view.set(fx.service.changeMode(mode, targets, true)));
        return view.get();
    }

    private void changeModeError(long enterpriseId, ListingMode mode, List<Long> targets, ErrorCode expected) {
        as(downstreamAdmin(enterpriseId),
                () -> assertError(() -> fx.service.changeMode(mode, targets, true), expected));
    }

    private ListingView confirmProfile(long enterpriseId, ProfileSubmission profile) {
        AtomicReference<ListingView> view = new AtomicReference<>();
        as(downstreamAdmin(enterpriseId), () -> view.set(fx.service.confirmProfile(profile, true)));
        return view.get();
    }

    private void confirmProfileError(long enterpriseId, ProfileSubmission profile, boolean confirmed,
            ErrorCode expected) {
        as(downstreamAdmin(enterpriseId),
                () -> assertError(() -> fx.service.confirmProfile(profile, confirmed), expected));
    }

    private void assertNothingWritten(long enterpriseId) {
        assertThat(fx.listings.find(enterpriseId)).isEmpty();
        assertThat(fx.changes(enterpriseId)).isEmpty();
        assertThat(fx.listings.targets(enterpriseId)).isEmpty();
        assertThat(fx.notifications.published()).isEmpty();
        assertThat(fx.published).isEmpty();
    }

    private long count(String table) {
        Long count = db.admin().queryForObject("SELECT COUNT(*) FROM " + db.table(table), Long.class);
        return count == null ? 0 : count;
    }

    /** 同时跑 n 个一样的动作：成功的给返回值，被业务规则拒绝的给错误码。 */
    static List<Object> concurrently(int n, Callable<Object> action) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(n);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Object>> futures = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    try {
                        return action.call();
                    } catch (BizException e) {
                        return e.errorCode();
                    }
                }));
            }
            start.countDown();
            List<Object> results = new ArrayList<>();
            for (Future<Object> future : futures) {
                results.add(future.get(60, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
