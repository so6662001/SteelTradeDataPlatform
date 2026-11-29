package com.sdp.common.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.audit.AuditErrorCode;
import com.sdp.common.auth.AuthTestSupport.InMemoryActivePortalStore;
import com.sdp.common.auth.AuthTestSupport.RecordingListener;
import com.sdp.common.auth.event.SecurityEvent;
import com.sdp.common.auth.event.SecurityEventListener;
import com.sdp.common.auth.event.SecurityEventPublisher;
import com.sdp.common.auth.event.SecurityEventType;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.PortalSide;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

class LoginSessionsTest {

    private final InMemoryActivePortalStore store = new InMemoryActivePortalStore();
    private final RecordingListener listener = new RecordingListener();
    private final AtomicLong now = new AtomicLong(1_800_000_000_000L);
    private final Clock clock = new Clock() {
        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(now.get());
        }
    };
    private final LoginSessions sessions = new LoginSessions(store,
            new SecurityEventPublisher(List.of(listener), clock), clock);

    @Test
    void 只有一种身份的账号就在那一端_不用查存储() {
        LoginSession up = sessions.resolve(AuthTestSupport.upstream(1L, 100L, "UP_ANALYST")).orElseThrow();
        assertThat(up.side()).isEqualTo(PortalSide.UPSTREAM);
        assertThat(up.roles()).containsExactly(Role.UP_ANALYST);

        LoginSession op = sessions.resolve(AuthTestSupport.platform(2L, "OP_MASTER")).orElseThrow();
        assertThat(op.side()).isEqualTo(PortalSide.PLATFORM);
        assertThat(store.reads()).isZero();
    }

    @Test
    void 没有任何身份的账号解析不出会话() {
        LoginAccount account = AuthTestSupport.enterprise(1L, 100L, Map.of());
        assertThat(sessions.resolve(account)).isEmpty();
    }

    @Test
    void 双身份账号没有切换过时先在下游钢贸端_只带下游的角色() {
        LoginAccount account = AuthTestSupport.dual(1L, 100L, Set.of("UP_ADMIN"), Set.of("DN_DATA"));
        LoginSession session = sessions.resolve(account).orElseThrow();
        assertThat(session.side()).isEqualTo(PortalSide.DOWNSTREAM);
        assertThat(session.roles()).containsExactly(Role.DN_DATA);
        assertThat(session.toCurrentUser().roles()).containsExactly("DN_DATA");
    }

    @Test
    void 双身份账号显式切换以后在新的一端_旧的一端的角色不再带着() {
        LoginAccount account = AuthTestSupport.dual(1L, 100L, Set.of("UP_ADMIN"), Set.of("DN_DATA"));
        LoginSession before = sessions.resolve(account).orElseThrow();

        LoginSession after = sessions.switchPortal(before, PortalSide.UPSTREAM);

        assertThat(after.side()).isEqualTo(PortalSide.UPSTREAM);
        assertThat(after.roles()).containsExactly(Role.UP_ADMIN);
        // 之后的请求（重新解析登录态）也在新的一端
        LoginSession next = sessions.resolve(account).orElseThrow();
        assertThat(next.side()).isEqualTo(PortalSide.UPSTREAM);
        assertThat(next.permits(Feature.DN_WORKBENCH, AccessLevel.READ, FeatureAction.ANY)).isFalse();
        assertThat(next.permits(Feature.UP_DASHBOARD, AccessLevel.READ, FeatureAction.ANY)).isTrue();

        List<SecurityEvent> switched = listener.ofType(SecurityEventType.PORTAL_SWITCHED);
        assertThat(switched).hasSize(1);
        assertThat(switched.get(0).detail()).containsEntry("from", "DOWNSTREAM").containsEntry("to", "UPSTREAM");
        assertThat(switched.get(0).userId()).isEqualTo(1L);
        assertThat(switched.get(0).enterpriseId()).isEqualTo(100L);
    }

    @Test
    void 切换的事件带着切换以后生效的角色_写库在监听者包着的动作里做() {
        LoginAccount account = AuthTestSupport.dual(1L, 100L, Set.of("UP_FINANCE", "UP_ADMIN"), Set.of("DN_ADMIN"));
        List<String> order = new ArrayList<>();
        LoginSessions wrapped = sessionsWith(new SecurityEventListener() {
            @Override
            public void onEvent(SecurityEvent event) {
                throw new AssertionError("切换身份应当走 around");
            }

            @Override
            public <T> T around(SecurityEvent event, Supplier<T> work) {
                assertThat(event.type()).isEqualTo(SecurityEventType.PORTAL_SWITCHED);
                assertThat(event.side()).as("当事人是切换之前的样子").isEqualTo(PortalSide.DOWNSTREAM);
                assertThat(event.roles()).containsExactly("DN_ADMIN");
                assertThat(event.detail()).containsEntry("from", "DOWNSTREAM").containsEntry("to", "UPSTREAM")
                        .containsEntry("toRoles", "UP_ADMIN,UP_FINANCE");
                order.add("动手之前存储里有 " + store.size() + " 条");
                T result = work.get();
                order.add("动手之后存储里有 " + store.size() + " 条");
                return result;
            }
        });

        LoginSession after = wrapped.switchPortal(wrapped.resolve(account).orElseThrow(), PortalSide.UPSTREAM);

        assertThat(after.side()).isEqualTo(PortalSide.UPSTREAM);
        assertThat(order).containsExactly("动手之前存储里有 0 条", "动手之后存储里有 1 条");
    }

    @Test
    void 监听者不让切_留痕写不进去_没有切过去_异常原样抛出() {
        LoginAccount account = AuthTestSupport.dual(1L, 100L, Set.of("UP_ADMIN"), Set.of("DN_ADMIN"));
        BizException refused = new BizException(AuditErrorCode.AUDIT_WRITE_FAILED);
        LoginSessions refusing = sessionsWith(new SecurityEventListener() {
            @Override
            public void onEvent(SecurityEvent event) {
                throw refused;
            }
        }, listener);

        assertThatThrownBy(() -> refusing.switchPortal(refusing.resolve(account).orElseThrow(), PortalSide.UPSTREAM))
                .isSameAs(refused);

        assertThat(store.size()).isZero();
        assertThat(refusing.resolve(account).orElseThrow().side()).isEqualTo(PortalSide.DOWNSTREAM);
        assertThat(listener.events()).as("排在后面的监听者没有收到").isEmpty();
    }

    @Test
    void 切换只影响自己_同企业的别人和别的企业的同号用户不受影响() {
        LoginAccount me = AuthTestSupport.dual(1L, 100L, Set.of("UP_ADMIN"), Set.of("DN_ADMIN"));
        LoginAccount colleague = AuthTestSupport.dual(2L, 100L, Set.of("UP_ADMIN"), Set.of("DN_ADMIN"));
        LoginAccount stranger = AuthTestSupport.dual(1L, 200L, Set.of("UP_ADMIN"), Set.of("DN_ADMIN"));

        sessions.switchPortal(sessions.resolve(me).orElseThrow(), PortalSide.UPSTREAM);

        assertThat(sessions.resolve(me).orElseThrow().side()).isEqualTo(PortalSide.UPSTREAM);
        assertThat(sessions.resolve(colleague).orElseThrow().side()).isEqualTo(PortalSide.DOWNSTREAM);
        assertThat(sessions.resolve(stranger).orElseThrow().side()).isEqualTo(PortalSide.DOWNSTREAM);
    }

    @Test
    void 只能切到自己有的身份_否则1102_并留痕() {
        LoginSession downstreamOnly = sessions.resolve(AuthTestSupport.downstream(1L, 100L, "DN_ADMIN"))
                .orElseThrow();
        assertForbidden(() -> sessions.switchPortal(downstreamOnly, PortalSide.UPSTREAM));
        assertForbidden(() -> sessions.switchPortal(downstreamOnly, PortalSide.PLATFORM));
        assertForbidden(() -> sessions.switchPortal(downstreamOnly, null));

        LoginSession dual = sessions.resolve(
                AuthTestSupport.dual(2L, 100L, Set.of("UP_ADMIN"), Set.of("DN_ADMIN"))).orElseThrow();
        assertForbidden(() -> sessions.switchPortal(dual, PortalSide.PLATFORM));

        LoginSession platform = sessions.resolve(AuthTestSupport.platform(3L, "OP_SUPER")).orElseThrow();
        assertForbidden(() -> sessions.switchPortal(platform, PortalSide.UPSTREAM));

        assertThat(store.size()).isZero();
        assertThat(listener.ofType(SecurityEventType.PORTAL_SWITCH_DENIED)).hasSize(5);
        assertThat(listener.ofType(SecurityEventType.PORTAL_SWITCHED)).isEmpty();
    }

    @Test
    void 切到已经在的一端是成功的_不写存储_不记切换() {
        LoginSession downstreamOnly = sessions.resolve(AuthTestSupport.downstream(1L, 100L, "DN_ADMIN"))
                .orElseThrow();
        assertThat(sessions.switchPortal(downstreamOnly, PortalSide.DOWNSTREAM).side())
                .isEqualTo(PortalSide.DOWNSTREAM);
        assertThat(store.size()).isZero();
        assertThat(listener.events()).isEmpty();
    }

    @Test
    void 存储里记的端账号已经没有了_回到默认的一端() {
        // 例如上游身份被货袋子收回以后，存储里还留着“在上游”
        store.save(100L, 1L, PortalSide.UPSTREAM);
        LoginSession session = sessions.resolve(AuthTestSupport.downstream(1L, 100L, "DN_ADMIN")).orElseThrow();
        assertThat(session.side()).isEqualTo(PortalSide.DOWNSTREAM);
    }

    @Test
    void 不认识的角色编码和不属于这一端的角色不生效() {
        LoginAccount account = AuthTestSupport.downstream(1L, 100L, "DN_READONLY", "UP_ADMIN", "OP_SUPER",
                "ROOT", "dn_admin", "");
        LoginSession session = sessions.resolve(account).orElseThrow();
        assertThat(session.roles()).containsExactly(Role.DN_READONLY);
        assertThat(session.toCurrentUser().roles()).containsExactly("DN_READONLY");
        assertThat(session.permits(Feature.DN_MEMBERS, AccessLevel.READ, FeatureAction.ANY)).isFalse();
        assertThat(session.permits(Feature.UP_DASHBOARD, AccessLevel.READ, FeatureAction.ANY)).isFalse();
        assertThat(session.permits(Feature.OP_WORKBENCH, AccessLevel.READ, FeatureAction.ANY)).isFalse();
    }

    @Test
    void 安全审计员与运营互斥_同时带着时两个都不生效_别的角色照常() {
        LoginSession session = sessions.resolve(
                AuthTestSupport.platform(1L, "OP_OPERATOR", "OP_AUDITOR", "OP_MASTER")).orElseThrow();

        assertThat(session.roles()).containsExactly(Role.OP_MASTER);
        assertThat(session.suppressedRoles()).containsExactlyInAnyOrder(Role.OP_OPERATOR, Role.OP_AUDITOR);
        assertThat(session.toCurrentUser().roles()).containsExactly("OP_MASTER");
        // 运营独有的、审计员独有的都没有
        assertThat(session.permits(Feature.OP_ENTERPRISES, AccessLevel.READ, FeatureAction.ANY)).isFalse();
        assertThat(session.permits(Feature.OP_AUDIT_LOG, AccessLevel.READ, FeatureAction.ANY)).isFalse();
        assertThat(session.permits(Feature.OP_PRICE_CONTROL, AccessLevel.OPERATE, FeatureAction.APPLY)).isFalse();
        assertThat(session.permits(Feature.OP_PRICE_CONTROL, AccessLevel.OPERATE, FeatureAction.REVIEW)).isFalse();
        // 主数据管理员的还在
        assertThat(session.permits(Feature.OP_MASTER_DATA, AccessLevel.OPERATE, FeatureAction.ANY)).isTrue();
    }

    @Test
    void 只带互斥的两个角色时一个角色都没有() {
        LoginSession session = sessions.resolve(AuthTestSupport.platform(1L, "OP_OPERATOR", "OP_AUDITOR"))
                .orElseThrow();
        assertThat(session.roles()).isEmpty();
        for (Feature feature : Feature.values()) {
            assertThat(session.permits(feature, AccessLevel.READ, FeatureAction.ANY)).as(feature.name()).isFalse();
        }
    }

    @Test
    void 互斥的冲突留痕_同一个账号十分钟内只记一次() {
        LoginAccount account = AuthTestSupport.platform(1L, "OP_OPERATOR", "OP_AUDITOR");
        sessions.resolve(account);
        sessions.resolve(account);
        sessions.resolve(AuthTestSupport.platform(2L, "OP_OPERATOR", "OP_AUDITOR"));
        assertThat(listener.ofType(SecurityEventType.ROLE_CONFLICT)).hasSize(2);

        now.addAndGet(11 * 60 * 1000L);
        sessions.resolve(account);
        List<SecurityEvent> conflicts = listener.ofType(SecurityEventType.ROLE_CONFLICT);
        assertThat(conflicts).hasSize(3);
        assertThat(conflicts.get(0).userId()).isEqualTo(1L);
        assertThat(conflicts.get(0).roles()).isEmpty();
        assertThat(conflicts.get(0).detail()).containsEntry("suppressed", "OP_OPERATOR,OP_AUDITOR");
    }

    @Test
    void 单独带运营或单独带安全审计员不受影响() {
        assertThat(sessions.resolve(AuthTestSupport.platform(1L, "OP_OPERATOR")).orElseThrow().roles())
                .containsExactly(Role.OP_OPERATOR);
        assertThat(sessions.resolve(AuthTestSupport.platform(2L, "OP_AUDITOR", "OP_FINANCE")).orElseThrow().roles())
                .containsExactlyInAnyOrder(Role.OP_AUDITOR, Role.OP_FINANCE);
        assertThat(listener.events()).isEmpty();
    }

    @Test
    void 放进请求上下文的内容来自账号和当前的一端() {
        CurrentUser user = sessions.resolve(AuthTestSupport.upstream(7L, 100L, "UP_FINANCE")).orElseThrow()
                .toCurrentUser();
        assertThat(user.userId()).isEqualTo(7L);
        assertThat(user.enterpriseId()).isEqualTo(100L);
        assertThat(user.side()).isEqualTo(PortalSide.UPSTREAM);
        assertThat(user.account()).isEqualTo("acc7");
        assertThat(user.userName()).isEqualTo("测试人员7");

        CurrentUser operator = sessions.resolve(AuthTestSupport.platform(8L, "OP_SUPER")).orElseThrow()
                .toCurrentUser();
        assertThat(operator.enterpriseId()).isNull();
        assertThat(operator.side()).isEqualTo(PortalSide.PLATFORM);
    }

    @Test
    void 会话里的角色必须属于当前的一端_端必须是账号有的身份() {
        LoginAccount account = AuthTestSupport.downstream(1L, 100L, "DN_ADMIN");
        assertThatThrownBy(() -> new LoginSession(account, PortalSide.UPSTREAM, Set.of(), Set.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LoginSession(account, PortalSide.DOWNSTREAM, Set.of(Role.UP_ADMIN), Set.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private LoginSessions sessionsWith(SecurityEventListener... listeners) {
        return new LoginSessions(store, new SecurityEventPublisher(List.of(listeners), clock), clock);
    }

    private static void assertForbidden(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BizException.class,
                e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.FORBIDDEN));
    }
}
