package com.sdp.enterprise.listing;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditActors;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditOperation;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.Permissions;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.id.IdGenerator;
import com.sdp.common.paging.KeysetCursor;
import com.sdp.common.paging.KeysetPage;
import com.sdp.enterprise.EnterpriseProfile;
import com.sdp.enterprise.EnterpriseText;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.buyer.BuyerQueries;
import com.sdp.enterprise.listing.ListingView.ProfileView;
import com.sdp.enterprise.listing.persistence.biz.JdbcAnonymousCodeStore.StoredCode;
import com.sdp.enterprise.listing.persistence.biz.JdbcDeclarationStore;
import com.sdp.enterprise.listing.persistence.biz.JdbcListingStore;
import com.sdp.enterprise.persistence.biz.JdbcEnterpriseStore;
import com.sdp.enterprise.status.SectorStatusReader;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 运营对上架的审核和下架（PG-O02；SM-05 里运营触发的三条转换），以及企业退出板块时系统做的下架。
 *
 * <ul>
 *   <li>审核通过（待审核 → 已上架）：随申请提交的画像成为现行的、经营大类申报生效、申请的上架方式生效，
 *       并按购买主体分别生成匿名编号（PV-73）。这几件事在一个事务里。</li>
 *   <li>审核不通过（待审核 → 未上架）：要写原因。</li>
 *   <li>运营下架（已上架 → 已下架）：要写原因。</li>
 *   <li>企业退出板块（已上架 → 已下架）：系统做，见 {@link ListingExitListener}。</li>
 * </ul>
 *
 * <p>每个改动都是带条件的更新（库里的状态和版本号还是刚读到的才改，并发时只有一个成功，别的报 3772），整个过程留痕，
 * 填被操作的企业。权限：看要“企业管理、名录管理”的查看权限，审核、下架要操作权限。看一家企业的详情和匿名编号留痕。
 */
public class ListingReviewService {

    /** 列表一页最多多少家。 */
    public static final int MAX_PAGE_SIZE = ListingService.MAX_PAGE_SIZE;

    /** 审核意见、下架原因最多多少个字。 */
    public static final int MAX_NOTE_LENGTH = 500;

    /** 企业退出板块时自动下架，留痕里的任务名。 */
    static final String TASK_EXIT_DELIST = "listing-exit-delist";

    private final JdbcListingStore listings;
    private final JdbcDeclarationStore declarations;
    private final JdbcEnterpriseStore enterprises;
    private final SectorStatusReader sectorStatus;
    private final BuyerQueries buyers;
    private final AnonymousCodeService anonymousCodes;
    private final PoolCycleCalendar poolCycles;
    private final ListingViewAssembler views;
    private final ListingNotifier notifier;
    private final ListingEvents events;
    private final IdGenerator ids;
    private final AuditLogger auditLogger;
    private final TransactionOperations bizTransaction;
    private final Clock clock;

    public ListingReviewService(JdbcListingStore listings, JdbcDeclarationStore declarations,
            JdbcEnterpriseStore enterprises, SectorStatusReader sectorStatus, BuyerQueries buyers,
            AnonymousCodeService anonymousCodes, PoolCycleCalendar poolCycles, ListingViewAssembler views,
            ListingNotifier notifier, ListingEvents events, IdGenerator ids, AuditLogger auditLogger,
            TransactionOperations bizTransaction, Clock clock) {
        this.listings = listings;
        this.declarations = declarations;
        this.enterprises = enterprises;
        this.sectorStatus = sectorStatus;
        this.buyers = buyers;
        this.anonymousCodes = anonymousCodes;
        this.poolCycles = poolCycles;
        this.views = views;
        this.notifier = notifier;
        this.events = events;
        this.ids = ids;
        this.auditLogger = auditLogger;
        this.bizTransaction = bizTransaction;
        this.clock = clock;
    }

    /**
     * 列表里的一家企业。
     *
     * @param enterpriseName 企业名称；企业档案里查不到时为 null
     * @param profile        画像（待审核的是等待审核的那一版，别的是现行的）；没有画像时为 null
     */
    public record Item(Listing listing, String enterpriseName, ProfileView profile) {
    }

    /**
     * 一家企业的详情。
     *
     * @param canReview 现在能不能审核：待审核，而且登录的人有操作权限
     * @param canDelist 现在能不能下架：已上架，而且登录的人有操作权限
     */
    public record Detail(ListingView view, String enterpriseName, boolean canReview, boolean canDelist) {
    }

    /** 一家企业在一个购买主体那里的匿名编号。 */
    public record CodeItem(long buyerId, String buyerName, String codeSuffix) {
    }

