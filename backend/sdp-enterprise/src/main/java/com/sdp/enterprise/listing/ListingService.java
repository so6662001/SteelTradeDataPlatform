package com.sdp.enterprise.listing;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.Permissions;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.id.IdGenerator;
import com.sdp.common.paging.KeysetCursor;
import com.sdp.common.paging.KeysetPage;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.admission.AcceptedCategoryLookup;
import com.sdp.enterprise.admission.AdmissionStatus;
import com.sdp.enterprise.admission.CategoryAcceptance;
import com.sdp.enterprise.admission.DeclaredCategory;
import com.sdp.enterprise.admission.persistence.biz.JdbcAdmissionStore;
import com.sdp.enterprise.buyer.Buyer;
import com.sdp.enterprise.buyer.BuyerQueries;
import com.sdp.enterprise.buyer.BuyerStatus;
import com.sdp.enterprise.listing.ListingBrandLookup.BrandFacts;
import com.sdp.enterprise.listing.ListingRegionLookup.RegionFacts;
import com.sdp.enterprise.listing.persistence.biz.JdbcDeclarationStore;
import com.sdp.enterprise.listing.persistence.biz.JdbcListingStore;
import com.sdp.enterprise.status.DownstreamStatus;
import com.sdp.enterprise.status.SectorStatus;
import com.sdp.enterprise.status.SectorStatusReader;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 下游企业自己管自己的上架方式和画像（PG-D08；SM-05 里企业触发的四条转换）。企业和操作人都取登录态。
 *
 * <ul>
 *   <li>申请上架（未上架 → 待审核，已下架 → 待审核）：选一种上架方式、确认画像，等运营审核。准入通过以后才能申请。</li>
 *   <li>已上架以后换上架方式、改指定厂家的名单、改画像（已上架 → 已上架）：确认以后立即生效，不再审核。</li>
 *   <li>已上架的改为“不上架”（已上架 → 已下架）。</li>
 *   <li>没有上架的企业选“不上架”：只记下选择，状态不变。</li>
 * </ul>
 *
 * <p>每个改动：先按 {@link ListingStateMachine} 和 {@link ListingRules} 判断能不能做，不能的在留痕之前就拒绝；
 * 在一个业务库事务里带条件更新上架记录（库里的状态和版本号还是刚读到的才改，并发时只有一个成功，别的报 3772）、
 * 写画像的新版本和经营大类申报、写变更记录、发布通知；整个过程留痕。事务提交以后把变更交给订阅方。
 *
 * <p>权限：看要“上架方式、企业画像、经营大类”的查看权限，改要操作权限（只有企业管理员）。
 */
public class ListingService {

    /** 列表一页最多多少条。 */
    public static final int MAX_PAGE_SIZE = 100;

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private final JdbcListingStore listings;
    private final JdbcDeclarationStore declarations;
    private final JdbcAdmissionStore admissions;
    private final SectorStatusReader sectorStatus;
    private final BuyerQueries buyers;
    private final AcceptedCategoryLookup categories;
    private final ListingRegionLookup regions;
    private final ListingBrandLookup brands;
    private final ScaleBandSource scaleBands;
    private final PriceUploadLookup prices;
    private final TargetOverlapLookup overlaps;
    private final PoolCycleCalendar poolCycles;
    private final ListingViewAssembler views;
    private final ListingNotifier notifier;
    private final ListingEvents events;
    private final IdGenerator ids;
    private final AuditLogger auditLogger;
    private final TransactionOperations bizTransaction;
    private final Clock clock;

    /** 这个服务要的东西多，装在一起传。 */
    public record Lookups(AcceptedCategoryLookup categories, ListingRegionLookup regions, ListingBrandLookup brands,
            ScaleBandSource scaleBands, PriceUploadLookup prices, TargetOverlapLookup overlaps,
            PoolCycleCalendar poolCycles) {
    }

