package com.sdp.common.auth.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditActorType;
import com.sdp.common.audit.AuditCategory;
import com.sdp.common.audit.AuditErrorCode;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.audit.AuditSide;
import com.sdp.common.auth.AuthTestSupport.MutableClock;
import com.sdp.common.auth.RecordingAuditLogger;
import com.sdp.common.auth.RecordingAuditLogger.Row;
import com.sdp.common.context.PortalSide;
import com.sdp.common.error.BizException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.Ordered;

/**
 * 九种安全事件各记成什么样的审计、留痕写不进去时怎么办、被拒绝类的事件怎么限频。
 * 这里直接把事件交给监听者，审计用放在内存里的替身；整条链路（请求进来到审计行）在 AccessInterceptorAuditTest 里。
 */
@ExtendWith(OutputCaptureExtension.class)
class AuditingSecurityEventListenerTest {

    private static final long USER = 31L;
    private static final long ENTERPRISE = 400L;

    private final MutableClock clock = new MutableClock();
    private final RecordingAuditLogger audit = new RecordingAuditLogger();
    private final AuditingSecurityEventListener listener = new AuditingSecurityEventListener(() -> audit,
            AuditSide.PLATFORM, clock);

    private SecurityEvent event(SecurityEventType type, Long userId, String account, Long enterpriseId,
            PortalSide side, Set<String> roles, Map<String, String> detail) {
        return new SecurityEvent(type, Instant.now(clock), "req-0123456789abcdef", userId, account, enterpriseId, side,
                roles, detail);
    }

    /** 已经在某一端里的登录的人。 */
    private SecurityEvent byUser(SecurityEventType type, Map<String, String> detail) {
        return event(type, USER, "acc31", ENTERPRISE, PortalSide.DOWNSTREAM, Set.of("DN_ADMIN", "DN_DATA"), detail);
    }

    private SecurityEvent anonymous(SecurityEventType type, Map<String, String> detail) {
        return event(type, null, null, null, null, null, detail);
    }

    private static Map<String, String> api(String method, String pattern, String reason) {
        return Map.of("method", method, "path", pattern, "pattern", pattern, "reason", reason);
    }

    private Row only() {
        assertThat(audit.rows()).hasSize(1);
        return audit.rows().get(0);
    }

    private static void assertUser(AuditActor actor) {
        assertThat(actor.type()).isEqualTo(AuditActorType.USER);
        assertThat(actor.side()).isEqualTo(AuditSide.DOWNSTREAM);
        assertThat(actor.userId()).isEqualTo(USER);
        assertThat(actor.enterpriseId()).isEqualTo(ENTERPRISE);
        assertThat(actor.roles()).containsExactlyInAnyOrder("DN_ADMIN", "DN_DATA");
        assertThat(actor.name()).isEqualTo("acc31");
    }

    private static void assertAnonymous(AuditActor actor) {
        assertThat(actor.type()).isEqualTo(AuditActorType.ANONYMOUS);
        assertThat(actor.side()).as("不知道在哪一端，按应用所在的一端").isEqualTo(AuditSide.PLATFORM);
        assertThat(actor.userId()).isNull();
        assertThat(actor.enterpriseId()).isNull();
        assertThat(actor.roles()).isEmpty();
    }

    // ---------------------------------------------------------------- 每种事件记成什么

    @ParameterizedTest
    @EnumSource(SecurityEventType.class)
    void 每一种事件都有对应的审计动作_没有漏掉的(SecurityEventType type) {
        listener.onEvent(byUser(type, Map.of("from", "DOWNSTREAM", "to", "UPSTREAM", "target", "UPSTREAM")));

        assertThat(audit.rows()).as(type + " 应当留下一行审计").hasSize(1);
    }

