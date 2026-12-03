package com.sdp.params;

import java.time.LocalDateTime;

/**
 * 提交一张“一起改”的变更单：调大格子阈值 k（disclosure.k），同时调大 k_价（price.kPrice）、
 * 最小回补批量（disclosure.minBackfillBatch）里的一项或两项。提交人不在里面：永远取当前登录的人。
 *
 * @param kValue                格子阈值 k 的新值，必填
 * @param kPriceValue           k_价的新值；这一项不放进变更单的为 null
 * @param minBackfillBatchValue 最小回补批量的新值；这一项不放进变更单的为 null
 * @param reason                变更原因，必填，各项共用
 * @param effectiveMode         生效方式，各项共用
 * @param effectiveAt           生效时间（东八区）；指定时间生效时必填，复核通过后即生效时不填
 * @param announceDays          提前公告的天数，1 到 60；不填按 7 天。关闭了提前公告的不填
 * @param announceOffReason     关闭提前公告的原因；关闭时必填
 * @param announceOff           是不是关闭提前公告。不填按不关闭
 */
public record PairSubmitCommand(String kValue, String kPriceValue, String minBackfillBatchValue, String reason,
        EffectiveMode effectiveMode, LocalDateTime effectiveAt, Integer announceDays, String announceOffReason,
        Boolean announceOff) {

    /** 只放 k 和最小回补批量两项、不关闭提前公告的。 */
    public PairSubmitCommand(String kValue, String minBackfillBatchValue, String reason,
            EffectiveMode effectiveMode, LocalDateTime effectiveAt, Integer announceDays) {
        this(kValue, null, minBackfillBatchValue, reason, effectiveMode, effectiveAt, announceDays, null, null);
    }

    /** 不带取值和原因。 */
    @Override
    public String toString() {
        return "PairSubmitCommand[disclosure.k" + (kPriceValue == null ? "" : " + price.kPrice")
                + (minBackfillBatchValue == null ? "" : " + disclosure.minBackfillBatch") + "]";
    }
}
