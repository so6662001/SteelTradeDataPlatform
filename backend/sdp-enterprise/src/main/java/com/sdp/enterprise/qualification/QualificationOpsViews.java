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
     * @param records             这份资格的审核与变更记录，新的在前
     */
    public record ApplicationDetail(ApplicationView view, MillQualification qualification,
            List<RegisteredCategory> registered, List<MaterialItem> items, Map<String, CategoryOption> catalog,
            List<String> hints, Map<Long, String> brandClashes, CertificationStatus certificationStatus,
            List<ReviewRecord> records) {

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
     * @param grantedSteelOnly    已通过的资格里只有钢材大类的
     * @param grantedNonSteelOnly 只有非钢材大类的
     * @param grantedBoth         两类都有的
     * @param recentDays          通过率、平均在审时长看最近多少天提交的申请
     * @param recentPassed        这些天里通过的份数
     * @param recentRejected      这些天里驳回的份数
     * @param averageReviewHours  这些天里有了结论的申请平均在审多少小时；没有为 null
     * @param recentTruncated     申请太多、只按最近的一部分算的
     */
    public record QualificationOverview(long pendingFirst, LocalDateTime oldestPendingFirst, long pendingSecond,
            long expiringSoon, int expiringWindowDays, long renewalInProgress, long grantedSteelOnly,
            long grantedNonSteelOnly, long grantedBoth, int recentDays, long recentPassed, long recentRejected,
            Double averageReviewHours, boolean recentTruncated) {
    }

    /**
     * 按资格品类的统计。一份申请申报多个品类的，在每个品类各计一次；小计按申请份数去重。
     *
     * @param days      看最近多少天提交的申请
     * @param truncated 申请或资格太多、只按一部分算的
     */
    public record QualificationStats(int days, List<CategoryStat> categories, CategoryStat steelTotal,
            CategoryStat nonSteelTotal, boolean truncated) {

        public QualificationStats {
            categories = List.copyOf(categories);
        }
    }

    /**
     * 一个资格品类（或者一行小计）的统计。
     *
     * @param categoryCode       大类编码；小计为 null
     * @param name               大类名称；小计是“钢材小计”“非钢材小计”
     * @param applied            申请量
     * @param inReview           在审（待初审、待补充、待复核）
     * @param averageReviewHours 有了结论的申请平均在审多少小时；没有为 null
     * @param qualifiedMills     现在资格有效、登记了这个大类的厂家数
     */
    public record CategoryStat(String categoryCode, String name, boolean steel, long applied, long passed,
            long rejected, long inReview, Double averageReviewHours, long qualifiedMills) {
    }
}
