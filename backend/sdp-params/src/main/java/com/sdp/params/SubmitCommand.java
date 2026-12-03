package com.sdp.params;

import java.time.LocalDateTime;

/**
 * 提交一条变更。提交人不在里面：永远取当前登录的人。
 *
 * @param paramType         变更类型编码
 * @param objectKey         对象键
 * @param value             变更后的内容
 * @param reason            变更原因，必填
 * @param effectiveMode     生效方式
 * @param effectiveAt       生效时间（东八区）；指定时间生效时必填，复核通过后即生效时不填
 * @param announceDays      提前公告的天数，1 到 60；不填时放宽类取要求的最少天数、收紧类取 7 天。
 *                          关闭了提前公告、或者这条变更不用公告的不填。没有“填 0”这种填法
 * @param announceOffReason 关闭提前公告的原因；关闭时必填，没有关闭的不填
 * @param announceOff       是不是关闭提前公告：只有收紧类的变更可以关闭。不填按不关闭
 */
public record SubmitCommand(String paramType, String objectKey, String value, String reason,
        EffectiveMode effectiveMode, LocalDateTime effectiveAt, Integer announceDays, String announceOffReason,
        Boolean announceOff) {

    /** 不关闭提前公告的。 */
    public SubmitCommand(String paramType, String objectKey, String value, String reason,
            EffectiveMode effectiveMode, LocalDateTime effectiveAt, Integer announceDays) {
        this(paramType, objectKey, value, reason, effectiveMode, effectiveAt, announceDays, null, null);
    }

    boolean announceOffRequested() {
        return Boolean.TRUE.equals(announceOff);
    }

    /** 不带内容和原因。 */
    @Override
    public String toString() {
        return "SubmitCommand[" + paramType + ":" + objectKey + "]";
    }
}
