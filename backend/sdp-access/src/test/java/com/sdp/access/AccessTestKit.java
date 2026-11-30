package com.sdp.access;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditOperation;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.auth.Role;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.PortalSide;
import com.sdp.common.context.RequestContext;
import com.sdp.common.error.BizException;
import com.sdp.common.error.ErrorCode;
import com.sdp.common.id.IdGenerator;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.assertj.core.api.Assertions;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;

/**
 * 这个模块的测试共用的小东西：能拨动的时钟、递增的标识、登录成各种人、记下留痕前后值的包装。
 * 测试用的企业标识都在 V 线专用的 9615000 到 9619999 里。
 */
public final class AccessTestKit {

    private AccessTestKit() {
    }

    /** 以这个人的身份执行一段代码，执行完清掉登录上下文。 */
    public static void as(CurrentUser user, Runnable work) {
        RequestContext.setCurrentUser(user);
        try {
            work.run();
        } finally {
            RequestContext.clear();
        }
    }

    public static <T> T call(CurrentUser user, Supplier<T> work) {
        RequestContext.setCurrentUser(user);
        try {
            return work.get();
        } finally {
            RequestContext.clear();
        }
    }

    /** 下游企业的企业管理员。 */
    public static CurrentUser admin(long enterpriseId) {
        return downstream(enterpriseId, Role.DN_ADMIN);
    }

    public static CurrentUser downstream(long enterpriseId, Role role) {
        return new CurrentUser(enterpriseId * 10 + role.ordinal(), enterpriseId, PortalSide.DOWNSTREAM,
                Set.of(role.code()), "dn-" + role.ordinal() + "-" + enterpriseId, "下游成员");
    }

    /** 平台运营。userId 不同就是不同的人。 */
    public static CurrentUser operator(long userId) {
        return platform(userId, Role.OP_OPERATOR);
    }

    public static CurrentUser platform(long userId, Role role) {
        return new CurrentUser(userId, null, PortalSide.PLATFORM, Set.of(role.code()), "op-" + userId, "平台人员");
    }

    public static void assertError(ThrowingCallable call, ErrorCode expected) {
        Assertions.assertThatThrownBy(call).isInstanceOfSatisfying(BizException.class,
                e -> Assertions.assertThat(e.errorCode()).isEqualTo(expected));
    }

    /** 可以往后拨的时钟。 */
    public static final class TestClock extends Clock {

        private volatile Instant now;

        public TestClock(Instant start) {
            this.now = start;
        }

        public void advance(Duration duration) {
            now = now.plus(duration);
        }

        public void set(Instant instant) {
            now = instant;
        }

        @Override
        public ZoneId getZone() {
            return AccessTime.ZONE;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    /** 递增的标识。 */
    public static final class TestIds implements IdGenerator {

        private final AtomicLong next = new AtomicLong(System.currentTimeMillis() * 1000);

        @Override
        public long nextId() {
            return next.incrementAndGet();
        }
    }

    /**
     * 包在内存留痕外面：内存留痕不记操作过程中补上的前后值，这里把它们另外记下来，测试里好核对。
     */
    public static final class CapturingAudit implements AuditLogger {

        /** 一次操作补上的前后值。 */
        public record Values(AuditAction action, Map<String, String> before, Map<String, String> after) {

            /** 前后值里的全部文字。 */
            public String text() {
                return before + "|" + after;
            }
        }

        private final AuditLogger target;
        private final List<Values> values = new CopyOnWriteArrayList<>();

        public CapturingAudit(AuditLogger target) {
            this.target = target;
        }

        public List<Values> all() {
            return values;
        }

        /** 最近一次操作补上的前后值。 */
        public Values last() {
            return values.get(values.size() - 1);
        }

        @Override
        public AuditOperation begin(AuditEvent event) {
            return target.begin(event);
        }

        @Override
        public <T> T call(AuditEvent event, Function<AuditOperation, T> work) {
            return target.call(event, op -> {
                Map<String, String> before = new LinkedHashMap<>();
                Map<String, String> after = new LinkedHashMap<>();
                // 转发给真的操作对象，只在 before、after 经过时抄一份
                AuditOperation[] self = new AuditOperation[1];
                self[0] = (AuditOperation) Proxy.newProxyInstance(AuditOperation.class.getClassLoader(),
                        new Class<?>[] {AuditOperation.class}, (proxy, method, args) -> {
                            if (method.getName().equals("before")) {
                                before.putAll(((AuditValues) args[0]).asMap());
                            } else if (method.getName().equals("after")) {
                                after.putAll(((AuditValues) args[0]).asMap());
                            }
                            Object result;
                            try {
                                result = method.invoke(op, args);
                            } catch (InvocationTargetException e) {
                                throw e.getCause();
                            }
                            return result == op ? self[0] : result;
                        });
                T result = work.apply(self[0]);
                values.add(new Values(event.action(), before, after));
                return result;
            });
        }

        @Override
        public void run(AuditEvent event, Consumer<AuditOperation> work) {
            call(event, op -> {
                work.accept(op);
                return null;
            });
        }

        @Override
        public void record(AuditEvent event) {
            target.record(event);
        }

        @Override
        public void recordFailure(AuditEvent event, ErrorCode errorCode) {
            target.recordFailure(event, errorCode);
        }
    }
}
