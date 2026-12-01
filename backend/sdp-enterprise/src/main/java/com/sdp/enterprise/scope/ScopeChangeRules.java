package com.sdp.enterprise.scope;

import com.sdp.common.error.BizException;
import com.sdp.enterprise.EnterpriseText;
import com.sdp.enterprise.qualification.RegisteredCategory;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 可见范围变更里“能不能”的规则，都是纯计算：给什么算什么，不读写任何东西。
 *
 * <ul>
 *   <li>减少（SM-02“开始 → 待复核”的条件，UP-117、OP-26）：要减少的都是这家企业自己现在有效的资格大类；
 *       不能把资格大类全部去掉（全部移出走撤销资格）；同一个大类不能同时有两张没有办完的变更单；
 *       发起之前要确认受影响的内容；运营发起的要写原因和生效日期。</li>
 *   <li>增加（“开始 → 待资格审核”）：要增加的大类还没有登记着，也没有另一张没有办完的变更单。</li>
 *   <li>复核（“待复核 → 待生效”的条件）：复核人不是发起人；通过时生效日要定下来而且不早于今天；驳回要写原因。</li>
 *   <li>撤回（“待复核 → 已撤回”）：只有发起的一方。</li>
 * </ul>
 */
public final class ScopeChangeRules {

    /** 一张变更单最多多少个大类。 */
    public static final int MAX_CATEGORIES = 30;

    private static final DateTimeFormatter NO_DATE = DateTimeFormatter.BASIC_ISO_DATE;

    private ScopeChangeRules() {
    }

    /**
     * 核对要减少的大类，返回它们现在登记的内容（按给的顺序）。
     *
     * @param codes          要减少的大类编码
     * @param valid          这家企业自己现在有效的资格大类
     * @param openCodes      已经被没有办完的变更单占着的大类
     * @param pendingRemoval 其中是“减少”、等着移出的大类
     * @throws BizException 3913 没有选、太多、重复、不是现在有效的；3916 已经有一张没有办完的；3914 减完一个不剩
     */
    public static List<RegisteredCategory> reducible(List<String> codes, Collection<RegisteredCategory> valid,
            Set<String> openCodes, Set<String> pendingRemoval) {
        if (codes == null || codes.isEmpty() || codes.size() > MAX_CATEGORIES) {
            throw new BizException(ScopeChangeErrorCode.SCOPE_CHANGE_CATEGORY_NOT_ACTIVE);
        }
        Map<String, RegisteredCategory> byCode = new LinkedHashMap<>();
        valid.forEach(category -> byCode.put(category.categoryCode(), category));
        Set<String> seen = new HashSet<>();
        List<RegisteredCategory> chosen = new ArrayList<>();
        for (String code : codes) {
            RegisteredCategory category = code == null ? null : byCode.get(code);
            if (category == null || !seen.add(code)) {
                throw new BizException(ScopeChangeErrorCode.SCOPE_CHANGE_CATEGORY_NOT_ACTIVE);
            }
            chosen.add(category);
        }
        if (seen.stream().anyMatch(openCodes::contains)) {
            throw new BizException(ScopeChangeErrorCode.SCOPE_CHANGE_ALREADY_OPEN);
        }
        // 已经定了要移出、还没到生效日的也算走了：两张变更单各减一部分，合起来不能把大类减光
        boolean anyLeft = byCode.keySet().stream()
                .anyMatch(code -> !seen.contains(code) && !pendingRemoval.contains(code));
        if (!anyLeft) {
            throw new BizException(ScopeChangeErrorCode.SCOPE_CHANGE_REMOVES_ALL);
        }
        return chosen;
    }

    /**
     * 核对要增加的大类：还没有登记着，也没有另一张没有办完的变更单。
     *
     * @param codes      要增加的大类编码（大类本身对不对由资格申报的规则查）
     * @param registered 这家企业现在登记着的大类（过了有效期的也算：续期走到期复核，不走增加）
     * @throws BizException 3917 已经登记着；3916 已经有一张没有办完的
     */
    public static void requireAddable(Collection<String> codes, Set<String> registered, Set<String> openCodes) {
        if (codes.stream().anyMatch(registered::contains)) {
            throw new BizException(ScopeChangeErrorCode.SCOPE_CHANGE_CATEGORY_REGISTERED);
        }
        if (codes.stream().anyMatch(openCodes::contains)) {
            throw new BizException(ScopeChangeErrorCode.SCOPE_CHANGE_ALREADY_OPEN);
        }
    }

    /** 减少之前要确认受影响的内容，否则报 3915。 */
    public static void requireImpactConfirmed(boolean confirmed) {
        if (!confirmed) {
            throw new BizException(ScopeChangeErrorCode.SCOPE_CHANGE_IMPACT_NOT_CONFIRMED);
        }
    }

    /** 运营发起要写原因：去掉首尾空白，空的报 3924；太长报 2003。 */
    public static String requireReason(String reason) {
        String text = EnterpriseText.optional(reason);
        if (text == null) {
            throw new BizException(ScopeChangeErrorCode.SCOPE_CHANGE_REASON_REQUIRED);
        }
        return text;
    }

