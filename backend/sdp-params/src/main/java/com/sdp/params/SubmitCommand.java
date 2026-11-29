package com.sdp.params;

import java.time.LocalDateTime;

/**
 * 提交一条变更。提交人不在里面：永远取当前登录的人。
 *
 * @param paramType     变更类型编码
 * @param objectKey     对象键
 * @param value         变更后的内容
 * @param reason        变更原因，必填
 * @param effectiveMode 生效方式
 * @param effectiveAt   生效时间（东八区）；指定时间生效时必填，复核通过后即生效时不填
 * @param announceDays  提前公告的天数；不填时取这条变更要求的最少天数
 */
public record SubmitCommand(String paramType, String objectKey, String value, String reason,
        EffectiveMode effectiveMode, LocalDateTime effectiveAt, Integer announceDays) {

    /** 不带内容和原因。 */
    @Override
    public String toString() {
        return "SubmitCommand[" + paramType + ":" + objectKey + "]";
    }
}
