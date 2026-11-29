package com.sdp.ports.identity.stub;

import static com.sdp.ports.support.PortAssertions.assertFailsWith;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.auth.LoginAccount;
import com.sdp.common.context.PortalSide;
import com.sdp.ports.PortErrorCode;
import com.sdp.ports.identity.AuthenticationResult;
import com.sdp.ports.identity.AuthenticationResult.RejectReason;
import com.sdp.ports.identity.AuthenticationResult.Status;
import com.sdp.ports.identity.IdentityPort;
import com.sdp.ports.identity.IdentityPortContract;
import com.sdp.ports.identity.LoginCredentials;
import com.sdp.ports.identity.ProvisionalUpstreamProfile;
import com.sdp.ports.support.MutableClock;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 本地替身通过账号与登录端口的契约测试；另外测替身自己的行为，重点是伪造、篡改、过期的 Cookie 都不认。
 */
class StubIdentityPortTest extends IdentityPortContract {

    private static final byte[] KEY = "0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8);
    private static final byte[] OTHER_KEY = "fedcba9876543210fedcba9876543210".getBytes(StandardCharsets.UTF_8);
    private static final Duration TTL = Duration.ofHours(12);

    private final MutableClock clock = MutableClock.atFixedStart();
    private final StubLoginCookie cookie = new StubLoginCookie(KEY, TTL, clock);
    private final StubIdentityPort stub = new StubIdentityPort(cookie);

    private static LoginCredentials withCookie(String value) {
        return LoginCredentials.ofCookie(StubLoginCookie.NAME, value);
    }