    /**
     * 发起时填的生效日期。
     *
     * @param required 是不是必填（运营发起的必填；厂家发起的不填，复核时定）
     * @throws BizException 3920 必填却没有填，或者早于今天
     */
    public static LocalDate effectiveOnSubmit(LocalDate given, LocalDate today, boolean required) {
        if (given == null ? required : given.isBefore(today)) {
            throw new BizException(ScopeChangeErrorCode.SCOPE_CHANGE_EFFECTIVE_DATE_INVALID);
        }
        return given;
    }

    /**
     * 复核通过时定下来的生效日：复核人给了用给的，没给用发起时填的；增加的变更单都没有时是当天
     * （新大类已经过了资格审核和复核，没有要等的）。
     *
     * @throws BizException 3920 定不下来，或者早于今天
     */
    public static LocalDate effectiveOnApprove(ScopeChangeType type, LocalDate given, LocalDate submitted,
            LocalDate today) {
        LocalDate effective = given != null ? given : submitted;
        if (effective == null && type == ScopeChangeType.ADD) {
            effective = today;
        }
        if (effective == null || effective.isBefore(today)) {
            throw new BizException(ScopeChangeErrorCode.SCOPE_CHANGE_EFFECTIVE_DATE_INVALID);
        }
        return effective;
    }

    /** 复核人不能是发起人（OP-26），否则报 3921。厂家发起的，运营谁复核都不是发起人。 */
    public static void requireAnotherReviewer(ScopeChange change, long reviewerId) {
        if (change.origin() == ScopeChangeOrigin.OPERATOR && change.submittedBy() == reviewerId) {
            throw new BizException(ScopeChangeErrorCode.SCOPE_CHANGE_REVIEWER_SAME);
        }
    }

    /** 驳回要写原因：去掉首尾空白，空的报 3922；太长报 2003。 */
    public static String requireRejectReason(String note) {
        String text = EnterpriseText.optional(note);
        if (text == null) {
            throw new BizException(ScopeChangeErrorCode.SCOPE_CHANGE_REJECT_REASON_REQUIRED);
        }
        return text;
    }

    /**
     * 撤回只能由发起的一方做，否则报 3919：厂家发起的由这家企业的企业管理员（哪一位都行），运营发起的只能是发起的那个人。
     *
     * @param byMill 现在要撤回的是不是厂家这一边
     * @param userId 现在要撤回的人
     */
    public static void requireInitiator(ScopeChange change, boolean byMill, long userId) {
        boolean initiator = byMill ? change.origin() == ScopeChangeOrigin.MILL
                : change.origin() == ScopeChangeOrigin.OPERATOR && change.submittedBy() == userId;
        if (!initiator) {
            throw new BizException(ScopeChangeErrorCode.SCOPE_CHANGE_NOT_INITIATOR);
        }
    }

    /** 给人看的变更单编号：SC-发起日期-变更单标识的后六位。只是好念，查变更单一律用变更单标识。 */
    public static String changeNo(long changeId, LocalDate day) {
        return "SC-" + NO_DATE.format(day) + "-" + String.format("%06d", changeId % 1_000_000);
    }

    /**
     * 短期内反复增减同一个大类的厂家（OP-26、US-O06）：窗口里已执行的变更单按（企业，大类）归到一起，
     * 增加和减少合起来达到 threshold 次的算。
     *
     * @param executed   窗口里已执行的变更单
     * @param categories 变更单标识 → 它涉及的大类
     * @return 企业标识小的在前，同一家企业按大类编码；每一项里的轨迹按生效日从早到晚
     */
    public static List<FrequentChange> frequent(Collection<ScopeChange> executed,
            Map<Long, List<ScopeChangeCategory>> categories, int threshold) {
        Map<String, List<ScopeChange>> groups = new LinkedHashMap<>();
        for (ScopeChange change : executed) {
            for (ScopeChangeCategory category : categories.getOrDefault(change.changeId(), List.of())) {
                groups.computeIfAbsent(change.enterpriseId() + "/" + category.categoryCode(),
                        key -> new ArrayList<>()).add(change);
            }
        }
        List<FrequentChange> found = new ArrayList<>();
        groups.forEach((key, steps) -> {
            if (steps.size() >= Math.max(threshold, 1)) {
                List<ScopeChange> ordered = steps.stream().sorted(Comparator
                        .comparing(ScopeChange::effectiveDate).thenComparing(ScopeChange::changeId)).toList();
                ScopeChange latest = ordered.get(ordered.size() - 1);
                found.add(new FrequentChange(latest.enterpriseId(), latest.enterpriseName(),
                        key.substring(key.indexOf('/') + 1), ordered));
            }
        });
        found.sort(Comparator.comparing(FrequentChange::enterpriseId).thenComparing(FrequentChange::categoryCode));
        return found;
    }

    /**
     * 一家厂家对一个大类的反复增减。
     *
     * @param enterpriseName 最近一张变更单上的企业名称
     * @param steps          窗口里已执行的变更单，早的在前
     */
    public record FrequentChange(long enterpriseId, String enterpriseName, String categoryCode,
            List<ScopeChange> steps) {
    }
}
