package com.sdp.common.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.PortalSide;
import com.sdp.common.context.RequestContext;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class AuditActorsTest {

    @AfterEach
    void clear() {
        RequestContext.clear();
    }

    @Test
    void 没有登录也没有指定_取不到操作主体() {
        assertThat(AuditActors.current()).isEmpty();
    }

    @Test
    void 企业端登录的人_带上用户企业端和角色() {
        RequestContext.setCurrentUser(new CurrentUser(501L, 9001L, PortalSide.DOWNSTREAM, Set.of("B_ROLE", "A_ROLE")));

        AuditActor actor = AuditActors.current().orElseThrow();

        assertThat(actor.type()).isEqualTo(AuditActorType.USER);
        assertThat(actor.side()).isEqualTo(AuditSide.DOWNSTREAM);
        assertThat(actor.userId()).isEqualTo(501L);
        assertThat(actor.enterpriseId()).isEqualTo(9001L);
        assertThat(actor.roles()).containsExactlyInAnyOrder("A_ROLE", "B_ROLE");
    }

    @Test
    void 登录的人带上登录账号_没有给账号的是空串() {
        RequestContext.setCurrentUser(new CurrentUser(501L, 9001L, PortalSide.UPSTREAM, Set.of("UP_ADMIN"),
                "up_admin", "张三"));
        assertThat(AuditActors.current().orElseThrow().name()).as("记的是登录账号，不是姓名").isEqualTo("up_admin");

        RequestContext.setCurrentUser(new CurrentUser(501L, 9001L, PortalSide.UPSTREAM, Set.of("UP_ADMIN")));
        assertThat(AuditActors.current().orElseThrow().name()).isEmpty();
    }

    @Test
    void 登录账号太长_截断到名字的上限_不会因此建不出操作主体() {
        String account = "  " + "u".repeat(100) + "@example.invalid  ";

        AuditActor actor = AuditActors.of(new CurrentUser(501L, 9001L, PortalSide.UPSTREAM, Set.of(), account, null));

        assertThat(actor.name()).hasSize(AuditActor.MAX_NAME).startsWith("uuu").endsWith("…");
        assertThat(AuditActors.accountName(account)).isEqualTo(actor.name());
        assertThat(AuditActors.accountName(null)).isEmpty();
        assertThat(AuditActors.accountName(" dual_admin ")).isEqualTo("dual_admin");
    }

    @Test
    void 平台人员没有所属企业() {
        RequestContext.setCurrentUser(new CurrentUser(7L, null, PortalSide.PLATFORM, Set.of("SECURITY_AUDITOR")));

        AuditActor actor = AuditActors.current().orElseThrow();

        assertThat(actor.side()).isEqualTo(AuditSide.PLATFORM);
        assertThat(actor.enterpriseId()).isNull();
    }

    @Test
    void 三个端都有对应的一方() {
        for (PortalSide side : PortalSide.values()) {
            assertThat(AuditSide.of(side).name()).isEqualTo(side.name());
        }
    }

    @Test
    void 定时任务里明确指定系统任务_出了这段代码就恢复() {
        AuditActor job = AuditActor.system("daily-aggregation");

        String seen = AuditActors.callAs(job, () -> AuditActors.current().orElseThrow().name());

        assertThat(seen).isEqualTo("daily-aggregation");
        assertThat(AuditActors.current()).isEmpty();
    }

    @Test
    void 明确指定的优先于登录的人_嵌套时里面的优先_出来后恢复外面的() {
        RequestContext.setCurrentUser(new CurrentUser(501L, 9001L, PortalSide.UPSTREAM, Set.of()));
        AuditActor outer = AuditActor.system("outer");
        AuditActor inner = AuditActor.systemOnBehalfOf(9002L, "inner");

        AuditActors.runAs(outer, () -> {
            assertThat(AuditActors.current()).contains(outer);
            AuditActors.runAs(inner, () -> assertThat(AuditActors.current()).contains(inner));
            assertThat(AuditActors.current()).contains(outer);
        });

        assertThat(AuditActors.current().orElseThrow().userId()).isEqualTo(501L);
    }

    @Test
    void 指定的代码抛了异常_也恢复() {
        assertThatThrownBy(() -> AuditActors.runAs(AuditActor.system("job"), () -> {
            throw new IllegalStateException("x");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(AuditActors.current()).isEmpty();
    }

    @Test
    void 系统任务和没有登录的主体() {
        AuditActor system = AuditActor.system("job");
        AuditActor onBehalf = AuditActor.systemOnBehalfOf(9001L, "scheduled-delivery");
        AuditActor anonymous = AuditActor.anonymous(AuditSide.UPSTREAM);

        assertThat(system.type()).isEqualTo(AuditActorType.SYSTEM);
        assertThat(system.side()).isEqualTo(AuditSide.SYSTEM);
        assertThat(system.userId()).isNull();
        assertThat(system.enterpriseId()).isNull();
        assertThat(onBehalf.enterpriseId()).isEqualTo(9001L);
        assertThat(anonymous.type()).isEqualTo(AuditActorType.ANONYMOUS);
        assertThat(anonymous.side()).isEqualTo(AuditSide.UPSTREAM);
    }

    @Test
    void 讲不通的操作主体建不出来() {
        assertThatThrownBy(() -> AuditActor.system(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AuditActor(AuditActorType.USER, AuditSide.UPSTREAM, null, 1L, Set.of(), ""))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AuditActor(AuditActorType.USER, AuditSide.UPSTREAM, 1L, null, Set.of(), ""))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AuditActor(AuditActorType.USER, AuditSide.SYSTEM, 1L, 1L, Set.of(), ""))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AuditActor(AuditActorType.SYSTEM, AuditSide.SYSTEM, 1L, null, Set.of(), "job"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AuditActors.runAs(null, () -> { })).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 事件的文字各项限长_打印出来不带内容() {
        AuditEvent event = AuditEvent.of(AuditAction.PARAM_CHANGE)
                .object("DISCLOSURE_PARAM", 12L)
                .summary("改".repeat(600)).reason("因".repeat(600)).refNo("R".repeat(200))
                .build();

        assertThat(event.objectId()).isEqualTo("12");
        assertThat(event.summary()).hasSize(AuditEvent.MAX_TEXT).endsWith("…");
        assertThat(event.reason()).hasSize(AuditEvent.MAX_TEXT);
        assertThat(event.refNo()).hasSize(AuditEvent.MAX_ID);
        assertThat(event.before().isEmpty()).isTrue();
        assertThat(event.toString()).doesNotContain("改改");
        assertThatThrownBy(() -> AuditEvent.of(null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 审计操作挂在当前线程上_嵌套时取最里面的_关闭后恢复() {
        assertThat(AuditScope.current()).isEmpty();
        assertThatThrownBy(AuditScope::require).isInstanceOf(IllegalStateException.class);

        AuditOperation outer = org.mockito.Mockito.mock(AuditOperation.class);
        AuditOperation inner = org.mockito.Mockito.mock(AuditOperation.class);
        try (AuditScope.Binding a = AuditScope.bind(outer)) {
            assertThat(AuditScope.require()).isSameAs(outer);
            try (AuditScope.Binding b = AuditScope.bind(inner)) {
                assertThat(AuditScope.require()).isSameAs(inner);
            }
            assertThat(AuditScope.require()).isSameAs(outer);
        }
        assertThat(AuditScope.current()).isEmpty();
    }
}