    public ListingService(JdbcListingStore listings, JdbcDeclarationStore declarations,
            JdbcAdmissionStore admissions, SectorStatusReader sectorStatus, BuyerQueries buyers, Lookups lookups,
            ListingViewAssembler views, ListingNotifier notifier, ListingEvents events, IdGenerator ids,
            AuditLogger auditLogger, TransactionOperations bizTransaction, Clock clock) {
        this.listings = listings;
        this.declarations = declarations;
        this.admissions = admissions;
        this.sectorStatus = sectorStatus;
        this.buyers = buyers;
        this.categories = lookups.categories();
        this.regions = lookups.regions();
        this.brands = lookups.brands();
        this.scaleBands = lookups.scaleBands();
        this.prices = lookups.prices();
        this.overlaps = lookups.overlaps();
        this.poolCycles = lookups.poolCycles();
        this.views = views;
        this.notifier = notifier;
        this.events = events;
        this.ids = ids;
        this.auditLogger = auditLogger;
        this.bizTransaction = bizTransaction;
        this.clock = clock;
    }

    // ------------------------------------------------------------ 看

    /** 登录的人所在企业的上架情况。 */
    public ListingView mine() {
        CurrentUser user = Permissions.require(Feature.DN_LISTING_PROFILE, AccessLevel.READ);
        return viewOf(user.enterpriseId());
    }

    /** 现在能不能申请上架：未上架或已下架，准入已经通过，而且没有退出板块。 */
    public boolean canApply(Listing listing) {
        if (listing.status() != ListingStatus.NOT_LISTED && listing.status() != ListingStatus.DELISTED) {
            return false;
        }
        return admissionApproved(listing.enterpriseId()) && !exited(listing.enterpriseId());
    }

    /**
     * 填画像时的可选项。
     *
     * @param categories 可以申报的经营大类：启用且在受理范围内的
     * @param bands      规模档（非钢材）现行的各档，从低到高
     * @param brands     可以选的代理品牌
     */
    public record Options(List<CategoryAcceptance> categories, List<NonSteelBand> bands, List<BrandFacts> brands) {
    }

    public Options options() {
        Permissions.require(Feature.DN_LISTING_PROFILE, AccessLevel.READ);
        return new Options(categories.declarable().stream().filter(CategoryAcceptance::accepted).toList(),
                scaleBands.current().bands().bands(), brands.options());
    }

    /** 所在地的选项：不给省就是全部省级，给了就是这个省下面的地级。没有这个省报 3780。 */
    public List<RegionFacts> regionOptions(String provinceCode) {
        Permissions.require(Feature.DN_LISTING_PROFILE, AccessLevel.READ);
        if (provinceCode == null || provinceCode.isBlank()) {
            return regions.provinces();
        }
        RegionFacts province = regions.find(provinceCode.strip()).orElse(null);
        if (province == null || province.level() != ListingRegionLookup.Level.PROVINCE || !province.enabled()) {
            throw new BizException(ListingErrorCode.LISTING_REGION_INVALID);
        }
        return regions.cities(province.code());
    }

    /**
     * “只对指定厂家可见”可以选的一家。
     *
     * @param overlap 这家厂家的资格大类和本企业的经营大类有没有重合；不知道时为 null
     */
    public record TargetOption(Buyer buyer, Boolean overlap) {
    }

    /** “只对指定厂家可见”可以选的厂家：现在有效的购买主体，一个集团是一家。 */
    public KeysetPage<TargetOption> targetOptions(String cursor, int pageSize) {
        CurrentUser user = Permissions.require(Feature.DN_LISTING_PROFILE, AccessLevel.READ);
        requirePageSize(pageSize);
        KeysetPage<Buyer> page = buyers.pageActiveBuyers(cursor == null || cursor.isBlank() ? null : cursor,
                pageSize);
        Listing listing = current(user.enterpriseId());
        int version = listing.pendingProfileVersion() != null ? listing.pendingProfileVersion()
                : listing.profileVersion();
        List<String> declared = version == 0 ? List.of()
                : listings.findProfile(user.enterpriseId(), version).map(ListingProfile::categoryCodes)
                        .orElse(List.of());
        Map<Long, Boolean> known = declared.isEmpty() || page.items().isEmpty() ? Map.of()
                : overlaps.overlaps(declared, page.items().stream().map(Buyer::buyerId).toList());
        return new KeysetPage<>(page.items().stream()
                .map(buyer -> new TargetOption(buyer, known.get(buyer.buyerId()))).toList(), page.nextCursor());
    }

