package com.sdp.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.audit.AuditTestKit.Ids;
import com.sdp.audit.AuditTestKit.MemoryStore;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditActors;
import com.sdp.common.audit.AuditErrorCode;
import com.sdp.common.audit.AuditScope;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.audit.Audited;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.PortalSide;
import com.sdp.common.context.RequestContext;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.aop.support.DefaultPointcutAdvisor;
import org.springframework.aop.support.annotation.AnnotationMatchingPointcut;

/**
 * 声明式的用法：方法上加 {@link Audited}。这里直接给对象套上拦截器，不起 Spring 容器；
 * 容器里自动套上、和事务的先后，见 {@link SdpAuditAutoConfigurationTest}。
 */
class AuditedInterceptorTest {

    private final Ids ids = new Ids();
    private final MemoryStore<AuditRow> store = new MemoryStore<>();
    private final DefaultAuditLogger logger = new DefaultAuditLogger(ids,
            AuditTestKit.appender(ids, AuditDigest::of, store), AuditTestKit.CLOCK, "sdp-biz-api");
    private final RoleService target = new RoleService();
    private RoleService service;

    record GrantCommand(long roleId, long enterpriseId, String ticketNo) {
    }

    /** 被审计的业务类的样子。 */
    static class RoleService {

        int executed;

        @Audited(action = AuditAction.ROLE_CHANGE, objectType = "ROLE", objectId = "#command.roleId()",
                targetEnterpriseId = "#command.enterpriseId()", summary = "调整角色的权限点",
                reason = "'工单 ' + #command.ticketNo()", refNo = "#p0.ticketNo()")
        public String grant(GrantCommand command, List<String> permissions) {
            executed++;
            AuditScope.require()
                    .before(AuditValues.builder().putCodes("权限点", List.of("VIEW")).build())
                    .after(AuditValues.builder().putCodes("权限点", permissions).build());
            return "ok";
        }

        @Audited(action = AuditAction.KEY_CREATE, objectType = "API_KEY", summary = "生成密钥")
        public String createKey() {
            executed++;
            String keyId = "K-20261129-7c21";
            AuditScope.require().object("API_KEY", keyId);
            return keyId;
        }

        @Audited(action = AuditAction.POOL_CHANGE, objectType = "POOL", objectId = "#poolId")
        public void changePool(long poolId, boolean reject) throws IOException {
            executed++;
            if (reject) {
                throw new BizException(CommonErrorCode.STATE_CONFLICT);
            }
            if (poolId < 0) {
                throw new IOException("磁盘上的文件 /data/pool-9001.csv 读不出来");
            }
        }

        @Audited(action = AuditAction.PARAM_CHANGE, objectId = "#noSuchParameter.id")
        public void badExpression(String value) {
            executed++;
        }

        @Audited(action = AuditAction.PARAM_CHANGE, targetEnterpriseId = "#value")
        public void badTarget(String value) {
            executed++;
        }

        public void notAudited() {
            executed++;
        }
    }

    @BeforeEach
    void setUp() {
        ProxyFactory factory = new ProxyFactory(target);
        factory.setProxyTargetClass(true);
        factory.addAdvisor(new DefaultPointcutAdvisor(AnnotationMatchingPointcut.forMethodAnnotation(Audited.class),
                new AuditedInterceptor(() -> logger)));
        service = (RoleService) factory.getProxy();
        RequestContext.setCurrentUser(new CurrentUser(7L, null, PortalSide.PLATFORM, Set.of("OPS_LEAD")));
    }

    @AfterEach
    void clear() {
        RequestContext.clear();
    }

