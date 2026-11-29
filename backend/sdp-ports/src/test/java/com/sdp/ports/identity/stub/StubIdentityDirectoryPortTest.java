package com.sdp.ports.identity.stub;

import static com.sdp.ports.support.PortAssertions.assertFailsWith;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.auth.LoginAccount;
import com.sdp.common.auth.Role;
import com.sdp.common.context.PortalSide;
import com.sdp.ports.PortErrorCode;
import com.sdp.ports.identity.IdentityDirectoryPort;
import com.sdp.ports.identity.IdentityDirectoryPortContract;
import com.sdp.ports.support.MutableClock;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 本地替身通过账号目录端口的契约测试；另外核对目录里就是种子账号。
 */
class StubIdentityDirectoryPortTest extends IdentityDirectoryPortContract {

    private static final long UP_STEEL = 9200001L;
    private static final long DUAL = 9200021L;
    private static final long NO_IDENTITY = 9200031L;

    private final StubIdentityPort stub = new StubIdentityPort(new StubLoginCookie(
            "0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8), Duration.ofHours(12),
            MutableClock.atFixedStart()));

    @Override
    protected IdentityDirectoryPort directory() {
        return stub;
    }

    @Override
    protected long knownEnterpriseId() {
        return UP_STEEL;
    }

    @Override
    protected long unknownEnterpriseId() {
        return 9_999_999L;
    }

    @Test
    void 一家企业的账号_就是这家企业的种子账号_带着各自的角色() {
        List<LoginAccount> accounts = stub.listEnterpriseAccounts(UP_STEEL);

        assertThat(accounts).extracting(LoginAccount::account)
                .containsExactly("up_admin", "up_analyst", "up_readonly", "up_finance", "up_channel");
        assertThat(accounts.get(0).rolesBySide().get(PortalSide.UPSTREAM)).containsExactly(Role.UP_ADMIN.code());
    }

    @Test
    void 双身份企业的账号_两种身份的角色都带着() {
        List<LoginAccount> accounts = stub.listEnterpriseAccounts(DUAL);

        assertThat(accounts).extracting(LoginAccount::account).containsExactly("dual_admin", "dual_dn_data");
        assertThat(accounts.get(0).sides()).containsExactly(PortalSide.UPSTREAM, PortalSide.DOWNSTREAM);
        assertThat(accounts.get(1).sides()).containsExactly(PortalSide.DOWNSTREAM);
    }

    @Test
    void 没有开通本板块身份的账号_不在目录里() {
        assertThat(stub.listEnterpriseAccounts(NO_IDENTITY)).isEmpty();
    }

    @Test
    void 平台人员_包括同时带了互斥角色的那一个_角色照原样给出_由调用方套互斥规则() {
        List<LoginAccount> accounts = stub.listPlatformAccounts();

        assertThat(accounts).extracting(LoginAccount::account).containsExactly("op_operator", "op_master",
                "op_quality", "op_finance", "op_auditor", "op_super", "op_conflict");
        LoginAccount conflict = accounts.get(accounts.size() - 1);
        assertThat(conflict.rolesBySide().get(PortalSide.PLATFORM))
                .containsExactlyInAnyOrder(Role.OP_OPERATOR.code(), Role.OP_AUDITOR.code());
    }

    @Test
    void 企业标识不是正数_直接拒绝() {
        assertThatThrownBy(() -> stub.listEnterpriseAccounts(0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 货袋子不可用时_报错_不当成没有人() {
        stub.faults().unavailableOnce();
        assertFailsWith(PortErrorCode.UPSTREAM_UNAVAILABLE, () -> stub.listEnterpriseAccounts(UP_STEEL));
        stub.faults().timeoutOnce();
        assertFailsWith(PortErrorCode.UPSTREAM_TIMEOUT, stub::listPlatformAccounts);

        assertThat(stub.listEnterpriseAccounts(UP_STEEL)).hasSize(5);
    }
}
