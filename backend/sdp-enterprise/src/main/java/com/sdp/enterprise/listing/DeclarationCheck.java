package com.sdp.enterprise.listing;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 一家企业的申报核对结果和跟进情况（DQ-28）。只在平台内部用，不对上游展示。
 *
 * @param enterpriseId     企业标识
 * @param status           跟进状态
 * @param version          版本号，从 1 起，每改一次加 1
 * @param months           最近一次核对时已经连续几个月不符
 * @param sharePercent     最近一次核对用的占比阈值（百分比）
 * @param declaredCodes    核对时企业申报的经营大类
 * @param noDataCodes      申报了但这几个月一直没有数据的大类
 * @param undeclaredCodes  没有申报但这几个月每个月的占比都达到阈值的大类
 * @param distribution     这几个月上传数据的大类分布，占比高的在前；占比是这几个月里最低那个月的
 * @param remindCount      提醒过几次
 * @param lastRemindedAt   最近一次提醒的时间
 * @param lastRemindChannels 最近一次提醒的方式
 * @param note             最近一次记录的说明或提醒的附言
 * @param notedBy          最近一次提醒或记录说明的人
 * @param notedAt          最近一次提醒或记录说明的时间
 * @param checkedAt        最近一次核对的时间
 */
public record DeclarationCheck(long enterpriseId, CheckStatus status, long version, int months, int sharePercent,
        List<String> declaredCodes, List<String> noDataCodes, List<String> undeclaredCodes,
        List<CategoryShare> distribution, int remindCount, LocalDateTime lastRemindedAt,
        List<RemindChannel> lastRemindChannels, String note, Long notedBy, LocalDateTime notedAt,
        LocalDateTime checkedAt) {

    public DeclarationCheck {
        declaredCodes = List.copyOf(declaredCodes);
        noDataCodes = List.copyOf(noDataCodes);
        undeclaredCodes = List.copyOf(undeclaredCodes);
        distribution = List.copyOf(distribution);
        lastRemindChannels = List.copyOf(lastRemindChannels);
    }

    /** 上传了没有申报的大类，而且占比连续达到阈值。 */
    public boolean undeclaredUploaded() {
        return !undeclaredCodes.isEmpty();
    }

    /** 有申报了的大类连续没有数据。 */
    public boolean declaredNoData() {
        return !noDataCodes.isEmpty();
    }

    /** 现在还对不对得上：两种不符都没有了就是对上了。 */
    public boolean mismatched() {
        return undeclaredUploaded() || declaredNoData();
    }
}
