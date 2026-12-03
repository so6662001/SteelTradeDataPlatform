package com.sdp.enterprise.qualification;

import com.sdp.enterprise.qualification.QualificationCategoryLookup.CategoryOption;
import com.sdp.ports.certification.CertificationStatus;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 运营后台“厂家资格审核”页用到的几种结果。
 */
public final class QualificationOpsViews {

    private QualificationOpsViews() {
    }

    /**
     * 申请列表里的一行。
     *
     * @param view    申请和最近一次提交申报的大类、品牌（列表里不带证明材料）
     * @param hints   系统提示，一条一句话
     * @param catalog 申报的大类在品类树里现在的情况，取名称用
     */
    public record ApplicationListItem(ApplicationView view, List<String> hints, Map<String, CategoryOption> catalog) {

        public ApplicationListItem {
            hints = List.copyOf(hints);
            catalog = Map.copyOf(catalog);
        }
    }

    /**
     * 一份申请的详情（审核弹窗）。
     *
     * @param view                申请和最近一次提交申报的内容
     * @param qualification       所属的资格
     * @param registered          这家厂家现在登记着的资格大类（到期复核时对照用）
     * @param items               材料清单的全部项（停用的也在，申请可能是停用以前交的）
     * @param catalog             申报的、登记的大类在品类树里现在的情况，连同各自的品名
     * @param hints               系统提示
     * @param brandClashes        申报的品牌里已经登记在别的厂家名下的：品牌行标识 → 那家厂家的名称
     * @param certificationStatus 企业在货袋子的认证状态；认证服务没有接入或者查不到为 null
     * @param businessScope       企业营业执照上的经营范围，取自企业认证，只读；认证服务没有接入、查不到这家企业、
     *                            或者认证结果里没有经营范围为 null
     * @param records             这份资格的审核与变更记录，新的在前
     */
    public record ApplicationDetail(ApplicationView view, MillQualification qualification,
            List<RegisteredCategory> registered, List<MaterialItem> items, Map<String, CategoryOption> catalog,
            List<String> hints, Map<Long, String> brandClashes, CertificationStatus certificationStatus,
            String businessScope, List<ReviewRecord> records) {

        public ApplicationDetail {
            registered = List.copyOf(registered);
            items = List.copyOf(items);
            catalog = Map.copyOf(catalog);
            hints = List.copyOf(hints);
            brandClashes = Map.copyOf(brandClashes);
            records = List.copyOf(records);
        }
    }

    /**
     * “到期复核与资格状态”里的一行。
     *
     * @param categories    现在登记着的资格大类
     * @param openRenewal   还没有结论的到期复核；没有为 null
     * @param remainingDays 离有效期至还有几天（过了是负数）
     * @param signals       复核信号，一条一句话
     * @param catalog       登记的大类在品类树里现在的情况，取名称用
     */
    public record QualificationListItem(MillQualification qualification, List<RegisteredCategory> categories,
            QualificationApplication openRenewal, Long remainingDays, List<String> signals,
            Map<String, CategoryOption> catalog) {

        public QualificationListItem {
            categories = List.copyOf(categories);
            signals = List.copyOf(signals);
            catalog = Map.copyOf(catalog);
        }
    }

    /** “到期复核与资格状态”看哪一部分。 */
    public enum QualificationListScope {
        /** 已通过、有效期至在提醒期以内（含已经过了、还没有被到期任务处理的），最早到期的在前。 */
        EXPIRING,
        /** 取得过资格的全部，新的在前。 */
        GRANTED,
        /** 已暂停的。 */
        SUSPENDED,
        /** 已到期的。 */
        EXPIRED,
        /** 已撤销的。 */
        REVOKED
    }