    /**
     * 上架情况列表的一页。给了状态：这个状态的企业，按进入这个状态的时间从新到旧；没给：全部，按企业标识从大到小。
     *
     * @param cursor 上一页返回的 nextCursor；第一页传 null。换了筛选条件要从第一页重新取
     */
    public KeysetPage<Item> page(ListingStatus status, String cursor, int pageSize) {
        Permissions.require(Feature.OP_ENTERPRISES, AccessLevel.READ);
        ListingService.requirePageSize(pageSize);
        boolean first = cursor == null || cursor.isBlank();
        List<Listing> rows;
        if (status == null) {
            long beforeId = first ? Long.MAX_VALUE : (Long) KeysetCursor.decode(cursor, Long.class).get(0);
            rows = listings.pageAll(beforeId, pageSize + 1);
        } else if (first) {
            rows = listings.pageByStatus(status, null, 0, pageSize + 1);
        } else {
            List<Object> after = KeysetCursor.decode(cursor, LocalDateTime.class, Long.class);
            rows = listings.pageByStatus(status, (LocalDateTime) after.get(0), (Long) after.get(1), pageSize + 1);
        }
        boolean more = rows.size() > pageSize;
        List<Listing> shown = more ? rows.subList(0, pageSize) : rows;
        String next = null;
        if (more) {
            Listing last = shown.get(pageSize - 1);
            next = KeysetCursor.encode(status == null ? List.of(last.enterpriseId())
                    : List.of(last.statusChangedAt(), last.enterpriseId()));
        }
        List<Long> enterpriseIds = shown.stream().map(Listing::enterpriseId).toList();
        Map<Long, String> names = new LinkedHashMap<>();
        enterprises.findByIds(enterpriseIds).forEach(profile -> names.put(profile.enterpriseId(), profile.name()));
        Map<Long, Listing> byId = new LinkedHashMap<>();
        shown.forEach(listing -> byId.put(listing.enterpriseId(), listing));
        List<ListingProfile> wanted = listings.openProfilesOf(enterpriseIds).stream().filter(profile -> {
            Listing listing = byId.get(profile.enterpriseId());
            int version = listing.pendingProfileVersion() != null ? listing.pendingProfileVersion()
                    : listing.profileVersion();
            return profile.version() == version;
        }).toList();
        Map<Long, ProfileView> profiles = views.profiles(wanted);
        List<Item> items = new ArrayList<>();
        for (Listing listing : shown) {
            items.add(new Item(listing, names.get(listing.enterpriseId()), profiles.get(listing.enterpriseId())));
        }
        return new KeysetPage<>(items, next);
    }

    /** 一家企业的上架情况。没有上架记录报 3770。查看留痕。 */
    public Detail detail(long enterpriseId) {
        Permissions.require(Feature.OP_ENTERPRISES, AccessLevel.READ);
        Listing listing = require(enterpriseId);
        auditLogger.record(AuditEvent.of(AuditAction.DATA_QUERY).object(ListingSupport.OBJECT_LISTING, enterpriseId)
                .targetEnterprise(enterpriseId).summary("查看下游企业的上架情况和画像").build());
        return detailOf(listing);
    }

