package com.sdp.notify.dispatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.auth.ActivePortalStore;
import com.sdp.common.auth.LoginAccount;
import com.sdp.common.auth.LoginSession;
import com.sdp.common.auth.LoginSessions;
import com.sdp.common.auth.Role;
import com.sdp.common.auth.event.SecurityEventPublisher;
import com.sdp.common.context.PortalSide;
import com.sdp.common.error.BizException;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.notify.NotifyPayloads;
import com.sdp.ports.PortErrorCode;
import com.sdp.ports.identity.IdentityDirectoryPort;
import com.sdp.ports.identity.stub.StubSeedAccounts;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RecipientResolverTest {

    private static final long ENTERPRISE = 9_500_101L;

    private final List<LoginAccount> enterpriseAccounts = new ArrayList<>();
    private final List<LoginAccount> platformAccounts = new ArrayList<>();
    private final IdentityDirectoryPort directory = new IdentityDirectoryPort() {
        @Override
        public List<LoginAccount> listEnterpriseAccounts(long enterpriseId) {
            return enterpriseAccounts;
        }

        @Override
        public List<LoginAccount> listPlatformAccounts() {
            return platformAccounts;
        }
    };
    private final RecipientResolver resolver = new RecipientResolver(() -> Optional.of(directory));

    private static LoginAccount account(long userId, Long enterpriseId, Map<PortalSide, Set<String>> roles) {
        return new LoginAccount(userId, "u" + userId, "用户" + userId, enterpriseId, "测试", "测试", roles);
    }

    private static NotifyPayloads.Outbox noOne() {
        return new NotifyPayloads.Outbox(Map.of(), List.of(), null);
    }

    private static List<Long> userIds(List<Recipient> recipients) {
        return recipients.stream().map(Recipient::userId).toList();
    }

    // ---------------------------------------------------------------- 生效角色和登录时是同一套

    @Test
    void 生效角色_和登录会话对种子账号算出来的一样() {
        Clock clock = Clock.systemUTC();
        for (PortalSide side : PortalSide.values()) {
            // 同时有两种身份的账号在哪一端由这个存储说了算：让它依次落在每一端，两端都比到
            ActivePortalStore store = new ActivePortalStore() {
                @Override
                public Optional<PortalSide> find(long enterpriseId, long userId) {
                    return Optional.of(side);
                }

                @Override
                public void save(long enterpriseId, long userId, PortalSide target) {
                }
            };
            LoginSessions sessions = new LoginSessions(store, new SecurityEventPublisher(List.of(), clock), clock);
            for (StubSeedAccounts.SeedAccount seed : StubSeedAccounts.all()) {
                LoginAccount account = seed.toLoginAccount();
                Optional<LoginSession> session = sessions.resolve(account);
                if (session.isEmpty()) {
                    for (PortalSide any : PortalSide.values()) {
                        assertThat(RecipientResolver.effectiveRoles(account, any)).as(account.account()).isEmpty();
                    }
                    continue;
                }
                assertThat(RecipientResolver.effectiveRoles(account, session.get().side()))
                        .as(account.account() + " 在 " + session.get().side())
                        .isEqualTo(session.get().roles());
            }
        }
    }

    @Test
    void 不认识的角色编码_另一端的角色编码_不算_运营和安全审计员同时带着的两个都不算() {
        LoginAccount odd = account(1, null, Map.of(PortalSide.PLATFORM,
                Set.of("OP_OPERATOR", "OP_AUDITOR", "OP_FINANCE", "UP_ADMIN", "NOT_A_ROLE")));

        assertThat(RecipientResolver.effectiveRoles(odd, PortalSide.PLATFORM)).containsExactly(Role.OP_FINANCE);
        assertThat(RecipientResolver.effectiveRoles(odd, PortalSide.UPSTREAM)).isEmpty();
    }

    // ---------------------------------------------------------------- 按角色找

    @Test
    void 按角色找_目录多给的别家企业的账号_平台账号_也不发() {
        enterpriseAccounts.add(account(11, ENTERPRISE, Map.of(PortalSide.UPSTREAM, Set.of("UP_ADMIN"))));
        enterpriseAccounts.add(account(12, ENTERPRISE + 1, Map.of(PortalSide.UPSTREAM, Set.of("UP_ADMIN"))));
        enterpriseAccounts.add(account(13, null, Map.of(PortalSide.PLATFORM, Set.of("OP_SUPER"))));
        enterpriseAccounts.add(account(14, ENTERPRISE, Map.of(PortalSide.DOWNSTREAM, Set.of("DN_ADMIN"))));
        enterpriseAccounts.add(account(15, ENTERPRISE, Map.of(PortalSide.UPSTREAM, Set.of("UP_ANALYST"))));
        enterpriseAccounts.add(account(10, ENTERPRISE, Map.of(PortalSide.UPSTREAM, Set.of("UP_ADMIN"),
                PortalSide.DOWNSTREAM, Set.of("DN_READONLY"))));
        enterpriseAccounts.add(account(11, ENTERPRISE, Map.of(PortalSide.UPSTREAM, Set.of("UP_ADMIN"))));

        List<Recipient> recipients = resolver.resolve(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT, ENTERPRISE,
                noOne());

        assertThat(userIds(recipients)).as("不重复，按用户标识从小到大").containsExactly(10L, 11L);
        assertThat(recipients).allSatisfy(recipient -> assertThat(recipient.mobile()).isNull());
    }

    @Test
    void 给企业的事件没有企业标识_一个人都不找() {
        enterpriseAccounts.add(account(11, ENTERPRISE, Map.of(PortalSide.UPSTREAM, Set.of("UP_ADMIN"))));

        assertThat(resolver.resolve(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT, 0, noOne())).isEmpty();
    }

    @Test
    void 给平台人员的事件_只找平台账号_目录多给的企业账号不发() {
        platformAccounts.add(account(21, null, Map.of(PortalSide.PLATFORM, Set.of("OP_OPERATOR"))));
        platformAccounts.add(account(22, ENTERPRISE, Map.of(PortalSide.UPSTREAM, Set.of("UP_ADMIN"))));
        platformAccounts.add(account(23, null, Map.of(PortalSide.PLATFORM, Set.of("OP_FINANCE"))));
        platformAccounts.add(account(24, null, Map.of(PortalSide.PLATFORM, Set.of("OP_OPERATOR", "OP_AUDITOR"))));

        assertThat(userIds(resolver.resolve(NotifyEvent.OP_PENDING_REVIEW, 0, noOne()))).containsExactly(21L);
    }

    // ---------------------------------------------------------------- 发布方指定

    @Test
    void 发布方指定的用户_不在这家企业的_在这一端没有生效角色的_丢掉() {
        enterpriseAccounts.add(account(11, ENTERPRISE, Map.of(PortalSide.UPSTREAM, Set.of("UP_ANALYST"))));
        enterpriseAccounts.add(account(12, ENTERPRISE, Map.of(PortalSide.DOWNSTREAM, Set.of("DN_ADMIN"))));
        enterpriseAccounts.add(account(13, ENTERPRISE, Map.of(PortalSide.UPSTREAM, Set.of("NOT_A_ROLE"))));
        enterpriseAccounts.add(account(14, ENTERPRISE, Map.of(PortalSide.UPSTREAM, Set.of("UP_ADMIN"))));

        List<Recipient> recipients = resolver.resolve(NotifyEvent.UP_EXPORT_READY, ENTERPRISE,
                new NotifyPayloads.Outbox(Map.of(), List.of(11L, 12L, 13L, 99L), null));

        assertThat(userIds(recipients)).as("14 没有被指定；12 在另一端；13 没有生效角色；99 不在这家企业")
                .containsExactly(11L);
    }

    @Test
    void 发给联系人_给了手机号就是那个号码_不查目录_指定了用户的照样核对() {
        RecipientResolver noDirectory = new RecipientResolver(Optional::empty);
        List<Recipient> byMobile = noDirectory.resolve(NotifyEvent.DN_INVITE_SMS, ENTERPRISE,
                new NotifyPayloads.Outbox(Map.of(), List.of(), "13800005555"));
        assertThat(byMobile).hasSize(1);
        assertThat(byMobile.get(0).mobile()).isEqualTo("13800005555");
        assertThat(byMobile.get(0).userId()).isZero();

        enterpriseAccounts.add(account(31, ENTERPRISE, Map.of(PortalSide.DOWNSTREAM, Set.of("DN_ADMIN"))));
        enterpriseAccounts.add(account(32, ENTERPRISE, Map.of(PortalSide.UPSTREAM, Set.of("UP_ADMIN"))));
        assertThat(userIds(resolver.resolve(NotifyEvent.DN_ACCEPTANCE_SCOPE_OPENED, ENTERPRISE,
                new NotifyPayloads.Outbox(Map.of(), List.of(31L, 32L), null)))).containsExactly(31L);
    }

    // ---------------------------------------------------------------- 目录查不了

    @Test
    void 没有配置账号目录_目录报错_都说成现在查不了_不当成没有人() {
        RecipientResolver noDirectory = new RecipientResolver(Optional::empty);
        assertThatThrownBy(() -> noDirectory.resolve(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT, ENTERPRISE,
                noOne())).isInstanceOf(RecipientDirectoryUnavailableException.class);

        IdentityDirectoryPort broken = new IdentityDirectoryPort() {
            @Override
            public List<LoginAccount> listEnterpriseAccounts(long enterpriseId) {
                throw new BizException(PortErrorCode.UPSTREAM_UNAVAILABLE);
            }

            @Override
            public List<LoginAccount> listPlatformAccounts() {
                throw new BizException(PortErrorCode.UPSTREAM_UNAVAILABLE);
            }
        };
        RecipientResolver withBroken = new RecipientResolver(() -> Optional.of(broken));
        assertThatThrownBy(() -> withBroken.resolve(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT, ENTERPRISE,
                noOne())).isInstanceOf(RecipientDirectoryUnavailableException.class)
                .hasCauseInstanceOf(BizException.class);
        assertThatThrownBy(() -> withBroken.resolve(NotifyEvent.OP_PENDING_REVIEW, 0, noOne()))
                .isInstanceOf(RecipientDirectoryUnavailableException.class);
    }
}