    /** 本企业的变更记录，新的在前。 */
    public KeysetPage<ListingChange> changes(String cursor, int pageSize) {
        CurrentUser user = Permissions.require(Feature.DN_LISTING_PROFILE, AccessLevel.READ);
        return changePage(listings, user.enterpriseId(), cursor, pageSize);
    }

    // ------------------------------------------------------------ 改

    /**
     * 申请上架：选上架方式、确认画像，提交以后是待审核。
     *
     * @param targetBuyerIds “只对指定厂家可见”的名单；别的方式不给
     * @param acknowledged   勾选了“我已了解以上影响”
     * @param confirmed      勾选了“我确认以上信息真实、与实际上传范围一致”
     */
    public ListingView apply(ListingMode mode, Collection<Long> targetBuyerIds, ProfileSubmission submission,
            boolean acknowledged, boolean confirmed) {
        CurrentUser user = Permissions.require(Feature.DN_LISTING_PROFILE, AccessLevel.OPERATE);
        long enterpriseId = user.enterpriseId();
        ListingRules.requireConfirmed(acknowledged && confirmed);
        ListingRules.requireListedMode(mode);
        List<Long> targets = ListingRules.targets(mode, targetBuyerIds);
        Listing before = current(enterpriseId);
        ListingTransition transition = ListingStateMachine.applicationFrom(before.status());
        ListingStatus target = ListingStateMachine.target(before.status(), transition, ListingActor.ENTERPRISE);
        if (!admissionApproved(enterpriseId)) {
            throw new BizException(ListingErrorCode.LISTING_ADMISSION_REQUIRED);
        }
        if (exited(enterpriseId)) {
            throw new BizException(ListingErrorCode.LISTING_ENTERPRISE_EXITED);
        }
        requireActiveBuyers(targets);
        Checked checked = check(enterpriseId, submission);

        AuditEvent event = AuditEvent.of(AuditAction.LISTING_CHANGE).object(ListingSupport.OBJECT_LISTING, enterpriseId)
                .summary("上架申请：" + transition.label()).build();
        ListingChange change = auditLogger.call(event, op -> bizTransaction.execute(tx -> {
            LocalDateTime now = EnterpriseTime.now(clock);
            int version = before.latestProfileVersion() + 1;
            ListingProfile profile = checked.profile(enterpriseId, version, ProfileState.PENDING, user, now, null);
            Listing after = before
                    .moved(target, ListingMode.NONE, mode, before.profileVersion(), version, version, now)
                    .applied(user.userId(), now);
            save(before, after, now);
            listings.insertProfile(profile, now);
            listings.replaceTargets(enterpriseId, targets, now);
            ListingChange created = ListingSupport.change(ids.nextId(), ListingChangeType.STATUS, transition, before,
                    after, version, "申请上架：" + ListingSupport.modeText(mode, targets.size()) + "；画像第 "
                            + version + " 版随申请提交",
                    null, ListingActor.ENTERPRISE, user, now);
            listings.insertChange(created);
            notifier.pendingReview(after);
            op.before(before.stored() ? ListingSupport.values(before, 0, null) : AuditValues.none());
            op.after(ListingSupport.values(after, targets.size(), profile));
            return created;
        }));
        events.publish(change);
        return viewOf(enterpriseId);
    }