    /**
     * 对待审核的上架申请下结论。
     *
     * @param note 审核意见；不通过时必填（3782），会给企业看
     */
    public Detail review(long enterpriseId, ReviewConclusion conclusion, String note) {
        CurrentUser operator = Permissions.require(Feature.OP_ENTERPRISES, AccessLevel.OPERATE);
        Listing before = require(enterpriseId);
        ListingStatus target = ListingStateMachine.target(before.status(), conclusion.transition(),
                ListingActor.OPERATOR);
        String text = note(note);
        if (conclusion == ReviewConclusion.REJECT && text == null) {
            throw new BizException(ListingErrorCode.LISTING_REASON_REQUIRED);
        }
        if (conclusion == ReviewConclusion.APPROVE && ListingService.exited(sectorStatus.find(enterpriseId))) {
            throw new BizException(ListingErrorCode.LISTING_ENTERPRISE_EXITED);
        }
        int pendingVersion = before.pendingProfileVersion();
        ListingProfile pending = listings.findProfile(enterpriseId, pendingVersion)
                .orElseThrow(() -> new IllegalStateException("待审核的上架申请没有画像"));
        int targetCount = listings.targets(enterpriseId).size();

        AuditEvent.Builder event = AuditEvent.of(AuditAction.LISTING_REVIEW)
                .object(ListingSupport.OBJECT_LISTING, enterpriseId).targetEnterprise(enterpriseId)
                .summary("上架审核：" + conclusion.label());
        if (text != null) {
            event.reason(text);
        }
        ListingChange change = auditLogger.call(event.build(), op -> bizTransaction.execute(tx -> {
            LocalDateTime now = EnterpriseTime.now(clock);
            boolean approve = conclusion == ReviewConclusion.APPROVE;
            Listing after = before.moved(target, approve ? before.requestedMode() : ListingMode.NONE, null,
                    approve ? pendingVersion : before.profileVersion(), null, before.latestProfileVersion(), now)
                    .reviewed(conclusion, text, operator.userId(), now);
            if (!listings.update(before, after, now)) {
                throw new BizException(ListingErrorCode.LISTING_STATUS_CONFLICT);
            }
            if (approve) {
                if (before.profileVersion() > 0) {
                    listings.changeProfileState(enterpriseId, before.profileVersion(), ProfileState.EFFECTIVE,
                            ProfileState.SUPERSEDED, null, now);
                }
                requireChanged(listings.changeProfileState(enterpriseId, pendingVersion, ProfileState.PENDING,
                        ProfileState.EFFECTIVE, now, now));
                declarations.applyVersion(enterpriseId, pendingVersion, pending.categories(), now,
                        poolCycles.nextCycleStart(now), now);
                anonymousCodes.generateFor(enterpriseId);
            } else {
                requireChanged(listings.changeProfileState(enterpriseId, pendingVersion, ProfileState.PENDING,
                        ProfileState.REJECTED, null, now));
                listings.replaceTargets(enterpriseId, List.of(), now);
            }
            String summary = approve
                    ? "上架审核通过：" + ListingSupport.modeText(after.mode(), targetCount) + "；画像第 "
                            + pendingVersion + " 版生效"
                    : "上架审核不通过：" + text;
            ListingChange created = ListingSupport.change(ids.nextId(), ListingChangeType.STATUS,
                    conclusion.transition(), before, after, pendingVersion, summary, approve ? now : null,
                    ListingActor.OPERATOR, operator, now);
            listings.insertChange(created);
            notifier.reviewResult(after, conclusion);
            op.before(ListingSupport.values(before, targetCount, null));
            op.after(ListingSupport.values(after, approve ? targetCount : 0, approve ? pending : null));
            return created;
        }));
        events.publish(change);
        return detailOf(require(enterpriseId));
    }

    /** 运营把一家已上架的企业从名录下架。要写原因（3782），会给企业看。 */
    public Detail delist(long enterpriseId, String reason) {
        CurrentUser operator = Permissions.require(Feature.OP_ENTERPRISES, AccessLevel.OPERATE);
        Listing before = require(enterpriseId);
        ListingStateMachine.target(before.status(), ListingTransition.DELIST, ListingActor.OPERATOR);
        String text = note(reason);
        if (text == null) {
            throw new BizException(ListingErrorCode.LISTING_REASON_REQUIRED);
        }
        AuditEvent event = AuditEvent.of(AuditAction.LISTING_REVIEW).object(ListingSupport.OBJECT_LISTING, enterpriseId)
                .targetEnterprise(enterpriseId).summary("运营下架：从名录下架").reason(text).build();
        ListingChange change = auditLogger.call(event,
                op -> bizTransaction.execute(tx -> delistInTransaction(before, DelistReason.OPERATOR, text, operator,
                        op)));
        events.publish(change);
        return detailOf(require(enterpriseId));
    }

    /**
     * 企业退出了板块：已上架的自动下架（SM-05 的“已上架 → 已下架”里“退出”那一种）。不是已上架的什么也不做，所以可以重复调用。
     * 内部入口，由 {@link ListingExitListener} 调用；留痕记在系统任务名下。
     *
     * @return 这一次有没有下架
     */
    public boolean delistOnExit(long enterpriseId) {
        Listing before = listings.find(enterpriseId).orElse(null);
        if (before == null || !before.listed()) {
            return false;
        }
        ListingStateMachine.target(before.status(), ListingTransition.DELIST, ListingActor.SYSTEM);
        AuditEvent event = AuditEvent.of(AuditAction.LISTING_REVIEW).object(ListingSupport.OBJECT_LISTING, enterpriseId)
                .targetEnterprise(enterpriseId).summary("企业退出板块，从名录下架").build();
        ListingChange[] change = new ListingChange[1];
        try {
            AuditActors.runAs(AuditActor.system(TASK_EXIT_DELIST), () -> change[0] = auditLogger.call(event,
                    op -> bizTransaction.execute(tx -> delistInTransaction(before, DelistReason.EXIT, null, null,
                            op))));
        } catch (BizException e) {
            if (e.errorCode() != ListingErrorCode.LISTING_STATUS_CONFLICT) {
                throw e;
            }
            // 刚好被别的操作改了（比如运营同时下架）：重新看一眼，还是已上架就再来一次
            return delistOnExit(enterpriseId);
        }
        events.publish(change[0]);
        return true;
    }

