package com.sdp.common.error;

/**
 * 错误码的分段，见 PRD 08 第 10.3 节。
 */
public enum ErrorCategory {

    SUCCESS("成功", 0, 0),
    AUTH("鉴权与签名", 1000, 1999),
    REQUEST_FORMAT("请求格式", 2000, 2999),
    BUSINESS_STATE("业务状态", 3000, 3999),
    RATE_LIMIT("限流与配额", 4000, 4999),
    INTERNAL("平台内部", 5000, 5999);

    private final String label;
    private final int from;
    private final int to;

    ErrorCategory(String label, int from, int to) {
        this.label = label;
        this.from = from;
        this.to = to;
    }

    public String label() {
        return label;
    }

    public static ErrorCategory of(int code) {
        for (ErrorCategory category : values()) {
            if (code >= category.from && code <= category.to) {
                return category;
            }
        }
        throw new IllegalArgumentException("错误码不在任何分段内：" + code);
    }
}
