package com.sdp.app.biz.params;

import com.sdp.params.EffectiveMode;
import com.sdp.params.SubmitCommand;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.OffsetDateTime;

/**
 * 提交变更的请求（契约的 ParamSubmitRequest）。谁提交的从登录态来，不从请求里来。
 * 这里只查“有没有填”；取值合不合要求、生效时间和公告天数对不对、能不能关闭提前公告、关闭的原因填没填，都在服务层查。
 */
public record ParamSubmitRequest(
        @NotBlank String paramType,
        @NotBlank String objectKey,
        @NotBlank String value,
        @NotBlank String reason,
        @NotNull EffectiveMode effectiveMode,
        OffsetDateTime effectiveAt,
        Integer announceDays,
        Boolean announceOff,
        String announceOffReason) {

    SubmitCommand toCommand() {
        return new SubmitCommand(paramType, objectKey, value, reason, effectiveMode, ParamTimes.fromApi(effectiveAt),
                announceDays, announceOffReason, announceOff);
    }
}