    @Test
    void 调用带注解的方法_前后各一行_表达式取到参数_方法里补的前后值在结果行() {
        String result = service.grant(new GrantCommand(31L, 9001L, "T-77"), List.of("VIEW", "EXPORT"));

        assertThat(result).isEqualTo("ok");
        assertThat(store.plainRows()).extracting(AuditRow::outcome).containsExactly("STARTED", "SUCCESS");
        AuditRow started = store.plainRows().get(0);
        assertThat(started.category()).isEqualTo("PERMISSION_CHANGE");
        assertThat(started.action()).isEqualTo("ROLE_CHANGE");
        assertThat(started.objectType()).isEqualTo("ROLE");
        assertThat(started.objectId()).isEqualTo("31");
        assertThat(started.targetEnterpriseId()).isEqualTo(9001L);
        assertThat(started.summary()).isEqualTo("调整角色的权限点");
        assertThat(started.reason()).isEqualTo("工单 T-77");
        assertThat(started.refNo()).isEqualTo("T-77");
        assertThat(started.beforeValue()).isNull();
        AuditRow finished = store.plainRows().get(1);
        assertThat(finished.opId()).isEqualTo(started.opId());
        assertThat(finished.beforeValue()).isEqualTo("{\"权限点\":\"VIEW\"}");
        assertThat(finished.afterValue()).isEqualTo("{\"权限点\":\"VIEW,EXPORT\"}");
    }

    @Test
    void 方法做到一半才知道对象标识_在方法里补() {
        service.createKey();

        assertThat(store.plainRows().get(0).objectId()).isEmpty();
        assertThat(store.plainRows().get(1).objectId()).isEqualTo("K-20261129-7c21");
        assertThat(AuditScope.current()).isEmpty();
    }

    @Test
    void 方法抛业务异常_留下开始加失败_异常原样抛出() {
        assertThatThrownBy(() -> service.changePool(5L, true))
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.STATE_CONFLICT));

        assertThat(store.plainRows()).extracting(AuditRow::outcome).containsExactly("STARTED", "FAILURE");
        assertThat(store.plainRows().get(1).errorCode()).isEqualTo(3102);
        assertThat(store.plainRows().get(1).objectId()).isEqualTo("5");
    }

    @Test
    void 方法抛受检异常_也留下失败_只记类名_异常原样抛出() {
        assertThatThrownBy(() -> service.changePool(-1L, false)).isInstanceOf(IOException.class);

        AuditRow failed = store.plainRows().get(1);
        assertThat(failed.outcome()).isEqualTo("FAILURE");
        assertThat(failed.errorCode()).isEqualTo(5001);
        assertThat(failed.failureReason()).isEqualTo("IOException");
    }

    @Test
    void 开始行写不进去_方法不执行() {
        store.failNext(1);

        assertThatThrownBy(() -> service.createKey())
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(AuditErrorCode.AUDIT_WRITE_FAILED));

        assertThat(target.executed).isZero();
        assertThat(store.rows).isEmpty();
    }

    @Test
    void 没有登录_方法不执行_按未登录报错() {
        RequestContext.setCurrentUser(null);

        assertThatThrownBy(() -> service.createKey())
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.UNAUTHENTICATED));

        assertThat(target.executed).isZero();
        assertThat(store.attempts).isZero();
    }

    @Test
    void 定时任务里调用_用明确指定的系统任务() throws IOException {
        RequestContext.setCurrentUser(null);

        AuditActors.runAs(AuditActor.system("pool-rebuild"), () -> {
            try {
                service.changePool(5L, false);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        });

        assertThat(target.executed).isEqualTo(1);
        assertThat(store.plainRows()).extracting(AuditRow::actorType).containsOnly("SYSTEM");
        assertThat(store.plainRows()).extracting(AuditRow::actorName).containsOnly("pool-rebuild");
    }

    @Test
    void 表达式算不出来_方法不执行_也不留半截的审计() {
        assertThatThrownBy(() -> service.badExpression("x")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("objectId").hasMessageContaining("badExpression");
        assertThatThrownBy(() -> service.badTarget("不是数字")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("targetEnterpriseId");

        assertThat(target.executed).isZero();
        assertThat(store.attempts).isZero();
    }

    @Test
    void 没有注解的方法不留痕() {
        service.notAudited();

        assertThat(target.executed).isEqualTo(1);
        assertThat(store.attempts).isZero();
    }
}