    /**
     * 变更上架方式。已上架的：换成另一种方式或者改指定厂家的名单，立即生效；改为“不上架”就是下架。
     * 没有上架的只能选“不上架”，只记下选择。待审核期间不能改（3771）。
     *
     * @param acknowledged 勾选了“我已了解以上影响”
     */
    public ListingView changeMode(ListingMode mode, Collection<Long> targetBuyerIds, boolean acknowledged) {
        CurrentUser user = Permissions.require(Feature.DN_LISTING_PROFILE, AccessLevel.OPERATE);
        long enterpriseId = user.enterpriseId();
        ListingRules.requireConfirmed(acknowledged);
        if (mode == null) {
            throw new BizException(ListingErrorCode.LISTING_MODE_INVALID);
        }
        List<Long> targets = ListingRules.targets(mode, targetBuyerIds);
        Listing before = current(enterpriseId);
        ListingChange change;
        switch (before.status()) {
            case PENDING -> throw new BizException(ListingErrorCode.LISTING_TRANSITION_NOT_ALLOWED);
            case NOT_LISTED, DELISTED -> {
                if (mode != ListingMode.NONE) {
                    throw new BizException(ListingErrorCode.LISTING_MODE_INVALID);
                }
                change = before.stored() ? null : chooseNotListed(user, before);
            }
            case LISTED -> {
                if (mode == ListingMode.NONE) {
                    change = delistBySelf(user, before);
                } else {
                    requireActiveBuyers(targets);
                    change = switchMode(user, before, mode, targets);
                }
            }
            default -> throw new IllegalStateException("没有处理的上架状态：" + before.status());
        }
        events.publish(change);
        return viewOf(enterpriseId);
    }

    /**
     * 已上架的企业修改画像并重新确认：产生新的一版，立即生效。没有上架的企业改画像走申请上架（3771）。
     *
     * @param confirmed 勾选了“我确认以上信息真实、与实际上传范围一致”
     */
    public ListingView confirmProfile(ProfileSubmission submission, boolean confirmed) {
        CurrentUser user = Permissions.require(Feature.DN_LISTING_PROFILE, AccessLevel.OPERATE);
        long enterpriseId = user.enterpriseId();
        ListingRules.requireConfirmed(confirmed);
        Listing before = current(enterpriseId);
        ListingStateMachine.target(before.status(), ListingTransition.CHANGE, ListingActor.ENTERPRISE);
        Checked checked = check(enterpriseId, submission);
        ListingProfile previous = listings.findProfile(enterpriseId, before.profileVersion())
                .orElseThrow(() -> new IllegalStateException("已上架的企业没有现行的画像"));
        int targetCount = before.mode() == ListingMode.DESIGNATED ? listings.targets(enterpriseId).size() : 0;

        AuditEvent event = AuditEvent.of(AuditAction.LISTING_CHANGE).object(ListingSupport.OBJECT_LISTING, enterpriseId)
                .summary("修改并重新确认企业画像").build();
        ListingChange change = auditLogger.call(event, op -> bizTransaction.execute(tx -> {
            LocalDateTime now = EnterpriseTime.now(clock);
            LocalDateTime retireAt = poolCycles.nextCycleStart(now);
            int version = before.latestProfileVersion() + 1;
            ListingProfile profile = checked.profile(enterpriseId, version, ProfileState.EFFECTIVE, user, now, now);
            Listing after = before.moved(ListingStatus.LISTED, before.mode(), null, version, null, version, now);
            save(before, after, now);
            if (!listings.changeProfileState(enterpriseId, previous.version(), ProfileState.EFFECTIVE,
                    ProfileState.SUPERSEDED, null, now)) {
                throw new BizException(ListingErrorCode.LISTING_STATUS_CONFLICT);
            }
            listings.insertProfile(profile, now);
            declarations.applyVersion(enterpriseId, version, profile.categories(), now, retireAt, now);
            ListingChange created = ListingSupport.change(ids.nextId(), ListingChangeType.PROFILE,
                    ListingTransition.CHANGE, before, after, version,
                    profileSummary(previous, profile, checked, retireAt), now, ListingActor.ENTERPRISE, user, now);
            listings.insertChange(created);
            op.before(ListingSupport.values(before, targetCount, previous));
            op.after(ListingSupport.values(after, targetCount, profile));
            return created;
        }));
        events.publish(change);
        return viewOf(enterpriseId);
    }