    /** 一家企业的变更记录，新的在前。 */
    public KeysetPage<ListingChange> changes(long enterpriseId, String cursor, int pageSize) {
        Permissions.require(Feature.OP_ENTERPRISES, AccessLevel.READ);
        return ListingService.changePage(listings, enterpriseId, cursor, pageSize);
    }

    /**
     * 一家企业在各个购买主体那里的匿名编号，按购买主体的标识升序。没有上架记录报 3770。
     * 实名和编号的对应关系只在平台内部，每次查看留痕。
     */
    public KeysetPage<CodeItem> anonymousCodes(long enterpriseId, String cursor, int pageSize) {
        Permissions.require(Feature.OP_ENTERPRISES, AccessLevel.READ);
        ListingService.requirePageSize(pageSize);
        require(enterpriseId);
        auditLogger.record(AuditEvent.of(AuditAction.DATA_QUERY).object(ListingSupport.OBJECT_LISTING, enterpriseId)
                .targetEnterprise(enterpriseId).summary("查看下游企业在各生产厂家那里的匿名编号").build());
        long afterBuyerId = cursor == null || cursor.isBlank() ? 0
                : (Long) KeysetCursor.decode(cursor, Long.class).get(0);
        List<StoredCode> rows = anonymousCodes.page(enterpriseId, afterBuyerId, pageSize + 1);
        boolean more = rows.size() > pageSize;
        List<StoredCode> shown = more ? rows.subList(0, pageSize) : rows;
        Map<Long, String> names = new LinkedHashMap<>();
        if (!shown.isEmpty()) {
            buyers.findByIds(shown.stream().map(StoredCode::buyerId).toList())
                    .forEach(buyer -> names.put(buyer.buyerId(), buyer.name()));
        }
        List<CodeItem> items = shown.stream()
                .map(code -> new CodeItem(code.buyerId(), names.get(code.buyerId()), code.codeSuffix())).toList();
        return new KeysetPage<>(items, more ? KeysetCursor.encode(List.of(shown.get(pageSize - 1).buyerId())) : null);
    }

    /** 下架要做的写库动作，要在事务里调用。actor 为 null 是系统做的。 */
    private ListingChange delistInTransaction(Listing before, DelistReason reason, String note, CurrentUser actor,
            AuditOperation op) {
        long enterpriseId = before.enterpriseId();
        LocalDateTime now = EnterpriseTime.now(clock);
        int targetCount = listings.targets(enterpriseId).size();
        Listing after = before.moved(ListingStatus.DELISTED, ListingMode.NONE, null, before.profileVersion(), null,
                before.latestProfileVersion(), now).delisted(reason, note, now);
        if (!listings.update(before, after, now)) {
            throw new BizException(ListingErrorCode.LISTING_STATUS_CONFLICT);
        }
        listings.replaceTargets(enterpriseId, List.of(), now);
        ListingChange created = ListingSupport.change(ids.nextId(), ListingChangeType.STATUS,
                ListingTransition.DELIST, before, after, null,
                reason.label() + "，从名录下架" + (note == null ? "" : "：" + note), now, reason.actor(), actor, now);
        listings.insertChange(created);
        op.before(ListingSupport.values(before, targetCount, null));
        op.after(ListingSupport.values(after, 0, null));
        return created;
    }

    private Detail detailOf(Listing listing) {
        boolean operate = Permissions.has(Feature.OP_ENTERPRISES, AccessLevel.OPERATE);
        String name = enterprises.find(listing.enterpriseId()).map(EnterpriseProfile::name).orElse(null);
        return new Detail(views.view(listing, EnterpriseTime.now(clock)), name,
                operate && listing.status() == ListingStatus.PENDING, operate && listing.listed());
    }

    private Listing require(long enterpriseId) {
        return listings.find(enterpriseId).orElseThrow(() -> new BizException(ListingErrorCode.LISTING_NOT_FOUND));
    }

    /** 审核意见、下架原因：去掉首尾空白，空的当没有填；最多 {@value #MAX_NOTE_LENGTH} 个字。 */
    private static String note(String raw) {
        String text = EnterpriseText.optional(raw);
        if (text != null && text.length() > MAX_NOTE_LENGTH) {
            throw new BizException(CommonErrorCode.INVALID_FIELD_FORMAT, "最多 " + MAX_NOTE_LENGTH + " 个字");
        }
        return text;
    }

    private static void requireChanged(boolean changed) {
        if (!changed) {
            throw new BizException(ListingErrorCode.LISTING_STATUS_CONFLICT);
        }
    }
}
