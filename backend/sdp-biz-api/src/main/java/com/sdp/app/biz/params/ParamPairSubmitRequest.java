package com.sdp.app.biz.params;

import com.sdp.params.EffectiveMode;
import com.sdp.params.PairSubmitCommand;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.OffsetDateTime;

/**
 * 提交“两项一起改”的变更单的请求（契约的 ParamPairSubmitRequest）：格子阈值 k 和最小回补批量各一个新值。
 * 谁提交的从登录态来，不从请求里来。这里只查“有没有填”；只用于收紧、取值范围、参数之间的约束、生效时间和公告天数，
 * 都在服务层查。
 */
public record ParamPairSubmitRequest(
        @NotBlank String kValue,
        @NotBlank String minBackfillBatchValue,
        @NotBlank String reason,
        @NotNull EffectiveMode effectiveMode,
        OffsetDateTime effectiveAt,
        Integer announceDays) {

    PairSubmitCommand toCommand() {
        return new PairSubmitCommand(kValue, minBackfillBatchValue, reason, effectiveMode,
                ParamTimes.fromApi(effectiveAt), announceDays);
    }
}