    // ------------------------------------------------------------ 内部

    private ListingChange chooseNotListed(CurrentUser user, Listing before) {
        AuditEvent event = AuditEvent.of(AuditAction.LISTING_CHANGE)
                .object(ListingSupport.OBJECT_LISTING, before.enterpriseId()).summary("选择不上架").build();
        return auditLogger.call(event, op -> bizTransaction.execute(tx -> {
            LocalDateTime now = EnterpriseTime.now(clock);
            Listing after = firstRow(before.enterpriseId(), now);
            save(before, after, now);
            ListingChange created = ListingSupport.change(ids.nextId(), ListingChangeType.MODE, null, before, after,
                    null, "选择不上架", now, ListingActor.ENTERPRISE, user, now);
            listings.insertChange(created);
            op.after(ListingSupport.values(after, 0, null));
            return created;
        }));
    }

    private ListingChange delistBySelf(CurrentUser user, Listing before) {
        ListingStatus target = ListingStateMachine.target(before.status(), ListingTransition.DELIST,
                ListingActor.ENTERPRISE);
        int targetCount = listings.targets(before.enterpriseId()).size();
        AuditEvent event = AuditEvent.of(AuditAction.LISTING_CHANGE)
                .object(ListingSupport.OBJECT_LISTING, before.enterpriseId()).summary("改为不上架，从名录下架").build();
        return auditLogger.call(event, op -> bizTransaction.execute(tx -> {
            LocalDateTime now = EnterpriseTime.now(clock);
            Listing after = before.moved(target, ListingMode.NONE, null, before.profileVersion(), null,
                    before.latestProfileVersion(), now).delisted(DelistReason.ENTERPRISE, null, now);
            save(before, after, now);
            listings.replaceTargets(before.enterpriseId(), List.of(), now);
            ListingChange created = ListingSupport.change(ids.nextId(), ListingChangeType.STATUS,
                    ListingTransition.DELIST, before, after, null,
                    "上架方式：" + ListingSupport.modeText(before.mode(), targetCount) + " → 不上架，从名录下架", now,
                    ListingActor.ENTERPRISE, user, now);
            listings.insertChange(created);
            op.before(ListingSupport.values(before, targetCount, null));
            op.after(ListingSupport.values(after, 0, null));
            return created;
        }));
    }

    private ListingChange switchMode(CurrentUser user, Listing before, ListingMode mode, List<Long> targets) {
        ListingStateMachine.target(before.status(), ListingTransition.CHANGE, ListingActor.ENTERPRISE);
        List<Long> oldTargets = listings.targets(before.enterpriseId());
        if (mode == before.mode() && new HashSet<>(oldTargets).equals(new HashSet<>(targets))) {
            return null;
        }
        AuditEvent event = AuditEvent.of(AuditAction.LISTING_CHANGE)
                .object(ListingSupport.OBJECT_LISTING, before.enterpriseId()).summary("变更上架方式").build();
        return auditLogger.call(event, op -> bizTransaction.execute(tx -> {
            LocalDateTime now = EnterpriseTime.now(clock);
            Listing after = before.moved(ListingStatus.LISTED, mode, null, before.profileVersion(), null,
                    before.latestProfileVersion(), now);
            save(before, after, now);
            listings.replaceTargets(before.enterpriseId(), targets, now);
            String summary = mode == before.mode()
                    ? "指定厂家的名单：" + oldTargets.size() + " 家 → " + targets.size() + " 家"
                    : "上架方式：" + ListingSupport.modeText(before.mode(), oldTargets.size()) + " → "
                            + ListingSupport.modeText(mode, targets.size());
            ListingChange created = ListingSupport.change(ids.nextId(), ListingChangeType.MODE,
                    ListingTransition.CHANGE, before, after, null, summary, now, ListingActor.ENTERPRISE, user, now);
            listings.insertChange(created);
            op.before(ListingSupport.values(before, oldTargets.size(), null));
            op.after(ListingSupport.values(after, targets.size(), null));
            return created;
        }));
    }

