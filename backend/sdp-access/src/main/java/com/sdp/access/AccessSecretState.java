package com.sdp.access;

import java.time.LocalDate;

/**
 * 平台运营后台“接入应用与密钥状态”里“密钥状态”一列（PG-O02，原型 admin/enterprises.html）：正常、30 日内到期、已停用。
 * “已过有效期”原型没有，是这里加的〔开发设计〕：应用没停用但密钥过了有效期，网关已经不认它了，不能还显示成“30 日内到期”。
 */
public enum AccessSecretState {

    NORMAL("正常"),

    EXPIRING_SOON("30 日内到期"),

    EXPIRED("已过有效期"),

    DISABLED("已停用");

    /** 离到期不到多少天算“快到期”。取自原型的“30 日内到期”，PRD 08 没有这一项参数。 */
    public static final int EXPIRING_SOON_DAYS = 30;

    private final String label;

    AccessSecretState(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /**
     * @param status    应用的状态
     * @param expiresOn 现行密钥有效期的最后一天
     * @param today     今天（东八区）
     */
    public static AccessSecretState of(AccessAppStatus status, LocalDate expiresOn, LocalDate today) {
        if (status == AccessAppStatus.DISABLED) {
            return DISABLED;
        }
        if (expiresOn == null || expiresOn.isBefore(today)) {
            return EXPIRED;
        }
        return expiresOn.isAfter(today.plusDays(EXPIRING_SOON_DAYS)) ? NORMAL : EXPIRING_SOON;
    }
}
