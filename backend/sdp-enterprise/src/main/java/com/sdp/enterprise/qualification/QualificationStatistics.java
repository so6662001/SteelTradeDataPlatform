package com.sdp.enterprise.qualification;

import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.Permissions;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.qualification.QualificationCategoryLookup.CategoryOption;
import com.sdp.enterprise.qualification.QualificationOpsViews.CategoryStat;
import com.sdp.enterprise.qualification.QualificationOpsViews.GrantedBuyers;
import com.sdp.enterprise.qualification.QualificationOpsViews.QualificationOverview;
import com.sdp.enterprise.qualification.QualificationOpsViews.QualificationStats;
import com.sdp.enterprise.qualification.QualificationOpsViews.RejectReason;
import com.sdp.enterprise.qualification.persistence.biz.JdbcQualificationApplicationStore;
import com.sdp.enterprise.qualification.persistence.biz.JdbcQualificationApplicationStore.OpenCount;
import com.sdp.enterprise.qualification.persistence.biz.JdbcQualificationStore;
import com.sdp.enterprise.qualification.persistence.biz.JdbcQualificationStore.StatusCount;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 运营后台“厂家资格审核”页的指标卡和“按资格品类统计”（US-O04：按资格品类统计申请量、通过率、在审时长）。
 *
 * <p>都是现算的，不落表：申请和资格都不是大表。为了不让一次统计读太多，每个状态最多看最近
 * {@link #APPLICATION_CAP} 份申请、最多看 {@link #QUALIFICATION_CAP} 份有效的资格，超过时结果里标明“只按一部分算的”。
 *
 * <p>T-M1-23 补的三样也是在已经读出来的行上算的，没有新的读申请、读资格的语句：
 * <ul>
 *   <li>“驳回的主要原因”：驳回的申请上记着的四项审核内容里，被判为不满足的次数最多的那一项，
 *       见 {@link #mainRejectReasons}；</li>
 *   <li>“合计”一行：每份申请只算一次；</li>
 *   <li>“已取得资格的厂家”按购买主体归并：把已通过的资格逐批问 {@link QualificationGroupLookup#principalsOf}，
 *       同一个购买主体下的算一个，见 {@link BuyerMerge}。</li>
 * </ul>
 */
public class QualificationStatistics {

    /** 通过率、在审时长、按品类的申请量看最近多少天提交的申请（原型：近 90 天）。 */
    public static final int RECENT_DAYS = 90;

    static final int APPLICATION_CAP = 2000;
    static final int QUALIFICATION_CAP = 5000;

    private static final int BATCH = JdbcQualificationStore.MAX_IDS;

    private final JdbcQualificationStore qualifications;
    private final JdbcQualificationApplicationStore applications;
    private final QualificationCategoryLookup categories;
    private final QualificationGroupLookup groups;
    private final QualificationProperties properties;
    private final Clock clock;

    public QualificationStatistics(JdbcQualificationStore qualifications,
            JdbcQualificationApplicationStore applications, QualificationCategoryLookup categories,
            QualificationGroupLookup groups, QualificationProperties properties, Clock clock) {
        this.qualifications = qualifications;
        this.applications = applications;
        this.categories = categories;
        this.groups = groups;
        this.properties = properties;
        this.clock = clock;
    }

    /** 页面顶上的指标卡。 */
    public QualificationOverview overview() {
        Permissions.require(Feature.OP_QUALIFICATION_REVIEW, AccessLevel.READ);
        LocalDateTime now = EnterpriseTime.now(clock);
        LocalDate today = now.toLocalDate();
        long pendingFirst = 0;
        long pendingSecond = 0;
        long renewals = 0;
        LocalDateTime oldest = null;
        for (OpenCount count : applications.countOpen()) {
            if (count.status() == ApplicationStatus.PENDING_FIRST) {
                pendingFirst += count.count();
                oldest = oldest == null || count.earliest().isBefore(oldest) ? count.earliest() : oldest;
            } else if (count.status() == ApplicationStatus.PENDING_SECOND) {
                pendingSecond += count.count();
            }
            if (count.type() == ApplicationType.RENEWAL) {
                renewals += count.count();
            }
        }
        long steelOnly = 0;
        long nonSteelOnly = 0;
        long both = 0;
        for (StatusCount count : qualifications.countByStatus()) {
            if (count.status() != QualificationStatus.APPROVED) {
                continue;
            }
            if (count.hasSteel() && count.hasNonSteel()) {
                both += count.count();
            } else if (count.hasSteel()) {
                steelOnly += count.count();
            } else if (count.hasNonSteel()) {
                nonSteelOnly += count.count();
            }
        }
        int window = properties.renewalWindowDays();
        LocalDateTime since = now.minusDays(RECENT_DAYS);
        List<QualificationApplication> passed = applications.submittedSince(ApplicationStatus.APPROVED, since,
                APPLICATION_CAP);
        List<QualificationApplication> rejected = applications.submittedSince(ApplicationStatus.REJECTED, since,
                APPLICATION_CAP);
        Average hours = new Average();
        passed.forEach(hours::add);
        rejected.forEach(hours::add);
        return new QualificationOverview(pendingFirst, oldest, pendingSecond,
                qualifications.countExpiring(today.plusDays(window)), window, renewals, steelOnly, nonSteelOnly, both,
                RECENT_DAYS, passed.size(), rejected.size(), hours.value(),
                passed.size() >= APPLICATION_CAP || rejected.size() >= APPLICATION_CAP, grantedBuyers());
    }

    /**
     * “已取得资格的厂家”按购买主体归并以后的数。看的是和企业数同一批资格（状态是已通过的），一批
     * {@value JdbcQualificationStore#MAX_IDS} 份，按（状态，资格标识）索引从大到小翻；每批问一次这些企业各自算在谁名下。
     *
     * @return 归并关系读不到时为 null
     */
    private GrantedBuyers grantedBuyers() {
        BuyerMerge merge = new BuyerMerge();
        long beforeId = Long.MAX_VALUE;
        int seen = 0;
        boolean truncated = true;
        while (seen < QUALIFICATION_CAP) {
            List<MillQualification> batch = qualifications.pageByStatus(QualificationStatus.APPROVED, beforeId, BATCH);
            Optional<Map<Long, Long>> principals = groups
                    .principalsOf(batch.stream().map(MillQualification::enterpriseId).toList());
            if (principals.isEmpty()) {
                return null;
            }
            Map<Long, Long> principalOf = principals.get();
            for (MillQualification row : batch) {
                merge.add(row, principalOf.getOrDefault(row.enterpriseId(), row.enterpriseId()));
            }
            seen += batch.size();
            if (batch.size() < BATCH) {
                truncated = false;
                break;
            }
            beforeId = batch.get(batch.size() - 1).qualificationId();
        }
        return merge.result(truncated);
    }

    /**
     * 按资格品类统计：最近 {@link #RECENT_DAYS} 天的申请量、通过、驳回、在审、平均在审时长、驳回的主要原因，以及现在有效的厂家数；
     * 另有钢材、非钢材两行小计和一行合计。
     *
     * <p>去重的办法：一份申请申报几个品类就在几个品类各计一次；小计里，申报了钢材的申请在“钢材小计”计一次、申报了非钢材的在
     * “非钢材小计”计一次（两类都报的两边各一次）；合计里每份申请只计一次。所以合计不等于各品类之和，有两类都报的申请时
     * 也不等于两行小计之和。厂家数同理：合计是现在资格有效、至少登记着一个有效大类的企业数，一家只算一次。
     */
    public QualificationStats byCategory() {
        Permissions.require(Feature.OP_QUALIFICATION_REVIEW, AccessLevel.READ);
        LocalDateTime now = EnterpriseTime.now(clock);
        LocalDateTime since = now.minusDays(RECENT_DAYS);
        Map<String, Tally> tallies = new LinkedHashMap<>();
        Tally steel = new Tally(true);
        Tally nonSteel = new Tally(false);
        Tally total = new Tally(true);
        boolean truncated = false;
        for (ApplicationStatus status : ApplicationStatus.values()) {
            List<QualificationApplication> rows = applications.submittedSince(status, since, APPLICATION_CAP);
            truncated |= rows.size() >= APPLICATION_CAP;
            for (int from = 0; from < rows.size(); from += BATCH) {
                List<QualificationApplication> batch = rows.subList(from, Math.min(rows.size(), from + BATCH));
                Map<Long, List<ApplicationCategory>> declared = applications.latestCategories(batch);
                for (QualificationApplication application : batch) {
                    for (ApplicationCategory category : declared.getOrDefault(application.applicationId(),
                            List.of())) {
                        tallies.computeIfAbsent(category.categoryCode(), code -> new Tally(category.steel()))
                                .count(application);
                    }
                    if (application.hasSteel()) {
                        steel.count(application);
                    }
                    if (application.hasNonSteel()) {
                        nonSteel.count(application);
                    }
                    total.count(application);
                }
            }
        }
        truncated |= countQualified(now.toLocalDate(), tallies, steel, nonSteel, total);

        Map<String, CategoryOption> catalog = categories.lookup(tallies.keySet());
        List<CategoryStat> stats = new ArrayList<>();
        // 先按品类树的顺序列可以申报的大类（没有申请的也列出来），再列品类树里已经没有的
        for (CategoryOption option : categories.declarable()) {
            Tally tally = tallies.remove(option.code());
            stats.add((tally == null ? new Tally(option.steel()) : tally).stat(option.code(), option.name()));
        }
        tallies.forEach((code, tally) -> stats.add(tally.stat(code, QualificationSupport.categoryName(catalog, code))));
        return new QualificationStats(RECENT_DAYS, stats, steel.stat(null, "钢材小计"),
                nonSteel.stat(null, "非钢材小计"), total.stat(null, "合计"), truncated);
    }

    /** 数现在资格有效的厂家：各大类各有几家，钢材、非钢材各有几家，合起来有几家。返回是不是没数完。 */
    private boolean countQualified(LocalDate today, Map<String, Tally> tallies, Tally steel, Tally nonSteel,
            Tally total) {
        long beforeId = Long.MAX_VALUE;
        int seen = 0;
        while (seen < QUALIFICATION_CAP) {
            List<MillQualification> batch = qualifications.pageByStatus(QualificationStatus.APPROVED, beforeId, BATCH);
            List<MillQualification> valid = batch.stream().filter(row -> row.validOn(today)).toList();
            Map<Long, List<RegisteredCategory>> registered = qualifications
                    .categoriesOf(valid.stream().map(MillQualification::qualificationId).toList());
            for (MillQualification qualification : valid) {
                boolean hasSteel = false;
                boolean hasNonSteel = false;
                for (RegisteredCategory category : registered.getOrDefault(qualification.qualificationId(),
                        List.of())) {
                    if (!category.validOn(today)) {
                        continue;
                    }
                    tallies.computeIfAbsent(category.categoryCode(), code -> new Tally(category.steel())).qualified++;
                    hasSteel |= category.steel();
                    hasNonSteel |= !category.steel();
                }
                steel.qualified += hasSteel ? 1 : 0;
                nonSteel.qualified += hasNonSteel ? 1 : 0;
                total.qualified += hasSteel || hasNonSteel ? 1 : 0;
            }
            seen += batch.size();
            if (batch.size() < BATCH) {
                return false;
            }
            beforeId = batch.get(batch.size() - 1).qualificationId();
        }
        return true;
    }

    /**
     * “驳回的主要原因”怎么定（依据里没有写，取最简单、说得清的做法，OQ 里登记了）：
     * 数每一项审核内容被判为不满足的次数，次数最多的就是主要原因；并列最多的都算，按四项审核内容固定的先后
     * （{@link ReviewCheck} 的顺序，也就是审核弹窗里的顺序）列出来；一项不满足的都没有记时没有主要原因。
     *
     * @param unsatisfied 审核内容 → 有几份驳回的申请在这一项上被判为不满足
     */
    static List<RejectReason> mainRejectReasons(Map<ReviewCheck, Long> unsatisfied) {
        long top = 0;
        for (Long count : unsatisfied.values()) {
            top = Math.max(top, count == null ? 0 : count);
        }
        List<RejectReason> main = new ArrayList<>();
        if (top <= 0) {
            return main;
        }
        for (ReviewCheck check : ReviewCheck.values()) {
            Long count = unsatisfied.get(check);
            if (count != null && count == top) {
                main.add(new RejectReason(check, top));
            }
        }
        return main;
    }

    /**
     * 把已通过的资格按购买主体归并着数。一个购买主体用它本部企业的标识代表；同一个代表下的几份资格算一个，
     * 钢材、非钢材取并集。和按企业数的那三个数一样，两类都没有的不算。
     */
    static final class BuyerMerge {

        private static final int STEEL = 1;
        private static final int NON_STEEL = 2;

        private final Map<Long, Integer> kinds = new HashMap<>();

        /**
         * @param principal 这份资格的企业算在哪个购买主体名下（那个购买主体的本部企业；没有被归并的是它自己）
         */
        void add(MillQualification qualification, long principal) {
            int kind = (qualification.hasSteel() ? STEEL : 0) | (qualification.hasNonSteel() ? NON_STEEL : 0);
            kinds.merge(principal, kind, (left, right) -> left | right);
        }

        GrantedBuyers result(boolean truncated) {
            long steelOnly = 0;
            long nonSteelOnly = 0;
            long both = 0;
            for (int kind : kinds.values()) {
                if (kind == (STEEL | NON_STEEL)) {
                    both++;
                } else if (kind == STEEL) {
                    steelOnly++;
                } else if (kind == NON_STEEL) {
                    nonSteelOnly++;
                }
            }
            return new GrantedBuyers(steelOnly + nonSteelOnly + both, steelOnly, nonSteelOnly, both, truncated);
        }
    }

    /** 有了结论的申请平均在审多少小时：从第一次提交到有结论。 */
    private static final class Average {
        private long minutes;
        private long count;

        void add(QualificationApplication application) {
            if (application.decidedAt() != null) {
                minutes += Duration.between(application.firstSubmittedAt(), application.decidedAt()).toMinutes();
                count++;
            }
        }

        Double value() {
            return count == 0 ? null : Math.round(minutes / 6.0 / count) / 10.0;
        }
    }

    private static final class Tally {
        private final boolean steel;
        private final Average hours = new Average();
        private long applied;
        private long passed;
        private long rejected;
        private long inReview;
        private long qualified;
        private final Map<ReviewCheck, Long> unsatisfied = new EnumMap<>(ReviewCheck.class);
        private long rejectedUnclassified;

        Tally(boolean steel) {
            this.steel = steel;
        }

        void count(QualificationApplication application) {
            applied++;
            if (application.status() == ApplicationStatus.APPROVED) {
                passed++;
            } else if (application.status() == ApplicationStatus.REJECTED) {
                rejected++;
                countRejectReasons(application);
            } else {
                inReview++;
            }
            hours.add(application);
        }

        /** 一份驳回的申请：四项审核内容里记成不满足的各计一次；一项都没有记成不满足的算“归不了类”。 */
        private void countRejectReasons(QualificationApplication application) {
            boolean any = false;
            for (Map.Entry<ReviewCheck, Boolean> check : application.reviewChecks().entrySet()) {
                if (Boolean.FALSE.equals(check.getValue())) {
                    unsatisfied.merge(check.getKey(), 1L, Long::sum);
                    any = true;
                }
            }
            if (!any) {
                rejectedUnclassified++;
            }
        }

        CategoryStat stat(String code, String name) {
            return new CategoryStat(code, name, steel, applied, passed, rejected, inReview, hours.value(), qualified,
                    mainRejectReasons(unsatisfied), rejectedUnclassified);
        }
    }
}
