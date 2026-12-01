package com.sdp.enterprise.scope;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 可见范围变更给页面看的内容（PG-U10 的变更单、PG-O04 的列表和监控）。
 */
public final class ScopeChangeViews {

    private ScopeChangeViews() {
    }

    /**
     * 变更单涉及的一个大类，带上名称。
     *
     * @param categoryName 大类现在的名称；品类树里已经没有这个编码时用编码本身
     * @param productNames 和 productIds 一一对应；品类树里已经没有的品名用标识本身
     * @param impact       减少：去掉这个大类受影响的内容；增加的为 null
     */
    public record CategoryView(String categoryCode, String categoryName, boolean steel, List<Long> productIds,
            List<String> productNames, ScopeImpact impact) {
    }

    /**
     * 一张变更单。
     *
     * @param impact       减少：各大类受影响内容的合计；增加的为 null
     * @param reviewable   登录的人现在能不能复核它
     * @param withdrawable 登录的人（厂家看是本企业）现在能不能撤回它
     */
    public record ChangeView(ScopeChange change, List<CategoryView> categories, ScopeImpact impact,
            boolean reviewable, boolean withdrawable) {
    }

    /** 一张变更单连同它的操作记录（早的在前）。 */
    public record ChangeDetail(ChangeView view, List<ScopeChangeRecord> records) {
    }

    /** 减少之前看的受影响内容：逐个大类和合计。只算不存。 */
    public record ImpactPreview(List<CategoryView> categories, ScopeImpact total) {
    }

    /** 厂家提交增加时的一个大类。 */
    public record AddCategory(String categoryCode, List<Long> productIds) {
    }

    /** 厂家提交增加时的一份自产证明。 */
    public record AddMaterial(long materialId, long itemId, String categoryCode) {
    }

    /** 可见范围里一个大类现在的情况。 */
    public enum CategoryState {
        /** 现在看得到。 */
        EFFECTIVE,
        /** 申请增加，还没有生效。 */
        APPLYING,
        /** 现在看得到，已经有一张减少它的变更单没有办完。 */
        PENDING_REMOVAL
    }

    /** 大类是谁带来的。 */
    public enum SourceKind {
        /** 主体企业自己的资格。 */
        SELF,
        /** 集团里别的成员企业的资格。 */
        GROUP_MEMBER
    }

    /**
     * 一个购买主体的可见范围里的一个大类（PG-O04 列表的一行）。
     *
     * @param applicationNo        最近一次登记它的申请的编号；查不到为 null
     * @param validFrom            有效期自；申请中的为 null
     * @param validTo              有效期至；申请中的为 null
     * @param pendingChangeId      没有办完的变更单；没有为 null
     * @param pendingEffectiveDate 那张变更单定下来的生效日；没有定为 null
     * @param categoryPool         品类有效池的家数；数据池没有来源为 null
     */
    public record BuyerCategory(String categoryCode, String categoryName, boolean steel, long sourceEnterpriseId,
            String sourceEnterpriseName, SourceKind sourceKind, String applicationNo, List<Long> productIds,
            List<String> productNames, LocalDate validFrom, LocalDate validTo, CategoryState state,
            Long pendingChangeId, LocalDate pendingEffectiveDate, Integer categoryPool) {
    }

    /**
     * 一个购买主体现在的可见范围。
     *
     * @param group           是不是集团（不止一家成员企业）
     * @param memberCount     成员企业数，主体企业也算
     * @param poolEnterprises 数据池里的企业数；数据池没有来源为 null
     * @param pendingChanges  没有办完的变更单数
     */
    public record BuyerScope(long buyerId, String buyerName, boolean group, int memberCount,
            List<BuyerCategory> categories, Integer poolEnterprises, int pendingChanges) {
    }

    /**
     * 可见范围管理的指标卡。
     *
     * @param outOfScopeRequests       窗口里对范围外品类的请求次数
     * @param outOfScopeEnterprises    这些请求来自几家企业
     * @param frequentChangeEnterprises 窗口里反复增减资格大类的厂家数
     * @param lowPoolBuyers            品类有效池不足的购买主体数；数据池没有来源为 null
     */
    public record Overview(long pendingQualification, long pendingReview, long pendingEffective,
            long outOfScopeRequests, long outOfScopeEnterprises, int frequentChangeEnterprises,
            boolean lowPoolAvailable, Integer lowPoolBuyers) {
    }

    /**
     * 监控：窗口里一个账号对一个范围外大类的请求。
     *
     * @param account 账号给人看的名字
     * @param entry   入口给人看的名字
     */
    public record OutOfScopeItem(long enterpriseId, String enterpriseName, String account, String categoryCode,
            String categoryName, String entry, long count, LocalDateTime lastAt) {
    }

    /** 监控：对范围外品类的请求。 */
    public record OutOfScopeView(int windowDays, List<OutOfScopeItem> items) {
    }

    /**
     * 监控：一家厂家对一个大类的反复增减。
     *
     * @param steps       窗口里已执行的变更单，早的在前
     * @param exportFiles 期间的导出文件数；导出没有来源为 null
     */
    public record FrequentItem(long enterpriseId, String enterpriseName, String categoryCode, String categoryName,
            List<ScopeChange> steps, Integer exportFiles) {
    }

    /** 监控：短期内反复增减资格大类的厂家。 */
    public record FrequentView(int windowDays, int threshold, List<FrequentItem> items) {
    }

    /** 监控：品类有效池不足的一项，带上大类名称。 */
    public record LowPoolItem(CategoryPoolLookup.LowPool pool, String categoryName) {
    }

    /** 监控：品类有效池不足的购买主体。数据池没有来源时 available 是 false、items 是空的。 */
    public record LowPoolView(boolean available, List<LowPoolItem> items) {
    }
}
