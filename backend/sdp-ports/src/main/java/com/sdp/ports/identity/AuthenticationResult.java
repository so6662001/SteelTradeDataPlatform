package com.sdp.ports.identity;

import com.sdp.common.auth.LoginAccount;

/**
 * 解析登录凭据的结果。
 *
 * <p>“没有带凭据”和“凭据无效”对业务来说都是没有登录；分开是因为后者要留痕（有人拿着伪造、被改过或过期的凭据来）。
 */
public final class AuthenticationResult {

    public enum Status {
        /** 请求里没有登录凭据 */
        NO_CREDENTIALS,
        /** 有凭据，但验证不过 */
        REJECTED,
        /** 验证通过 */
        AUTHENTICATED
    }

    /** 凭据为什么无效。只用于留痕和排查，不返回给调用接口的人。 */
    public enum RejectReason {
        /** 格式不对 */
        MALFORMED,
        /** 签名不对：伪造的，或内容被改过 */
        INVALID_SIGNATURE,
        /** 已过期 */
        EXPIRED,
        /** 凭据本身没问题，但账号不存在或已经停用 */
        ACCOUNT_UNAVAILABLE
    }

    private static final AuthenticationResult NO_CREDENTIALS = new AuthenticationResult(Status.NO_CREDENTIALS, null,
            null);

    private final Status status;
    private final LoginAccount account;
    private final RejectReason rejectReason;

    private AuthenticationResult(Status status, LoginAccount account, RejectReason rejectReason) {
        this.status = status;
        this.account = account;
        this.rejectReason = rejectReason;
    }

    public static AuthenticationResult noCredentials() {
        return NO_CREDENTIALS;
    }

    public static AuthenticationResult rejected(RejectReason reason) {
        if (reason == null) {
            throw new IllegalArgumentException("reason 不能为空");
        }
        return new AuthenticationResult(Status.REJECTED, null, reason);
    }

    public static AuthenticationResult authenticated(LoginAccount account) {
        if (account == null) {
            throw new IllegalArgumentException("account 不能为空");
        }
        return new AuthenticationResult(Status.AUTHENTICATED, account, null);
    }

    public Status status() {
        return status;
    }

    public boolean authenticated() {
        return status == Status.AUTHENTICATED;
    }

    /** 登录的账号；只有验证通过时有，否则为 null。 */
    public LoginAccount account() {
        return account;
    }

    /** 凭据无效的原因；只有 {@link Status#REJECTED} 时有，否则为 null。 */
    public RejectReason rejectReason() {
        return rejectReason;
    }

    @Override
    public String toString() {
        return "AuthenticationResult[" + status + (rejectReason != null ? ", " + rejectReason : "")
                + (account != null ? ", " + account : "") + "]";
    }
}
