package com.sdp.common.auth.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.auth.AuthTestSupport;
import com.sdp.common.auth.AuthTestSupport.MutableClock;
import com.sdp.common.auth.LoginSession;
import com.sdp.common.auth.Role;
import com.sdp.common.context.PortalSide;
import com.sdp.common.context.RequestContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class SecurityEventPublisherTest {

    private final List<String> trace = new ArrayList<>();
    private final LoginSession session = new LoginSession(
            AuthTestSupport.dual(1L, 100L, Set.of("UP_ADMIN"), Set.of("DN_ADMIN")), PortalSide.DOWNSTREAM,
            Set.of(Role.DN_ADMIN), Set.of());

    @AfterEach
    void clear() {
        RequestContext.clear();
    }

    /** 把动作包起来的监听者：进、出各记一笔。 */
    private SecurityEventListener wrapping(String name) {
        return new SecurityEventListener() {
            @Override
            public void onEvent(SecurityEvent event) {
                trace.add(name + " 收到 " + event.type());
            }

            @Override
            public <T> T around(SecurityEvent event, Supplier<T> work) {
                trace.add(name + " 进");
                try {
                    return work.get();
                } finally {
                    trace.add(name + " 出");
                }
            }
        };
    }

    /** 只实现了 onEvent 的监听者。 */
    private SecurityEventListener plain(String name) {
        return event -> trace.add(name + " 收到 " + event.type());
    }

    private SecurityEventPublisher publisher(SecurityEventListener... listeners) {
        return new SecurityEventPublisher(List.of(listeners), new MutableClock());
    }

    @Test
    void 带动作的事件_排在前面的监听者包在外面_只实现了onEvent的先收到事件再轮到动作() {
        SecurityEventPublisher publisher = publisher(wrapping("审计"), plain("日志"));

        String result = publisher.around(SecurityEventType.PORTAL_SWITCHED, session, Map.of("to", "UPSTREAM"), () -> {
            trace.add("动手");
            return "done";
        });

        assertThat(result).isEqualTo("done");
        assertThat(trace).containsExactly("审计 进", "日志 收到 PORTAL_SWITCHED", "动手", "审计 出");
    }

    @Test
    void 排在前面的监听者不让做_后面的监听者收不到_动作不执行() {
        SecurityEventListener refusing = new SecurityEventListener() {
            @Override
            public void onEvent(SecurityEvent event) {
                throw new AssertionError("带动作的事件不该走到这里");
            }

            @Override
            public <T> T around(SecurityEvent event, Supplier<T> work) {
                throw new IllegalStateException("开始写不进去");
            }
        };
        SecurityEventPublisher publisher = publisher(refusing, plain("日志"));

        assertThatThrownBy(() -> publisher.around(SecurityEventType.PORTAL_SWITCHED, session, Map.of(), () -> {
            trace.add("动手");
            return null;
        })).isInstanceOf(IllegalStateException.class).hasMessage("开始写不进去");

        assertThat(trace).isEmpty();
    }

    @Test
    void 动作抛的异常_原样穿过每一层监听者() {
        SecurityEventPublisher publisher = publisher(wrapping("审计"), wrapping("别的"));
        RuntimeException boom = new IllegalArgumentException("写库失败");

        assertThatThrownBy(() -> publisher.around(SecurityEventType.PORTAL_SWITCHED, session, Map.of(), () -> {
            throw boom;
        })).isSameAs(boom);

        assertThat(trace).containsExactly("审计 进", "别的 进", "别的 出", "审计 出");
    }

    @Test
    void 带动作的事件里当事人是会话里的人_角色是当前这一端生效的() {
        AtomicReference<SecurityEvent> seen = new AtomicReference<>();
        SecurityEventPublisher publisher = publisher(seen::set);
        RequestContext.setRequestId("req-00000000000000aa");

        publisher.around(SecurityEventType.PORTAL_SWITCHED, session, Map.of("from", "DOWNSTREAM"), () -> null);

        SecurityEvent event = seen.get();
        assertThat(event.userId()).isEqualTo(1L);
        assertThat(event.enterpriseId()).isEqualTo(100L);
        assertThat(event.account()).isEqualTo("acc1");
        assertThat(event.side()).isEqualTo(PortalSide.DOWNSTREAM);
        assertThat(event.roles()).containsExactly("DN_ADMIN");
        assertThat(event.requestId()).isEqualTo("req-00000000000000aa");
        assertThat(event.detail()).containsEntry("from", "DOWNSTREAM");
    }

    @ParameterizedTest
    @EnumSource(value = SecurityEventType.class, names = {"ACCESS_DENIED", "PORTAL_SWITCH_DENIED"})
    void 发过被拒绝的事件_同一个请求里问得到_换了请求就问不到(SecurityEventType type) {
        SecurityEventPublisher publisher = publisher(plain("日志"));
        RequestContext.setRequestId("req-00000000000000aa");
        assertThat(publisher.denialPublishedInCurrentRequest()).isFalse();

        publisher.publish(type, session, Map.of());

        assertThat(publisher.denialPublishedInCurrentRequest()).isTrue();
        // 同一个线程接着处理下一个请求
        RequestContext.setRequestId("req-00000000000000bb");
        assertThat(publisher.denialPublishedInCurrentRequest()).isFalse();
        RequestContext.clear();
        assertThat(publisher.denialPublishedInCurrentRequest()).isFalse();
    }

    @ParameterizedTest
    @EnumSource(value = SecurityEventType.class, mode = EnumSource.Mode.EXCLUDE,
            names = {"ACCESS_DENIED", "PORTAL_SWITCH_DENIED"})
    void 别的事件不算被拒绝_请求结束时该补记的照样补记(SecurityEventType type) {
        SecurityEventPublisher publisher = publisher(plain("日志"));
        RequestContext.setRequestId("req-00000000000000aa");

        publisher.publish(type, session, Map.of());

        assertThat(publisher.denialPublishedInCurrentRequest()).isFalse();
    }

    @Test
    void 监听者拒收被拒绝的事件时抛了异常_这个请求仍然算发过_不会再补一条() {
        SecurityEventPublisher publisher = publisher(event -> {
            throw new IllegalStateException("监听者出错");
        });
        RequestContext.setRequestId("req-00000000000000aa");

        assertThatThrownBy(() -> publisher.publish(SecurityEventType.ACCESS_DENIED, session, Map.of()))
                .isInstanceOf(IllegalStateException.class);

        assertThat(publisher.denialPublishedInCurrentRequest()).isTrue();
    }

    @Test
    void 不在请求里发的被拒绝事件_不记() {
        SecurityEventPublisher publisher = publisher(plain("日志"));

        publisher.publish(SecurityEventType.ACCESS_DENIED, session, Map.of());

        assertThat(publisher.denialPublishedInCurrentRequest()).isFalse();
    }
}