    @ParameterizedTest
    @CsvSource({
            "LOGIN_SUCCEEDED,      LOGIN,               LOGIN,             SUCCESS, ",
            "LOGIN_REJECTED,       LOGIN,               LOGIN,             FAILURE, 1101",
            "LOGOUT,               LOGOUT,              LOGIN,             SUCCESS, ",
            "CREDENTIAL_REJECTED,  CREDENTIAL_REJECTED, LOGIN,             FAILURE, 1101",
            "PORTAL_SWITCHED,      PORTAL_SWITCH,       LOGIN,             SUCCESS, ",
            "PORTAL_SWITCH_DENIED, PORTAL_SWITCH,       LOGIN,             FAILURE, 1102",
            "ACCESS_DENIED,        ACCESS_DENIED,       LOGIN,             FAILURE, 1102",
            "CROSS_SITE_REJECTED,  CROSS_SITE_REJECTED, LOGIN,             FAILURE, 1301",
            "ROLE_CONFLICT,        ROLE_CONFLICT,       PERMISSION_CHANGE, SUCCESS, "})
    void 事件和审计动作的对应(SecurityEventType type, AuditAction action, AuditCategory category,
            AuditOutcome outcome, Integer errorCode) {
        listener.onEvent(byUser(type, Map.of()));

        Row row = only();
        assertThat(row.event().action()).isEqualTo(action);
        assertThat(row.event().action().category()).isEqualTo(category);
        assertThat(row.outcome()).isEqualTo(outcome);
        assertThat(row.errorCode()).isEqualTo(errorCode);
    }

    @Test
    void 登录_主体是登录的人_带上落在哪一端和那一端生效的角色() {
        listener.onEvent(byUser(SecurityEventType.LOGIN_SUCCEEDED, Map.of("via", "stub")));

        Row row = only();
        assertUser(row.actor());
        assertThat(row.event().objectType()).isEqualTo("ACCOUNT");
        assertThat(row.event().objectId()).isEqualTo("acc31");
        assertThat(row.event().summary()).isEqualTo("登录");
        assertThat(row.event().reason()).isEqualTo("本地替身的登录页");
        assertThat(row.event().targetEnterpriseId()).as("不另外指定，按主体自己的企业记").isNull();
        assertThat(row.event().before().isEmpty()).isTrue();
        assertThat(row.event().after().isEmpty()).isTrue();
    }

    @Test
    void 退出_主体是登录的人() {
        listener.onEvent(byUser(SecurityEventType.LOGOUT, Map.of("via", "stub")));

        Row row = only();
        assertUser(row.actor());
        assertThat(row.event().action()).isEqualTo(AuditAction.LOGOUT);
        assertThat(row.event().objectId()).isEqualTo("acc31");
        assertThat(row.event().summary()).isEqualTo("退出登录");
    }

    @Test
    void 平台运营人员没有所属企业() {
        listener.onEvent(event(SecurityEventType.LOGIN_SUCCEEDED, 41L, "op_operator", null, PortalSide.PLATFORM,
                Set.of("OP_OPERATOR"), Map.of()));

        AuditActor actor = only().actor();
        assertThat(actor.type()).isEqualTo(AuditActorType.USER);
        assertThat(actor.side()).isEqualTo(AuditSide.PLATFORM);
        assertThat(actor.enterpriseId()).isNull();
        assertThat(actor.name()).isEqualTo("op_operator");
    }

    @Test
    void 登录凭据有效但在本板块没有任何身份_记成没有登录_带上账号名_用被操作企业标出是哪家() {
        listener.onEvent(event(SecurityEventType.LOGIN_SUCCEEDED, 51L, "no_identity", 500L, null, null, Map.of()));
        listener.onEvent(event(SecurityEventType.ACCESS_DENIED, 51L, "no_identity", 500L, null, null,
                api("GET", "/api/biz/session", "账号在本板块没有任何身份")));

        assertThat(audit.rows()).hasSize(2);
        for (Row row : audit.rows()) {
            assertThat(row.actor().type()).isEqualTo(AuditActorType.ANONYMOUS);
            assertThat(row.actor().side()).isEqualTo(AuditSide.PLATFORM);
            assertThat(row.actor().userId()).isNull();
            assertThat(row.actor().enterpriseId()).isNull();
            assertThat(row.actor().name()).isEqualTo("no_identity");
            assertThat(row.event().targetEnterpriseId()).isEqualTo(500L);
        }
        assertThat(audit.rows().get(1).event().reason()).isEqualTo("账号在本板块没有任何身份");
    }