    /** 一家企业的第一行上架记录：未上架、不上架，版本号 1。 */
    private static Listing firstRow(long enterpriseId, LocalDateTime now) {
        Listing blank = Listing.notListed(enterpriseId);
        return blank.moved(ListingStatus.NOT_LISTED, ListingMode.NONE, null, 0, null, 0, now);
    }

    /** 写上架记录：原来没有行的插入，有的带条件更新。别的操作抢先了报 3772。 */
    private void save(Listing before, Listing after, LocalDateTime now) {
        if (before.stored()) {
            if (!listings.update(before, after, now)) {
                throw new BizException(ListingErrorCode.LISTING_STATUS_CONFLICT);
            }
            return;
        }
        try {
            listings.insert(after, now);
        } catch (DuplicateKeyException e) {
            throw new BizException(ListingErrorCode.LISTING_STATUS_CONFLICT);
        }
    }

    private Listing current(long enterpriseId) {
        return listings.find(enterpriseId).orElseGet(() -> Listing.notListed(enterpriseId));
    }

    private ListingView viewOf(long enterpriseId) {
        return views.view(current(enterpriseId), EnterpriseTime.now(clock));
    }

    private boolean admissionApproved(long enterpriseId) {
        return admissions.findByEnterprise(enterpriseId)
                .map(application -> application.status() == AdmissionStatus.APPROVED).orElse(false);
    }

    /** 已经退出板块，或者在退出冷静期。 */
    private boolean exited(long enterpriseId) {
        return exited(sectorStatus.find(enterpriseId));
    }

    static boolean exited(Optional<DownstreamStatus> status) {
        return status.map(found -> found.status() == SectorStatus.EXITING || found.status() == SectorStatus.EXITED)
                .orElse(false);
    }

    /** 名单里的每一家都要是现在有效的购买主体（3775）。 */
    private void requireActiveBuyers(List<Long> targets) {
        if (targets.isEmpty()) {
            return;
        }
        List<Buyer> found = buyers.findByIds(targets);
        if (found.size() != targets.size()
                || found.stream().anyMatch(buyer -> buyer.status() != BuyerStatus.ACTIVE)) {
            throw new BizException(ListingErrorCode.LISTING_TARGET_INVALID);
        }
    }

    /** 核对过的画像，连同核对时查到的字典内容。 */
    private record Checked(ProfileSubmission submission, List<DeclaredCategory> categories,
            Map<String, CategoryAcceptance> found, RegionFacts city, List<String> brandCodes, Boolean providesPrice) {

        ListingProfile profile(long enterpriseId, int version, ProfileState state, CurrentUser user,
                LocalDateTime now, LocalDateTime effectiveAt) {
            return new ListingProfile(enterpriseId, version, state, city.parentCode(), city.code(), categories,
                    brandCodes, submission.steelScaleBand(), submission.nonSteelBand(), submission.coverage(),
                    providesPrice, user.userId(), ListingSupport.nameOf(user), now, effectiveAt);
        }

        String name(String categoryCode) {
            return found.get(categoryCode).name();
        }
    }

    private Checked check(long enterpriseId, ProfileSubmission submission) {
        if (submission == null) {
            throw new BizException(CommonErrorCode.REQUIRED_FIELD_MISSING, "画像必填");
        }
        ListingRules.coverage(submission);
        Map<String, CategoryAcceptance> found = new LinkedHashMap<>(
                categories.lookup(ListingRules.categoryCodes(submission)));
        List<DeclaredCategory> declared = ListingRules.categories(submission, found);
        ListingRules.scaleBands(submission,
                declared.stream().map(category -> found.get(category.categoryCode())).toList(),
                scaleBands.current().bands());
        RegionFacts city = submission.cityCode() == null ? null
                : regions.find(submission.cityCode().strip()).orElse(null);
        RegionFacts province = city == null || city.parentCode() == null ? null
                : regions.find(city.parentCode()).orElse(null);
        ListingRules.region(city, province);
        List<String> brandCodes = ListingRules.brands(submission,
                submission.brandCodes().isEmpty() ? Map.of() : brands.lookup(submission.brandCodes()));
        boolean anySteel = declared.stream().anyMatch(category -> found.get(category.categoryCode()).steel());
        Boolean providesPrice = anySteel ? prices.providesPrice(enterpriseId).orElse(null) : null;
        return new Checked(submission, declared, found, city, brandCodes, providesPrice);
    }

