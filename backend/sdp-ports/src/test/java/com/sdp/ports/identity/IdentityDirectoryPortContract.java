package com.sdp.ports.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.auth.LoginAccount;
import com.sdp.common.context.PortalSide;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 账号目录端口的契约测试。本地替身要通过；以后真的货袋子适配实现也要通过同一套。
 *
 * <p>子类提供端口，以及两家企业的标识：一家有账号开通了本板块身份的，一家目录里不认识的。
 */
public abstract class IdentityDirectoryPortContract {

    protected abstract IdentityDirectoryPort directory();

    /** 一家有账号开通了本板块身份的企业。 */
    protected abstract long knownEnterpriseId();

    /** 目录里没有的企业。 */
    protected abstract long unknownEnterpriseId();

    @Test
    void 企业的账号_都属于这家企业_没有平台身份_标识不重复() {
        List<LoginAccount> accounts = directory().listEnterpriseAccounts(knownEnterpriseId());

        assertThat(accounts).isNotEmpty();
        assertThat(accounts).extracting(LoginAccount::userId).doesNotHaveDuplicates();
        for (LoginAccount account : accounts) {
            assertThat(account.enterpriseId()).as(account.account()).isEqualTo(knownEnterpriseId());
            assertThat(account.sides()).as(account.account()).isNotEmpty().doesNotContain(PortalSide.PLATFORM);
            account.rolesBySide().forEach((side, roles) -> assertThat(roles).as("%s 的角色", side).isNotNull());
        }
    }

    @Test
    void 不认识的企业_是空的_不是出错() {
        assertThat(directory().listEnterpriseAccounts(unknownEnterpriseId())).isEmpty();
    }

    @Test
    void 平台运营人员_没有所属企业_只有平台身份_标识不重复() {
        List<LoginAccount> accounts = directory().listPlatformAccounts();

        assertThat(accounts).isNotEmpty();
        assertThat(accounts).extracting(LoginAccount::userId).doesNotHaveDuplicates();
        for (LoginAccount account : accounts) {
            assertThat(account.enterpriseId()).as(account.account()).isNull();
            assertThat(account.sides()).as(account.account()).containsExactly(PortalSide.PLATFORM);
        }
    }

    @Test
    void 同样的查询每次结果一样() {
        assertThat(directory().listEnterpriseAccounts(knownEnterpriseId()))
                .isEqualTo(directory().listEnterpriseAccounts(knownEnterpriseId()));
        assertThat(directory().listPlatformAccounts()).isEqualTo(directory().listPlatformAccounts());
    }
}