    @Test
    void 登录被拒绝_主体是没有登录_不记对方填的账号() {
        // 发事件的地方本来就不带账号；万一带了，也不该进审计
        listener.onEvent(event(SecurityEventType.LOGIN_REJECTED, null, "someone-typed-this", null, null, null,
                Map.of("reason", "替身里没有这个种子账号")));

        Row row = only();
        assertAnonymous(row.actor());
        assertThat(row.actor().name()).isEmpty();
        assertThat(row.event().action()).isEqualTo(AuditAction.LOGIN);
        assertThat(row.event().objectId()).isEmpty();
        assertThat(row.event().summary()).isEqualTo("登录被拒绝");
        assertThat(row.event().reason()).isEqualTo("替身里没有这个种子账号");
        assertThat(row.event().targetEnterpriseId()).isNull();
        assertThat(row.text()).doesNotContain("someone-typed-this");
    }

    @Test
    void 登录凭据验证不通过_主体是没有登录_只记原因的类别() {
        listener.onEvent(anonymous(SecurityEventType.CREDENTIAL_REJECTED, Map.of("reason", "INVALID_SIGNATURE")));

        Row row = only();
        assertAnonymous(row.actor());
        assertThat(row.event().summary()).isEqualTo("登录凭据验证不通过");
        assertThat(row.event().reason()).isEqualTo("INVALID_SIGNATURE");
        assertThat(row.event().objectType()).isEmpty();
        assertThat(row.event().objectId()).isEmpty();
    }

    @Test
    void 原因不是编码的样子_一律记成OTHER_免得原文混进审计() {
        listener.onEvent(anonymous(SecurityEventType.CREDENTIAL_REJECTED,
                Map.of("reason", "SDP_STUB_LOGIN=v1.abc.def 签名不对")));

        Row row = only();
        assertThat(row.event().reason()).isEqualTo("OTHER");
        assertThat(row.text()).doesNotContain("v1.abc.def");
    }

    @Test
    void 跨站请求被拒绝_记接口的地址模式_没有匹配到接口的不记地址() {
        listener.onEvent(anonymous(SecurityEventType.CROSS_SITE_REJECTED,
                api("POST", "/api/biz/session/switch-portal", "请求来源不是本站")));
        clock.advance(Duration.ofMinutes(2));
        listener.onEvent(anonymous(SecurityEventType.CROSS_SITE_REJECTED,
                Map.of("method", "POST", "path", "/api/biz/whatever/<script>", "reason", "请求来源不是本站")));

        assertThat(audit.rows()).hasSize(2);
        Row matched = audit.rows().get(0);
        assertAnonymous(matched.actor());
        assertThat(matched.event().objectType()).isEqualTo("API");
        assertThat(matched.event().objectId()).isEqualTo("POST /api/biz/session/switch-portal");
        assertThat(matched.event().summary()).isEqualTo("改数据的请求不是本站页面发起的");
        assertThat(matched.errorCode()).isEqualTo(1301);
        Row unmatched = audit.rows().get(1);
        assertThat(unmatched.event().objectId()).isEmpty();
        assertThat(unmatched.text()).doesNotContain("whatever").doesNotContain("script");
    }

    @Test
    void 请求方法不是正常的样子_不记() {
        listener.onEvent(byUser(SecurityEventType.ACCESS_DENIED,
                Map.of("method", "GET /x HTTP/1.1", "pattern", "/api/biz/t/{id}", "reason", "需要 UP_DASHBOARD:READ")));

        assertThat(only().event().objectId()).isEqualTo("/api/biz/t/{id}");
    }

    @Test
    void 访问被拒绝_主体是登录的人_记接口和需要的权限() {
        listener.onEvent(byUser(SecurityEventType.ACCESS_DENIED,
                api("GET", "/api/biz/t/enterprises/{enterpriseId}/pool", "需要 UP_POOL_MEMBERS:READ")));

        Row row = only();
        assertUser(row.actor());
        assertThat(row.event().objectType()).isEqualTo("API");
        assertThat(row.event().objectId()).isEqualTo("GET /api/biz/t/enterprises/{enterpriseId}/pool");
        assertThat(row.event().summary()).isEqualTo("访问被拒绝");
        assertThat(row.event().reason()).isEqualTo("需要 UP_POOL_MEMBERS:READ");
        assertThat(row.event().before().isEmpty()).isTrue();
        assertThat(row.event().after().isEmpty()).isTrue();
    }