    /** 画像变更记录里“变更的内容”：和上一版比，哪些变了。 */
    private String profileSummary(ListingProfile previous, ListingProfile next, Checked checked,
            LocalDateTime retireAt) {
        List<String> parts = new ArrayList<>();
        if (!previous.cityCode().equals(next.cityCode())) {
            parts.add("所在地改为 " + checked.city().name());
        }
        Set<String> before = new HashSet<>(previous.categoryCodes());
        Set<String> after = new HashSet<>(next.categoryCodes());
        List<String> added = next.categoryCodes().stream().filter(code -> !before.contains(code))
                .map(checked::name).toList();
        List<String> removed = previous.categoryCodes().stream().filter(code -> !after.contains(code)).toList();
        if (!added.isEmpty()) {
            parts.add("经营大类增加：" + ListingSupport.joined(added) + "（确认后即生效）");
        }
        if (!removed.isEmpty()) {
            Map<String, CategoryAcceptance> names = categories.lookup(removed);
            parts.add("经营大类去掉：" + ListingSupport.joined(removed.stream()
                    .map(code -> names.containsKey(code) ? names.get(code).name() : code).toList())
                    + "（自 " + retireAt.format(DAY) + " 起失效）");
        }
        if (!previous.mainCategoryCode().equals(next.mainCategoryCode())) {
            parts.add("主营大类改为 " + checked.name(next.mainCategoryCode()));
        }
        if (!previous.brandCodes().equals(next.brandCodes())) {
            parts.add("代理品牌：" + next.brandCodes().size() + " 个");
        }
        if (previous.steelScaleBand() != next.steelScaleBand()) {
            parts.add("规模档（钢材）：" + (next.steelScaleBand() == null ? "不再申报"
                    : "年销量 " + next.steelScaleBand().label()));
        }
        if (!Objects.equals(previous.nonSteelBand(), next.nonSteelBand())) {
            parts.add("规模档（非钢材）：" + (next.nonSteelBand() == null ? "不再申报"
                    : "年销售额 " + next.nonSteelBand().label()));
        }
        if (previous.coverage() != next.coverage()) {
            parts.add("数据覆盖声明：“" + previous.coverage().label() + "” → “" + next.coverage().label() + "”");
        }
        return "企业画像第 " + next.version() + " 版：" + (parts.isEmpty() ? "内容没有变，重新确认"
                : String.join("；", parts));
    }

    static void requirePageSize(int pageSize) {
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("一页 1 到 " + MAX_PAGE_SIZE + " 条");
        }
    }

    /** 一家企业的变更记录的一页，新的在前。 */
    static KeysetPage<ListingChange> changePage(JdbcListingStore listings, long enterpriseId, String cursor,
            int pageSize) {
        requirePageSize(pageSize);
        long beforeId = cursor == null || cursor.isBlank() ? Long.MAX_VALUE
                : (Long) KeysetCursor.decode(cursor, Long.class).get(0);
        List<ListingChange> rows = listings.pageChanges(enterpriseId, beforeId, pageSize + 1);
        boolean more = rows.size() > pageSize;
        List<ListingChange> shown = more ? rows.subList(0, pageSize) : rows;
        return new KeysetPage<>(List.copyOf(shown),
                more ? KeysetCursor.encode(List.of(shown.get(pageSize - 1).changeId())) : null);
    }
}
