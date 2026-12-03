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
import com.sdp.common.paging.KeysetCursor;
import com.sdp.common.paging.KeysetPage;
import com.sdp.common.params.ParamReader;
import com.sdp.common.params.ParamSnapshot;
import com.sdp.common.params.PlatformParams;
import com.sdp.enterprise.EnterpriseText;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.admission.AcceptedCategoryLookup;
import com.sdp.enterprise.admission.CategoryAcceptance;
import com.sdp.enterprise.listing.DeclarationCheckRules.Finding;
import com.sdp.enterprise.listing.ListingRegionLookup.RegionFacts;
import com.sdp.enterprise.listing.persistence.biz.JdbcDeclarationCheckStore;
import com.sdp.enterprise.listing.persistence.biz.JdbcListingStore;
import com.sdp.enterprise.persistence.biz.JdbcEnterpriseStore;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 经营大类申报的核对和跟进（DQ-28、OP-27；PG-O05 的“申报核对”页签）。
 *
 * <p>分两半：
 * <ul>
 *   <li>{@link #check}：内部入口，没有接口。数据处理那一侧按月算出一家企业上传数据的大类分布以后调它，
 *       它按 {@link DeclarationCheckRules} 判断，把结论记到跟进清单里。对不上的新进清单是“待跟进”；
 *       原来在跟进、这次对上了的记为“企业已更正”；已经结束跟进的，这次又有新的对不上的地方就回到“待跟进”。</li>
 *   <li>运营看清单、提醒企业、记录企业的说明。提醒经通知组件发给企业管理员（电话回访只记一笔）。</li>
 * </ul>
 *
 * <p>核对结果只在平台内部用：没有给上游的出口，不改聚合，不算达标和有效带动户的依据。平台不代企业改申报，
 * 企业自己在下游经销端改画像。清单里只有大类和占比，没有数量、金额、明细。
 *
 * <p>权限：看要“非钢材下游准入与申报核对”的查看权限，提醒和记录说明要操作权限。提醒和记录说明留痕，填被操作的企业。
 */
public class DeclarationCheckService {

    /** 列表一页最多多少家。 */
    public static final int MAX_PAGE_SIZE = ListingService.MAX_PAGE_SIZE;

    /** 附言、说明最多多少个字。 */
    public static final int MAX_NOTE_LENGTH = 500;

    private final JdbcDeclarationCheckStore checks;
    private final JdbcListingStore listings;
    private final JdbcEnterpriseStore enterprises;
    private final ListingQueries queries;
    private final AcceptedCategoryLookup categories;
    private final ListingRegionLookup regions;
    private final Supplier<ParamReader> params;
    private final ListingNotifier notifier;
    private final AuditLogger auditLogger;
    private final TransactionOperations bizTransaction;
    private final Clock clock;

    public DeclarationCheckService(JdbcDeclarationCheckStore checks, JdbcListingStore listings,
            JdbcEnterpriseStore enterprises, ListingQueries queries, AcceptedCategoryLookup categories,
            ListingRegionLookup regions, Supplier<ParamReader> params, ListingNotifier notifier,
            AuditLogger auditLogger, TransactionOperations bizTransaction, Clock clock) {
        this.checks = checks;
        this.listings = listings;
        this.enterprises = enterprises;
        this.queries = queries;
        this.categories = categories;
        this.regions = regions;
        this.params = params;
        this.notifier = notifier;
        this.auditLogger = auditLogger;
        this.bizTransaction = bizTransaction;
        this.clock = clock;
    }

    /**
     * 清单里的一家企业，带上页面要的名称。
     *
     * @param enterpriseName 企业名称；企业档案里查不到时为 null
     * @param cityName       画像里的所在地（市）；没有画像时为 null
     * @param categoryNames  用到的大类的名称，键是大类编码；字典里没有的不在里面
     */
    public record Item(DeclarationCheck check, String enterpriseName, String cityName,
            Map<String, String> categoryNames) {
    }

    // ------------------------------------------------------------ 核对（内部入口）

    /**
     * 核对一家企业。阈值取平台参数（连续月数、占比）；企业申报的经营大类取此刻生效的。
     *
     * @param months 这家企业最近各月的大类分布，至少要覆盖阈值那么多个连续的月
     * @return 这家企业现在在清单里的样子；不在清单里（从来没有对不上过）为空
     */
    public Optional<DeclarationCheck> check(long enterpriseId, Collection<MonthlyShares> months) {
        ParamSnapshot snapshot = params.get().snapshot();
        int thresholdMonths = snapshot.intValue(PlatformParams.OTHER_DECLARATION_CHECK_MONTHS);
        int sharePercent = snapshot.intValue(PlatformParams.OTHER_DECLARATION_CHECK_SHARE_PERCENT);
        LocalDateTime now = EnterpriseTime.now(clock);
        List<String> declared = queries.declaredAt(enterpriseId, now).stream()
                .map(CategoryDeclaration::categoryCode).toList();
        Finding finding = DeclarationCheckRules.evaluate(declared, months, thresholdMonths, sharePercent);
        DeclarationCheck existing = checks.find(enterpriseId).orElse(null);
        if (!finding.evaluated() || (existing == null && !finding.mismatched())) {
            return Optional.ofNullable(existing);
        }
        if (existing == null) {
            DeclarationCheck created = new DeclarationCheck(enterpriseId, CheckStatus.FOLLOW_UP, 1,
                    finding.months(), sharePercent, declared, finding.noDataCodes(), finding.undeclaredCodes(),
                    finding.distribution(), 0, null, List.of(), null, null, null, now);
            try {
                checks.insert(created, now);
            } catch (DuplicateKeyException e) {
                throw new BizException(ListingErrorCode.DECLARATION_CHECK_CONFLICT);
            }
            return Optional.of(created);
        }
        DeclarationCheck next = new DeclarationCheck(enterpriseId, statusAfter(existing, finding),
                existing.version() + 1, finding.months(), sharePercent, declared, finding.noDataCodes(),
                finding.undeclaredCodes(), finding.distribution(), existing.remindCount(),
                existing.lastRemindedAt(), existing.lastRemindChannels(), existing.note(), existing.notedBy(),
                existing.notedAt(), now);
        if (!checks.update(existing, next, now)) {
            throw new BizException(ListingErrorCode.DECLARATION_CHECK_CONFLICT);
        }
        return Optional.of(next);
    }

    /**
     * 核对以后的跟进状态。
     * <ul>
     *   <li>这次对上了：原来在跟进的记为“企业已更正”，已经结束的不动；</li>
     *   <li>这次对不上：原来在跟进的不动；“企业已更正”的回到“待跟进”；
     *       “已说明”的，对不上的地方没有超出说明时的范围就不动，多出了新的就回到“待跟进”。</li>
     * </ul>
     */
    static CheckStatus statusAfter(DeclarationCheck existing, Finding finding) {
        if (!finding.mismatched()) {
            return existing.status().open() ? CheckStatus.CORRECTED : existing.status();
        }
        if (existing.status().open()) {
            return existing.status();
        }
        if (existing.status() == CheckStatus.EXPLAINED
                && new HashSet<>(existing.noDataCodes()).containsAll(finding.noDataCodes())
                && new HashSet<>(existing.undeclaredCodes()).containsAll(finding.undeclaredCodes())) {
            return CheckStatus.EXPLAINED;
        }
        return CheckStatus.FOLLOW_UP;
    }

    // ------------------------------------------------------------ 运营

    /**
     * 跟进清单的一页，按企业标识从大到小。
     *
     * @param status 只看这个状态的；null 是全部
     * @param cursor 上一页返回的 nextCursor；第一页传 null。换了筛选条件要从第一页重新取
     */
    public KeysetPage<Item> page(CheckStatus status, String cursor, int pageSize) {
        Permissions.require(Feature.OP_NS_DOWNSTREAM, AccessLevel.READ);
        ListingService.requirePageSize(pageSize);
        long beforeId = cursor == null || cursor.isBlank() ? Long.MAX_VALUE
                : (Long) KeysetCursor.decode(cursor, Long.class).get(0);
        List<DeclarationCheck> rows = status == null ? checks.pageAll(beforeId, pageSize + 1)
                : checks.pageByStatus(status, beforeId, pageSize + 1);
        boolean more = rows.size() > pageSize;
        List<DeclarationCheck> shown = more ? rows.subList(0, pageSize) : rows;
        return new KeysetPage<>(items(shown),
                more ? KeysetCursor.encode(List.of(shown.get(pageSize - 1).enterpriseId())) : null);
    }

    /**
     * 提醒企业核对申报：记一次提醒，状态变成“已提醒”；选了站内信或短信的经通知组件发给企业管理员。
     * 不在清单里报 3784；已经结束跟进的报 3787。
     *
     * @param channels 提醒的方式，至少一种
     * @param message  附言，可以不填；只记在清单里，通知的正文用模板
     */
    public Item remind(long enterpriseId, Collection<RemindChannel> channels, String message) {
        CurrentUser operator = Permissions.require(Feature.OP_NS_DOWNSTREAM, AccessLevel.OPERATE);
        if (channels == null || channels.isEmpty() || channels.stream().anyMatch(Objects::isNull)) {
            throw new BizException(CommonErrorCode.REQUIRED_FIELD_MISSING, "请选择提醒方式");
        }
        List<RemindChannel> chosen = List.copyOf(new LinkedHashSet<>(channels));
        String text = note(message);
        DeclarationCheck before = requireOpen(enterpriseId);
        AuditEvent.Builder event = AuditEvent.of(AuditAction.DECLARATION_CHECK_FOLLOW_UP)
                .object(ListingSupport.OBJECT_DECLARATION_CHECK, enterpriseId).targetEnterprise(enterpriseId)
                .summary("提醒企业核对经营大类申报："
                        + ListingSupport.joined(chosen.stream().map(RemindChannel::label).toList()));
        if (text != null) {
            event.reason(text);
        }
        DeclarationCheck after = auditLogger.call(event.build(), op -> bizTransaction.execute(tx -> {
            LocalDateTime now = EnterpriseTime.now(clock);
            DeclarationCheck next = new DeclarationCheck(enterpriseId, CheckStatus.REMINDED, before.version() + 1,
                    before.months(), before.sharePercent(), before.declaredCodes(), before.noDataCodes(),
                    before.undeclaredCodes(), before.distribution(), before.remindCount() + 1, now, chosen,
                    text != null ? text : before.note(), operator.userId(), now, before.checkedAt());
            if (!checks.update(before, next, now)) {
                throw new BizException(ListingErrorCode.DECLARATION_CHECK_CONFLICT);
            }
            if (chosen.stream().anyMatch(RemindChannel::notifies)) {
                notifier.declarationMismatch(next);
            }
            op.before(values(before));
            op.after(values(next));
            return next;
        }));
        return items(List.of(after)).get(0);
    }

    /**
     * 记录企业的说明。说明必填（3786）。结果选“企业已更正申报”或“企业说明了原因，申报不用改”的结束跟进；
     * 选“继续跟进”的只记下说明，状态不变。不在清单里报 3784；已经结束跟进的报 3787。
     */
    public Item explain(long enterpriseId, ExplainOutcome outcome, String note) {
        CurrentUser operator = Permissions.require(Feature.OP_NS_DOWNSTREAM, AccessLevel.OPERATE);
        if (outcome == null) {
            throw new BizException(CommonErrorCode.REQUIRED_FIELD_MISSING, "请选择结果");
        }
        String text = note(note);
        if (text == null) {
            throw new BizException(ListingErrorCode.DECLARATION_CHECK_NOTE_REQUIRED);
        }
        DeclarationCheck before = requireOpen(enterpriseId);
        AuditEvent event = AuditEvent.of(AuditAction.DECLARATION_CHECK_FOLLOW_UP)
                .object(ListingSupport.OBJECT_DECLARATION_CHECK, enterpriseId).targetEnterprise(enterpriseId)
                .summary("记录企业对经营大类申报的说明：" + outcome.label()).reason(text).build();
        DeclarationCheck after = auditLogger.call(event, op -> bizTransaction.execute(tx -> {
            LocalDateTime now = EnterpriseTime.now(clock);
            DeclarationCheck next = new DeclarationCheck(enterpriseId, outcome.next(before.status()),
                    before.version() + 1, before.months(), before.sharePercent(), before.declaredCodes(),
                    before.noDataCodes(), before.undeclaredCodes(), before.distribution(), before.remindCount(),
                    before.lastRemindedAt(), before.lastRemindChannels(), text, operator.userId(), now,
                    before.checkedAt());
            if (!checks.update(before, next, now)) {
                throw new BizException(ListingErrorCode.DECLARATION_CHECK_CONFLICT);
            }
            op.before(values(before));
            op.after(values(next));
            return next;
        }));
        return items(List.of(after)).get(0);
    }

    // ------------------------------------------------------------ 内部

    private DeclarationCheck requireOpen(long enterpriseId) {
        DeclarationCheck check = checks.find(enterpriseId)
                .orElseThrow(() -> new BizException(ListingErrorCode.DECLARATION_CHECK_NOT_FOUND));
        if (!check.status().open()) {
            throw new BizException(ListingErrorCode.DECLARATION_CHECK_CLOSED);
        }
        return check;
    }

    private static String note(String raw) {
        String text = EnterpriseText.optional(raw);
        if (text != null && text.length() > MAX_NOTE_LENGTH) {
            throw new BizException(CommonErrorCode.INVALID_FIELD_FORMAT, "最多 " + MAX_NOTE_LENGTH + " 个字");
        }
        return text;
    }

    private static AuditValues values(DeclarationCheck check) {
        return AuditValues.builder().put("跟进状态", check.status()).put("提醒次数", check.remindCount())
                .putCodes("申报了但没有数据的大类", check.noDataCodes())
                .putCodes("上传了但没有申报的大类", check.undeclaredCodes()).build();
    }

    private List<Item> items(List<DeclarationCheck> shown) {
        if (shown.isEmpty()) {
            return List.of();
        }
        List<Long> enterpriseIds = shown.stream().map(DeclarationCheck::enterpriseId).toList();
        Map<Long, String> names = new LinkedHashMap<>();
        enterprises.findByIds(enterpriseIds).forEach(profile -> names.put(profile.enterpriseId(), profile.name()));

        Map<Long, Listing> listingById = new LinkedHashMap<>();
        listings.findByIds(enterpriseIds).forEach(listing -> listingById.put(listing.enterpriseId(), listing));
        Map<Long, String> cityCodes = new LinkedHashMap<>();
        for (ListingProfile profile : listings.openProfilesOf(enterpriseIds)) {
            Listing listing = listingById.get(profile.enterpriseId());
            if (listing != null && profile.version() == listing.profileVersion()) {
                cityCodes.put(profile.enterpriseId(), profile.cityCode());
            }
        }
        Map<String, RegionFacts> cities = cityCodes.isEmpty() ? Map.of()
                : regions.findAll(new LinkedHashSet<>(cityCodes.values()));

        Set<String> codes = new LinkedHashSet<>();
        for (DeclarationCheck check : shown) {
            codes.addAll(check.declaredCodes());
            check.distribution().forEach(share -> codes.add(share.categoryCode()));
        }
        Map<String, String> categoryNames = new LinkedHashMap<>();
        if (!codes.isEmpty()) {
            for (CategoryAcceptance category : categories.lookup(codes).values()) {
                if (category.exists()) {
                    categoryNames.put(category.categoryCode(), category.name());
                }
            }
        }
        return shown.stream().map(check -> {
            String cityCode = cityCodes.get(check.enterpriseId());
            RegionFacts city = cityCode == null ? null : cities.get(cityCode);
            return new Item(check, names.get(check.enterpriseId()), city == null ? null : city.name(),
                    categoryNames);
        }).toList();
    }
}
