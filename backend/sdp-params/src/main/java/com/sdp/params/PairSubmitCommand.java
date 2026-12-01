package com.sdp.params;

import java.time.LocalDateTime;

/**
 * 提交一张“两项一起改”的变更单：同时调大格子阈值 k（disclosure.k）和最小回补批量（disclosure.minBackfillBatch）。
 * 提交人不在里面：永远取当前登录的人。
 *
 * @param kValue                格子阈值 k 的新值
 * @param minBackfillBatchValue 最小回补批量的新值
 * @param reason                变更原因，必填，两条变更共用
 * @param effectiveMode         生效方式，两条变更共用
 * @param effectiveAt           生效时间（东八区）；指定时间生效时必填，复核通过后即生效时不填
 * @param announceDays          提前公告的天数；不填时取要求的最少天数
 */
public record PairSubmitCommand(String kValue, String minBackfillBatchValue, String reason,
        EffectiveMode effectiveMode, LocalDateTime effectiveAt, Integer announceDays) {

    /** 不带取值和原因。 */
    @Override
    public String toString() {
        return "PairSubmitCommand[disclosure.k + disclosure.minBackfillBatch]";
    }
}