    @Test
    void 切换身份被拒绝_记要切换到哪一端() {
        listener.onEvent(byUser(SecurityEventType.PORTAL_SWITCH_DENIED, Map.of("target", "PLATFORM")));

        Row row = only();
        assertUser(row.actor());
        assertThat(row.event().action()).isEqualTo(AuditAction.PORTAL_SWITCH);
        assertThat(row.event().objectType()).isEqualTo("PORTAL");
        assertThat(row.event().objectId()).isEqualTo("PLATFORM");
        assertThat(row.event().summary()).isEqualTo("切换身份被拒绝");
        assertThat(row.event().reason()).isEqualTo("账号没有要切换到的身份");
    }

    @Test
    void 角色冲突_前面是账号带的角色_后面是生效的角色() {
        listener.onEvent(event(SecurityEventType.ROLE_CONFLICT, 44L, "op_conflict", null, PortalSide.PLATFORM,
                Set.of("OP_MASTER"), Map.of("suppressed", "OP_OPERATOR,OP_AUDITOR")));

        Row row = only();
        assertThat(row.outcome()).isEqualTo(AuditOutcome.SUCCESS);
        assertThat(row.actor().type()).isEqualTo(AuditActorType.USER);
        assertThat(row.actor().roles()).as("主体的角色是生效的那些").containsExactly("OP_MASTER");
        assertThat(row.event().objectType()).isEqualTo("ACCOUNT");
        assertThat(row.event().objectId()).isEqualTo("op_conflict");
        assertThat(row.event().before().asMap()).containsExactly(
                Map.entry("账号带的角色", "OP_AUDITOR,OP_MASTER,OP_OPERATOR"));
        assertThat(row.event().after().asMap()).containsExactly(Map.entry("生效的角色", "OP_MASTER"));
    }

    // ---------------------------------------------------------------- 切换身份：先留痕再动手

    private SecurityEvent switching() {
        return byUser(SecurityEventType.PORTAL_SWITCHED,
                Map.of("from", "DOWNSTREAM", "to", "UPSTREAM", "toRoles", "UP_ADMIN,UP_FINANCE"));
    }

    @Test
    void 切换身份_动手之前有开始行_做完有成功行_带前后的端和角色() {
        List<String> order = new ArrayList<>();

        String result = listener.around(switching(), () -> {
            order.add("开始行已经有了：" + audit.rows().size());
            return "switched";
        });

        assertThat(result).isEqualTo("switched");
        assertThat(order).containsExactly("开始行已经有了：1");
        assertThat(audit.rows()).extracting(Row::outcome).containsExactly(AuditOutcome.STARTED, AuditOutcome.SUCCESS);
        assertThat(audit.rows().get(1).opId()).isEqualTo(audit.rows().get(0).opId());
        AuditEvent event = audit.rows().get(0).event();
        assertUser(audit.rows().get(0).actor());
        assertThat(event.action()).isEqualTo(AuditAction.PORTAL_SWITCH);
        assertThat(event.objectType()).isEqualTo("PORTAL");
        assertThat(event.objectId()).isEqualTo("UPSTREAM");
        assertThat(event.summary()).isEqualTo("切换身份");
        assertThat(event.before().asMap()).containsExactly(Map.entry("所在的端", "DOWNSTREAM"),
                Map.entry("生效的角色", "DN_ADMIN,DN_DATA"));
        assertThat(event.after().asMap()).containsExactly(Map.entry("所在的端", "UPSTREAM"),
                Map.entry("生效的角色", "UP_ADMIN,UP_FINANCE"));
    }

    @Test
    void 切换身份_开始行写不进去_不动手_报5401() {
        audit.failWrites(true);
        AtomicInteger executed = new AtomicInteger();

        assertThatThrownBy(() -> listener.around(switching(), executed::incrementAndGet))
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(AuditErrorCode.AUDIT_WRITE_FAILED));

