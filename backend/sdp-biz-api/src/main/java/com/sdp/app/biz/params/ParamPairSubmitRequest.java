package com.sdp.app.biz.params;

import com.sdp.params.EffectiveMode;
import com.sdp.params.PairSubmitCommand;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.OffsetDateTime;

/**
 * 提交“一起改”的变更单的请求（契约的 ParamPairSubmitRequest）：格子阈值 k 的新值，加上 k_价、最小回补批量里的
 * 一项或两项的新值。谁提交的从登录态来，不从请求里来。这里只查“有没有填”；k_价和最小回补批量至少要有一项、
 * 只用于调大、取值范围、参数之间的约束、生效时间、提前公告的天数和关闭公告的原因，都在服务层查。
 */
public record ParamPairSubmitRequest(
        @NotBlank String kValue,
        String minBackfillBatchValue,
        @NotBlank String reason,
        @NotNull EffectiveMode effectiveMode,
        OffsetDateTime effectiveAt,
        Integer announceDays,
        String kPriceValue,
        Boolean announceOff,
        String announceOffReason) {

    PairSubmitCommand toCommand() {
        return new PairSubmitCommand(kValue, blankToNull(kPriceValue), blankToNull(minBackfillBatchValue), reason,
                effectiveMode, ParamTimes.fromApi(effectiveAt), announceDays, announceOffReason, announceOff);
    }

    /** 没放进变更单的一项，页面可能传空串。 */
    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text;
    }
}
