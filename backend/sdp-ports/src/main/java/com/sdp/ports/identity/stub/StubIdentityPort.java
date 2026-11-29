package com.sdp.ports.identity.stub;

import com.sdp.common.auth.LoginAccount;
import com.sdp.common.context.PortalSide;
import com.sdp.ports.identity.AuthenticationResult;
import com.sdp.ports.identity.AuthenticationResult.RejectReason;
import com.sdp.ports.identity.IdentityDirectoryPort;
import com.sdp.ports.identity.IdentityPort;
import com.sdp.ports.identity.LoginCredentials;
import com.sdp.ports.identity.ProvisionalUpstreamProfile;
import com.sdp.ports.identity.ProvisionalUpstreamProfileSource;
import com.sdp.ports.identity.stub.StubSeedAccounts.SeedAccount;
import com.sdp.ports.support.LocalStub;
import com.sdp.ports.support.StubFaults;
import java.util.List;
import java.util.Optional;

/**
 * 账号与登录端口的本地替身：账号是内置的种子账号，登录凭据是替身自己签发的 Cookie（{@link StubLoginCookie}）。
 *
 * <p>没有密码：在替身的登录页（/stub/identity/login）上点一个种子账号就登录了，所以替身只能用于开发和测试。
 * 没有状态：退出登录只是让浏览器删掉 Cookie，已经发出去的 Cookie 在过期之前仍然有效（真的登录不会这样）。
 *
 * <p>同时实现了临时的 {@link ProvisionalUpstreamProfileSource}，按种子企业给出上游的资格状态。
 *
 * <p>也是账号目录端口（{@link IdentityDirectoryPort}）的替身：目录里就是这些种子账号。
 */
public class StubIdentityPort implements IdentityPort, ProvisionalUpstreamProfileSource, IdentityDirectoryPort,
        LocalStub {

    private final StubLoginCookie cookie;
    private final StubFaults faults = new StubFaults();

    public StubIdentityPort(StubLoginCookie cookie) {
        this.cookie = cookie;
    }

    @Override
    public AuthenticationResult authenticate(LoginCredentials credentials) {
        faults.check();
        if (credentials == null) {
            return AuthenticationResult.noCredentials();
        }
        String value = credentials.cookie(StubLoginCookie.NAME);
        if (value == null || value.isEmpty()) {
            return AuthenticationResult.noCredentials();
        }
        StubLoginCookie.Verification verification = cookie.verify(value);
        if (!verification.ok()) {
            return AuthenticationResult.rejected(verification.rejectReason());
        }
        Optional<SeedAccount> seed = StubSeedAccounts.find(verification.verified().account());
        if (seed.isEmpty()) {
            return AuthenticationResult.rejected(RejectReason.ACCOUNT_UNAVAILABLE);
        }
        return AuthenticationResult.authenticated(seed.get().toLoginAccount());
    }

    @Override
    public Optional<ProvisionalUpstreamProfile> findUpstreamProfile(long enterpriseId) {
        return StubSeedAccounts.enterprises().stream()
                .filter(enterprise -> enterprise.enterpriseId() == enterpriseId)
                .map(StubSeedAccounts.SeedEnterprise::upstreamProfile)
                .filter(java.util.Objects::nonNull)
                .findFirst();
    }

    @Override
    public List<LoginAccount> listEnterpriseAccounts(long enterpriseId) {
        faults.check();
        if (enterpriseId <= 0) {
            throw new IllegalArgumentException("enterpriseId 必须是正数");
        }
        return StubSeedAccounts.all().stream()
                .filter(seed -> seed.enterprise() != null && seed.enterprise().enterpriseId() == enterpriseId)
                .filter(seed -> !seed.rolesBySide().isEmpty())
                .map(SeedAccount::toLoginAccount)
                .toList();
    }

    @Override
    public List<LoginAccount> listPlatformAccounts() {
        faults.check();
        return StubSeedAccounts.all().stream()
                .filter(seed -> seed.rolesBySide().containsKey(PortalSide.PLATFORM))
                .map(SeedAccount::toLoginAccount)
                .toList();
    }

    @Override
    public StubFaults faults() {
        return faults;
    }

    /** 给一个种子账号签发登录 Cookie 的值。登录页和测试用。 */
    public String issueCookieValue(String account) {
        if (StubSeedAccounts.find(account).isEmpty()) {
            throw new IllegalArgumentException("替身里没有这个种子账号");
        }
        return cookie.issue(account);
    }

    /** 登录 Cookie 的有效期，秒。 */
    public long cookieTtlSeconds() {
        return cookie.ttl().toSeconds();
    }
}