        assertThat(executed).hasValue(0);
        assertThat(audit.rows()).isEmpty();
    }

    @Test
    void 切换身份_动手的时候出错_记失败_异常原样抛出() {
        IllegalStateException boom = new IllegalStateException("业务库写不进去");

        assertThatThrownBy(() -> listener.around(switching(), () -> {
            throw boom;
        })).isSameAs(boom);

        assertThat(audit.rows()).extracting(Row::outcome).containsExactly(AuditOutcome.STARTED, AuditOutcome.FAILURE);
        assertThat(audit.rows().get(1).opId()).isEqualTo(audit.rows().get(0).opId());
    }

    @Test
    void 别的事件走around_先收到事件再执行动作() {
        String result = listener.around(byUser(SecurityEventType.LOGOUT, Map.of()),
                () -> "行数：" + audit.rows().size());

        assertThat(result).isEqualTo("行数：1");
    }

    // ---------------------------------------------------------------- 留痕写不进去

    @ParameterizedTest
    @EnumSource(value = SecurityEventType.class, names = {"LOGIN_SUCCEEDED", "LOGOUT", "PORTAL_SWITCHED"})
    void 登录_退出_切换_留痕写不进去_异常抛给触发的地方(SecurityEventType type) {
        audit.failWrites(true);

        assertThatThrownBy(() -> listener.onEvent(byUser(type, Map.of("from", "DOWNSTREAM", "to", "UPSTREAM"))))
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(AuditErrorCode.AUDIT_WRITE_FAILED));
    }

    @ParameterizedTest
    @EnumSource(value = SecurityEventType.class, names = {"LOGIN_REJECTED", "CREDENTIAL_REJECTED",
            "CROSS_SITE_REJECTED", "ACCESS_DENIED", "PORTAL_SWITCH_DENIED", "ROLE_CONFLICT"})
    void 被拒绝类的事件和角色冲突_留痕写不进去_不抛异常_只打错误日志(SecurityEventType type, CapturedOutput output) {
        audit.failWrites(true);

        listener.onEvent(byUser(type, Map.of("target", "PLATFORM", "reason", "EXPIRED")));

        assertThat(audit.attempts()).as("试着写过").isEqualTo(1);
        assertThat(audit.rows()).isEmpty();
        assertThat(output.getAll()).contains("没有写进审计").contains("错误码 5401");
    }

    @Test
    void 被拒绝的事件没写进去_同一个窗口里不再去写_下个窗口的那一行把没记的次数带出去() {
        SecurityEvent denied = byUser(SecurityEventType.ACCESS_DENIED, api("GET", "/api/biz/t/x", "需要 UP_DASHBOARD:READ"));
        audit.failWrites(true);
        listener.onEvent(denied);
        listener.onEvent(denied);
        listener.onEvent(denied);
        assertThat(audit.attempts()).as("审计库出问题期间，同一个键一个窗口里只去写一次").isEqualTo(1);

        audit.failWrites(false);
        clock.advance(Duration.ofMinutes(1));
        listener.onEvent(denied);

        assertThat(only().event().summary()).isEqualTo("访问被拒绝（上一条之后另有 3 次同样的拒绝没有逐条记）");
    }

    // ---------------------------------------------------------------- 限频

    @Test
    void 同一个人反复撞同一个接口_一分钟里只记一行_过了一分钟再记一行并带上次数() {
        SecurityEvent denied = byUser(SecurityEventType.ACCESS_DENIED, api("GET", "/api/biz/t/x", "需要 UP_DASHBOARD:READ"));
        for (int i = 0; i < 50; i++) {
            listener.onEvent(denied);
            clock.advance(Duration.ofSeconds(1));
        }
        assertThat(audit.rows()).hasSize(1);
        assertThat(audit.rows().get(0).event().summary()).isEqualTo("访问被拒绝");

        clock.advance(Duration.ofSeconds(10));
        listener.onEvent(denied);

        assertThat(audit.rows()).hasSize(2);
        assertThat(audit.rows().get(1).event().summary()).isEqualTo("访问被拒绝（上一条之后另有 49 次同样的拒绝没有逐条记）");
    }

    @Test
    void 不同的人_不同的接口_不同的端_分开记() {
        listener.onEvent(byUser(SecurityEventType.ACCESS_DENIED, api("GET", "/api/biz/t/x", "r")));
        listener.onEvent(byUser(SecurityEventType.ACCESS_DENIED, api("POST", "/api/biz/t/x", "r")));
        listener.onEvent(byUser(SecurityEventType.ACCESS_DENIED, api("GET", "/api/biz/t/y", "r")));
        listener.onEvent(event(SecurityEventType.ACCESS_DENIED, 32L, "acc32", ENTERPRISE, PortalSide.DOWNSTREAM,
                Set.of(), api("GET", "/api/biz/t/x", "r")));
        listener.onEvent(event(SecurityEventType.ACCESS_DENIED, USER, "acc31", ENTERPRISE, PortalSide.UPSTREAM,
                Set.of(), api("GET", "/api/biz/t/x", "r")));
        listener.onEvent(byUser(SecurityEventType.PORTAL_SWITCH_DENIED, Map.of("target", "PLATFORM")));
        listener.onEvent(byUser(SecurityEventType.PORTAL_SWITCH_DENIED, Map.of("target", "UPSTREAM")));

        assertThat(audit.rows()).hasSize(7);

        // 同样的再来一遍，都不记
        listener.onEvent(byUser(SecurityEventType.ACCESS_DENIED, api("GET", "/api/biz/t/x", "r")));
        listener.onEvent(byUser(SecurityEventType.PORTAL_SWITCH_DENIED, Map.of("target", "PLATFORM")));
        assertThat(audit.rows()).hasSize(7);
    }

    @Test
    void 没有登录的人换着地址和方法发请求_绕不过限频() {
        for (int i = 0; i < 200; i++) {
            listener.onEvent(anonymous(SecurityEventType.CROSS_SITE_REJECTED,
                    api(i % 2 == 0 ? "POST" : "DELETE", "/api/biz/t/" + i, "请求来源不是本站")));
            listener.onEvent(anonymous(SecurityEventType.CROSS_SITE_REJECTED,
                    Map.of("method", "POST", "path", "/api/biz/nowhere/" + i, "reason", "请求来源不是本站")));
            listener.onEvent(anonymous(SecurityEventType.LOGIN_REJECTED, Map.of("reason", "替身里没有这个种子账号")));
        }

        assertThat(audit.of(AuditAction.CROSS_SITE_REJECTED)).hasSize(1);
        assertThat(audit.of(AuditAction.LOGIN)).hasSize(1);
    }

    @Test
    void 凭据验不过的按原因的类别分开记_类别不是编码样子的都算一类() {
        for (int i = 0; i < 100; i++) {
            listener.onEvent(anonymous(SecurityEventType.CREDENTIAL_REJECTED, Map.of("reason", "EXPIRED")));
            listener.onEvent(anonymous(SecurityEventType.CREDENTIAL_REJECTED, Map.of("reason", "INVALID_SIGNATURE")));
            listener.onEvent(anonymous(SecurityEventType.CREDENTIAL_REJECTED, Map.of("reason", "随便填的 " + i)));
        }

        assertThat(audit.rows()).extracting(row -> row.event().reason())
                .containsExactly("EXPIRED", "INVALID_SIGNATURE", "OTHER");
    }

    @Test
    void 登录_退出_切换成功不限频_每次都记() {
        for (int i = 0; i < 5; i++) {
            listener.onEvent(byUser(SecurityEventType.LOGIN_SUCCEEDED, Map.of()));
            listener.onEvent(byUser(SecurityEventType.LOGOUT, Map.of()));
            listener.around(switching(), () -> null);
        }

        assertThat(audit.of(AuditAction.LOGIN)).hasSize(5);
        assertThat(audit.of(AuditAction.LOGOUT)).hasSize(5);
        assertThat(audit.of(AuditAction.PORTAL_SWITCH)).as("每次两行").hasSize(10);
    }

    // ---------------------------------------------------------------- 其他

    @Test
    void 排在别的监听者前面() {
        assertThat(listener.getOrder()).isEqualTo(Ordered.HIGHEST_PRECEDENCE);
    }

    @Test
    void 账号名太长_截断以后照样能记() {
        String longAccount = "a".repeat(200) + "@example.invalid";
        listener.onEvent(event(SecurityEventType.LOGIN_SUCCEEDED, USER, longAccount, ENTERPRISE,
                PortalSide.UPSTREAM, Set.of(), Map.of()));
        listener.onEvent(event(SecurityEventType.LOGIN_SUCCEEDED, 51L, longAccount, 500L, null, null, Map.of()));

        assertThat(audit.rows()).hasSize(2);
        assertThat(audit.rows()).allSatisfy(row -> assertThat(row.actor().name()).hasSize(64).endsWith("…"));
    }
}