    /**
     * 页面顶上的指标卡。
     *
     * @param pendingFirst        待初审的申请数
     * @param oldestPendingFirst  待初审里最早的一份是什么时候提交的；没有为 null
     * @param pendingSecond       待复核的申请数
     * @param expiringSoon        已通过、有效期至在提醒期以内的资格数
     * @param expiringWindowDays  提醒期是到期前几天
     * @param renewalInProgress   还没有结论的到期复核数
     * @param grantedSteelOnly    已通过的资格里只有钢材大类的（按企业数，一家企业一份资格）
     * @param grantedNonSteelOnly 只有非钢材大类的（按企业数）
     * @param grantedBoth         两类都有的（按企业数）
     * @param recentDays          通过率、平均在审时长看最近多少天提交的申请
     * @param recentPassed        这些天里通过的份数
     * @param recentRejected      这些天里驳回的份数
     * @param averageReviewHours  这些天里有了结论的申请平均在审多少小时；没有为 null
     * @param recentTruncated     申请太多、只按最近的一部分算的
     * @param grantedBuyers       同一批已通过的资格按购买主体归并以后的数；读不到购买主体和集团归并关系时为 null
     */
    public record QualificationOverview(long pendingFirst, LocalDateTime oldestPendingFirst, long pendingSecond,
            long expiringSoon, int expiringWindowDays, long renewalInProgress, long grantedSteelOnly,
            long grantedNonSteelOnly, long grantedBoth, int recentDays, long recentPassed, long recentRejected,
            Double averageReviewHours, boolean recentTruncated, GrantedBuyers grantedBuyers) {
    }

    /**
     * “已取得资格的厂家”按购买主体归并以后的数（原型：按购买主体统计，同一集团归并为一个）。
     *
     * <p>和企业数看的是同一批资格（状态是已通过的）、用的是资格上同一个“有没有钢材、有没有非钢材”的标记；区别只在：
     * 归并已生效的同一个购买主体下的几家企业算一个，它的钢材、非钢材取各成员的并集。待复核、已解除的归并不算。
     * 所以 {@code total} 不会比企业数多，没有集团归并时两边相等。
     *
     * @param total        取得资格的购买主体数，等于下面三项之和
     * @param steelOnly    各成员合起来只有钢材大类的
     * @param nonSteelOnly 各成员合起来只有非钢材大类的
     * @param both         各成员合起来两类都有的
     * @param truncated    已通过的资格太多、只按一部分算的
     */
    public record GrantedBuyers(long total, long steelOnly, long nonSteelOnly, long both, boolean truncated) {
    }

    /**
     * 按资格品类的统计。一份申请申报多个品类的，在每个品类各计一次；小计、合计按申请份数去重。
     *
     * @param days      看最近多少天提交的申请
     * @param total     “合计”一行：每份申请只算一次，不管它申报了几个品类、是不是钢材非钢材都有，所以不等于各品类之和，
     *                  也不一定等于两行小计之和；厂家数是现在资格有效、至少登记着一个有效大类的企业数，一家算一次
     * @param truncated 申请或资格太多、只按一部分算的
     */
    public record QualificationStats(int days, List<CategoryStat> categories, CategoryStat steelTotal,
            CategoryStat nonSteelTotal, CategoryStat total, boolean truncated) {

        public QualificationStats {
            categories = List.copyOf(categories);
        }
    }

    /**
     * 一个资格品类（或者一行小计、合计）的统计。
     *
     * @param categoryCode         大类编码；小计、合计为 null
     * @param name                 大类名称；小计是“钢材小计”“非钢材小计”，合计是“合计”
     * @param steel                是不是钢材；合计一行不分钢材非钢材，固定是 true（照原型），不要拿它判断
     * @param applied              申请量
     * @param inReview             在审（待初审、待补充、待复核）
     * @param averageReviewHours   有了结论的申请平均在审多少小时；没有为 null
     * @param qualifiedMills       现在资格有效、登记了这个大类的厂家数
     * @param mainRejectReasons    驳回的主要原因：这一行里驳回的申请，初审时四项审核内容里哪一项被判为不满足的次数最多；
     *                             并列最多的都列出来，按四项审核内容固定的先后；没有一份驳回的申请记了不满足的项时是空的
     * @param rejectedUnclassified 这一行里驳回的申请有几份没有记任何不满足的项（理由只写在依据里，归不了类）
     */
    public record CategoryStat(String categoryCode, String name, boolean steel, long applied, long passed,
            long rejected, long inReview, Double averageReviewHours, long qualifiedMills,
            List<RejectReason> mainRejectReasons, long rejectedUnclassified) {

        public CategoryStat {
            mainRejectReasons = List.copyOf(mainRejectReasons);
        }
    }

    /**
     * 驳回的一种原因和它出现的次数。
     *
     * @param check 初审时被判为不满足的那一项审核内容
     * @param count 这一行里有几份驳回的申请在这一项上被判为不满足；一份申请有几项不满足的，在每一项各计一次
     */
    public record RejectReason(ReviewCheck check, long count) {

        /** 给人看的说法：原型审核弹窗里这一项的叫法，加上不满足时选的那个答案。 */
        public String label() {
            return check.label() + "：" + check.unsatisfiedLabel();
        }
    }
}