    private static String encode(String text) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }

    private static String decode(String part) {
        return new String(Base64.getUrlDecoder().decode(part), StandardCharsets.UTF_8);
    }

    @Override
    protected IdentityPort port() {
        return stub;
    }

    @Override
    protected LoginCredentials validEnterpriseCredentials() {
        return withCookie(stub.issueCookieValue("dn_admin"));
    }

    @Override
    protected LoginCredentials validPlatformCredentials() {
        return withCookie(stub.issueCookieValue("op_operator"));
    }

    @Override
    protected Map<String, LoginCredentials> invalidCredentials() {
        String valid = stub.issueCookieValue("dn_readonly");
        String[] parts = valid.split("\\.");
        Map<String, LoginCredentials> invalid = new LinkedHashMap<>();
        invalid.put("随手写的", withCookie("i-am-admin"));
        invalid.put("只有账号", withCookie("dn_admin"));
        invalid.put("没有签名", withCookie(parts[0] + "." + parts[1]));
        invalid.put("签名是空的", withCookie(parts[0] + "." + parts[1] + "."));
        invalid.put("把账号改成管理员、签名不动", withCookie(parts[0] + "."
                + encode(decode(parts[1]).replace("dn_readonly", "dn_admin")) + "." + parts[2]));
        invalid.put("别的密钥签的", withCookie(new StubLoginCookie(OTHER_KEY, TTL, clock).issue("dn_admin")));
        invalid.put("签名被截短", withCookie(valid.substring(0, valid.length() - 4)));
        invalid.put("版本号不对", withCookie("v2." + parts[1] + "." + parts[2]));
        invalid.put("不是 Base64", withCookie("v1.***.***"));
        invalid.put("超长", withCookie("v1." + "A".repeat(2000) + "." + parts[2]));
        return invalid;
    }

    @Test
    void 改了内容的Cookie按签名不对拒绝_内容一个字都不解读() {
        String valid = stub.issueCookieValue("dn_readonly");
        String[] parts = valid.split("\\.");
        String tampered = parts[0] + "." + encode(decode(parts[1]).replace("dn_readonly", "op_super")) + "."
                + parts[2];

        AuthenticationResult result = stub.authenticate(withCookie(tampered));

        assertThat(result.status()).isEqualTo(Status.REJECTED);
        assertThat(result.rejectReason()).isEqualTo(RejectReason.INVALID_SIGNATURE);
    }

    @Test
    void 把过期时间改晚_签名对不上() {
        String valid = stub.issueCookieValue("dn_admin");
        String[] parts = valid.split("\\.");
        String[] fields = decode(parts[1]).split("\\|");
        String extended = fields[0] + "|" + fields[1] + "|" + (Long.parseLong(fields[2]) + 86_400_000L) + "|"
                + fields[3];

        assertThat(stub.authenticate(withCookie(parts[0] + "." + encode(extended) + "." + parts[2])).rejectReason())
                .isEqualTo(RejectReason.INVALID_SIGNATURE);
    }

    @Test
    void 别的密钥签的Cookie不认() {
        String foreign = new StubLoginCookie(OTHER_KEY, TTL, clock).issue("op_super");
        assertThat(stub.authenticate(withCookie(foreign)).rejectReason()).isEqualTo(RejectReason.INVALID_SIGNATURE);
    }

    @Test
    void 过了有效期就不认_差一秒也不行() {
        String value = stub.issueCookieValue("dn_admin");
        clock.advance(TTL.minusSeconds(1));
        assertThat(stub.authenticate(withCookie(value)).authenticated()).isTrue();

        clock.advance(Duration.ofSeconds(1));
        AuthenticationResult expired = stub.authenticate(withCookie(value));
        assertThat(expired.status()).isEqualTo(Status.REJECTED);
        assertThat(expired.rejectReason()).isEqualTo(RejectReason.EXPIRED);
    }

    @Test
    void 签发时刻在将来的不认() {
        MutableClock ahead = MutableClock.atFixedStart();
        ahead.advance(Duration.ofMinutes(10));
        String fromFuture = new StubLoginCookie(KEY, TTL, ahead).issue("dn_admin");
        assertThat(stub.authenticate(withCookie(fromFuture)).rejectReason()).isEqualTo(RejectReason.EXPIRED);
    }

    @Test
    void 签名没问题但账号不在种子里_不认() {
        String ghost = cookie.issue("ghost_admin");
        AuthenticationResult result = stub.authenticate(withCookie(ghost));
        assertThat(result.status()).isEqualTo(Status.REJECTED);
        assertThat(result.rejectReason()).isEqualTo(RejectReason.ACCOUNT_UNAVAILABLE);
    }

    @Test
    void Cookie里只有账号_没有企业和角色_企业和角色每次从种子数据来() {
        String value = stub.issueCookieValue("up_readonly");
        String payload = decode(value.split("\\.")[1]);
        assertThat(payload).startsWith("up_readonly|").doesNotContain("9200001").doesNotContain("UP_READONLY")
                .doesNotContain("虚构");

        LoginAccount account = stub.authenticate(withCookie(value)).account();
        assertThat(account.enterpriseId()).isEqualTo(9200001L);
        assertThat(account.rolesBySide()).containsOnlyKeys(PortalSide.UPSTREAM);
        assertThat(account.rolesBySide().get(PortalSide.UPSTREAM)).containsExactly("UP_READONLY");
    }

    @Test
    void 同一个账号每次签发的Cookie不一样() {
        assertThat(stub.issueCookieValue("dn_admin")).isNotEqualTo(stub.issueCookieValue("dn_admin"));
    }

    @Test
    void 只在请求头里放Cookie的值不算凭据() {
        String value = stub.issueCookieValue("op_super");
        LoginCredentials inHeaderOnly = new LoginCredentials(Map.of(),
                Map.of(StubLoginCookie.NAME, value, "Authorization", "Bearer " + value, "X-Account", "op_super"));
        assertThat(stub.authenticate(inHeaderOnly).status()).isEqualTo(Status.NO_CREDENTIALS);
        assertThat(stub.authenticate(null).status()).isEqualTo(Status.NO_CREDENTIALS);
        assertThat(stub.authenticate(withCookie("")).status()).isEqualTo(Status.NO_CREDENTIALS);
    }

    @Test
    void 双身份的种子账号解析出两种身份和各自的角色() {
        LoginAccount account = stub.authenticate(withCookie(stub.issueCookieValue("dual_admin"))).account();
        assertThat(account.sides()).containsExactly(PortalSide.UPSTREAM, PortalSide.DOWNSTREAM);
        assertThat(account.rolesBySide().get(PortalSide.UPSTREAM)).containsExactly("UP_ADMIN");
        assertThat(account.rolesBySide().get(PortalSide.DOWNSTREAM)).containsExactly("DN_ADMIN");
    }

    @Test
    void 不是种子账号的不给签发() {
        assertThatThrownBy(() -> stub.issueCookieValue("root")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> stub.issueCookieValue(null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 可以注入故障_货袋子不可用时报错_不当成已登录也不当成没登录() {
        LoginCredentials valid = validEnterpriseCredentials();
        stub.faults().unavailableOnce();
        assertFailsWith(PortErrorCode.UPSTREAM_UNAVAILABLE, () -> stub.authenticate(valid));
        stub.faults().timeoutOnce();
        assertFailsWith(PortErrorCode.UPSTREAM_TIMEOUT, () -> stub.authenticate(LoginCredentials.none()));
        assertThat(stub.authenticate(valid).authenticated()).isTrue();
    }

    @Test
    void 临时的上游资格状态_只有上游的种子企业有() {
        assertThat(stub.findUpstreamProfile(9200001L)).contains(new ProvisionalUpstreamProfile("ok", true, false));
        assertThat(stub.findUpstreamProfile(9200002L)).contains(new ProvisionalUpstreamProfile("ok", false, false));
        assertThat(stub.findUpstreamProfile(9200003L).orElseThrow().qualStatus()).isEqualTo("none");
        assertThat(stub.findUpstreamProfile(9200004L).orElseThrow().qualStatus()).isEqualTo("wait1");
        assertThat(stub.findUpstreamProfile(9200005L).orElseThrow().qualStatus()).isEqualTo("rejected");
        assertThat(stub.findUpstreamProfile(9200021L)).isPresent();
        assertThat(stub.findUpstreamProfile(9200011L)).isEmpty();
        assertThat(stub.findUpstreamProfile(1L)).isEmpty();
    }
}
