package com.sdp.enterprise;

import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;

/**
 * 人写的依据、说明这类文字，进库和进审计之前统一收一下。
 */
public final class EnterpriseText {

    /** 依据、说明最长多少个字符。库里的列和审计的文字上限都是 512，留一点余量。 */
    public static final int MAX_LENGTH = 500;

    private EnterpriseText() {
    }

    /**
     * 去掉首尾空白；空的当没有（null）。超过 {@link #MAX_LENGTH} 个字符按参数格式错误拒绝，不悄悄截断。
     */
    public static String optional(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String trimmed = text.trim();
        if (trimmed.length() > MAX_LENGTH) {
            throw new BizException(CommonErrorCode.INVALID_FIELD_FORMAT, "依据或说明最长 " + MAX_LENGTH + " 个字符");
        }
        return trimmed;
    }
}
