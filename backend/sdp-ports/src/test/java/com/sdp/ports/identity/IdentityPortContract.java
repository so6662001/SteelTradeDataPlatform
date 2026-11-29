package com.sdp.ports.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.auth.LoginAccount;
import com.sdp.common.context.PortalSide;
import com.sdp.ports.identity.AuthenticationResult.Status;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 账号与登录端口的契约测试。本地替身要通过；以后真的货袋子适配实现也要通过同一套。
 *
 * <p>子类提供端口，以及几种凭据：一个企业账号的有效凭据、一个平台运营人员的有效凭据、若干种无效的凭据。
 */
public abstract class IdentityPortContract {

    protected abstract IdentityPort port();

    /** 一个属于企业（上游或下游）的账号的有效凭据。 */
    protected abstract LoginCredentials validEnterpriseCredentials();

    /** 一个平台运营人员的有效凭据。 */
    protected abstract LoginCredentials validPlatformCredentials();

    /** 各种无效的凭据：伪造的、被改过的、过期的。说明到凭据。 */
    protected abstract Map<String, LoginCredentials> invalidCredentials();

    @Test
    void 没有带凭据_结果是没有凭据_不是通过() {
        for (LoginCredentials none : List.of(LoginCredentials.none(),
                new LoginCredentials(Map.of("unrelated", "x"), Map.of("X-Unrelated", "y")))) {
            AuthenticationResult result = port().authenticate(none);
            assertThat(result.status()).isEqualTo(Status.NO_CREDENTIALS);
            assertThat(result.authenticated()).isFalse();
            assertThat(result.account()).isNull();
        }
    }

    @Test
    void 有效的企业账号凭据_解析出用户企业身份和角色() {
        AuthenticationResult result = port().authenticate(validEnterpriseCredentials());

        assertThat(result.status()).isEqualTo(Status.AUTHENTICATED);
        assertThat(result.rejectReason()).isNull();
        LoginAccount account = result.account();
        assertThat(account.userId()).isPositive();
        assertThat(account.account()).isNotBlank();
        assertThat(account.userName()).isNotBlank();
        assertThat(account.enterpriseId()).isNotNull().isPositive();
        assertThat(account.orgName()).isNotBlank();
        assertThat(account.sides()).isNotEmpty().doesNotContain(PortalSide.PLATFORM);
        account.rolesBySide().forEach((side, roles) -> assertThat(roles).as("%s 的角色", side).isNotNull());
    }

    @Test
    void 有效的平台运营人员凭据_没有所属企业_只有平台身份() {
        LoginAccount account = port().authenticate(validPlatformCredentials()).account();

        assertThat(account).isNotNull();
        assertThat(account.enterpriseId()).isNull();
        assertThat(account.sides()).containsExactly(PortalSide.PLATFORM);
    }

    @Test
    void 同一份凭据每次解析出同一个人() {
        LoginAccount first = port().authenticate(validEnterpriseCredentials()).account();
        LoginAccount second = port().authenticate(validEnterpriseCredentials()).account();
        assertThat(second).isEqualTo(first);
    }

    @Test
    void 无效的凭据一律不通过_并且说得出原因() {
        assertThat(invalidCredentials()).isNotEmpty();
        invalidCredentials().forEach((what, credentials) -> {
            AuthenticationResult result = port().authenticate(credentials);
            assertThat(result.status()).as(what).isEqualTo(Status.REJECTED);
            assertThat(result.authenticated()).as(what).isFalse();
            assertThat(result.account()).as(what).isNull();
            assertThat(result.rejectReason()).as(what).isNotNull();
        });
    }

    @Test
    void 凭据写进日志时不带内容() {
        LoginCredentials credentials = new LoginCredentials(Map.of("token", "secret-cookie-value"),
                Map.of("Authorization", "Bearer secret-header-value"));
        assertThat(credentials.toString()).doesNotContain("secret-cookie-value").doesNotContain("secret-header-value");
        assertThat(credentials.header("authorization")).isEqualTo("Bearer secret-header-value");
        assertThat(credentials.header("AUTHORIZATION")).isEqualTo("Bearer secret-header-value");
        assertThat(credentials.cookie("token")).isEqualTo("secret-cookie-value");
        assertThat(credentials.cookie("TOKEN")).isNull();
    }
}
