package com.sdp.ports.support;

/**
 * 写日志和 toString 时用的脱敏。日志里不打印手机号全文、户名、邀请令牌。
 */
public final class Masking {

    private Masking() {
    }

    /** 手机号只留前三位和后四位。 */
    public static String mobile(String mobile) {
        if (mobile == null || mobile.length() < 8) {
            return "***";
        }
        return mobile.substring(0, 3) + "****" + mobile.substring(mobile.length() - 4);
    }

    /** 邮箱只留第一个字符和域名。 */
    public static String email(String email) {
        if (email == null) {
            return "***";
        }
        int at = email.indexOf('@');
        if (at <= 0) {
            return "***";
        }
        return email.charAt(0) + "***" + email.substring(at);
    }

    /** 令牌、凭据只留后四位。 */
    public static String secret(String value) {
        if (value == null || value.length() <= 4) {
            return "***";
        }
        return "***" + value.substring(value.length() - 4);
    }
}
