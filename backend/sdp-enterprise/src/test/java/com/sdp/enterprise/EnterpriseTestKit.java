package com.sdp.enterprise;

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
import com.sdp.ports.certification.CertificationStatus;
import com.sdp.ports.certification.EnterpriseCertification;
import com.sdp.ports.certification.EnterpriseCertificationPort;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Function;
import org.assertj.core.api.Assertions;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;

/**
 * 这个模块的测试共用的小东西：能拨动的时钟、内存里的企业认证端口、登录成各种人。
 * 测试用的企业标识都在 H 线专用的 9530000 到 9539999 里。
 */
public final class EnterpriseTestKit {

    private EnterpriseTestKit() {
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

    /** 下游企业的企业管理员。 */
    public static CurrentUser downstreamAdmin(long enterpriseId) {
        return new CurrentUser(enterpriseId * 10 + 1, enterpriseId, PortalSide.DOWNSTREAM,
                Set.of(Role.DN_ADMIN.code()), "dn-admin-" + enterpriseId, "下游企业管理员");
    }

    public static CurrentUser downstream(long enterpriseId, Role role) {
        return new CurrentUser(enterpriseId * 10 + 2, enterpriseId, PortalSide.DOWNSTREAM, Set.of(role.code()),
                "dn-" + enterpriseId, "下游成员");
    }

    public static CurrentUser upstreamAdmin(long enterpriseId) {
        return new CurrentUser(enterpriseId * 10 + 3, enterpriseId, PortalSide.UPSTREAM,
                Set.of(Role.UP_ADMIN.code()), "up-admin-" + enterpriseId, "上游企业管理员");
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

    /** 虚构的统一社会信用代码：18 位，由企业标识得出，互不相同。 */
    public static String creditCode(long enterpriseId) {
        return String.format("91T%015d", enterpriseId);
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

        @Override
        public ZoneId getZone() {
            return EnterpriseTime.ZONE;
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

    /** 内存里的企业认证端口。 */
    public static final class FakeCertification implements EnterpriseCertificationPort {

        private final Map<Long, EnterpriseCertification> byId = new ConcurrentHashMap<>();

        /** 登记一家认证通过的企业，名称和信用代码由企业标识得出。 */
        public FakeCertification certified(long enterpriseId) {
            return put(enterpriseId, "测试企业" + enterpriseId, creditCode(enterpriseId), CertificationStatus.CERTIFIED);
        }

        public FakeCertification put(long enterpriseId, String name, String creditCode, CertificationStatus status) {
            byId.put(enterpriseId, new EnterpriseCertification(enterpriseId, name, creditCode, status,
                    status == CertificationStatus.CERTIFIED ? Instant.parse("2026-01-05T02:00:00Z") : null));
            return this;
        }

        /** 给一家已经登记的企业写上营业执照经营范围（默认登记的没有）；null 是去掉。 */
        public FakeCertification businessScope(long enterpriseId, String businessScope) {
            EnterpriseCertification current = byId.get(enterpriseId);
            byId.put(enterpriseId, new EnterpriseCertification(enterpriseId, current.enterpriseName(),
                    current.unifiedSocialCreditCode(), current.status(), current.certifiedAt(), businessScope));
            return this;
        }

        @Override
        public Optional<EnterpriseCertification> findByEnterpriseId(long enterpriseId) {
            return Optional.ofNullable(byId.get(enterpriseId));
        }

        @Override
        public Optional<EnterpriseCertification> findByCreditCode(String unifiedSocialCreditCode) {
            return byId.values().stream()
                    .filter(cert -> cert.unifiedSocialCreditCode().equals(unifiedSocialCreditCode)).findFirst();
        }
    }

    /**
     * 包在内存留痕外面：内存留痕不记操作过程中补上的前后值，这里把它们另外记下来，测试里好核对。
     */
    public static final class CapturingAudit implements AuditLogger {

        /** 一次操作补上的前后值。 */
        public record Values(AuditAction action, Map<String, String> before, Map<String, String> after) {
        }

        private final AuditLogger target;
        private final List<Values> values = new CopyOnWriteArrayList<>();

        public CapturingAudit(AuditLogger target) {
            this.target = target;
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
                T result = work.apply(new AuditOperation() {
                    @Override
                    public long opId() {
                        return op.opId();
                    }

                    @Override
                    public AuditOperation object(String type, String id) {
                        op.object(type, id);
                        return this;
                    }

                    @Override
                    public AuditOperation targetEnterprise(long enterpriseId) {
                        op.targetEnterprise(enterpriseId);
                        return this;
                    }

                    @Override
                    public AuditOperation summary(String summary) {
                        op.summary(summary);
                        return this;
                    }

                    @Override
                    public AuditOperation reason(String reason) {
                        op.reason(reason);
                        return this;
                    }

                    @Override
                    public AuditOperation refNo(String refNo) {
                        op.refNo(refNo);
                        return this;
                    }

                    @Override
                    public AuditOperation before(AuditValues value) {
                        before.putAll(value.asMap());
                        op.before(value);
                        return this;
                    }

                    @Override
                    public AuditOperation after(AuditValues value) {
                        after.putAll(value.asMap());
                        op.after(value);
                        return this;
                    }

                    @Override
                    public void succeed() {
                        op.succeed();
                    }

                    @Override
                    public void fail(ErrorCode errorCode) {
                        op.fail(errorCode);
                    }

                    @Override
                    public void fail(Throwable error) {
                        op.fail(error);
                    }
                });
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
