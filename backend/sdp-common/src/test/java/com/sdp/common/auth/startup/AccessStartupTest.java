package com.sdp.common.auth.startup;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.auth.LoginSessions;
import com.sdp.common.auth.event.AuditingSecurityEventListener;
import com.sdp.common.auth.event.LoggingSecurityEventListener;
import com.sdp.common.auth.event.SecurityEventListener;
import com.sdp.common.auth.startup.StartupFixtures.Bare;
import com.sdp.common.auth.startup.StartupFixtures.DeclaredController;
import com.sdp.common.auth.startup.StartupFixtures.DoubleDeclaredController;
import com.sdp.common.auth.startup.StartupFixtures.EmptyAnyController;
import com.sdp.common.auth.startup.StartupFixtures.UndeclaredController;
import com.sdp.common.auth.startup.StartupFixtures.WithAudit;
import com.sdp.common.auth.startup.StartupFixtures.WithAuthenticator;
import com.sdp.common.auth.startup.StartupFixtures.WithStore;
import com.sdp.common.auth.startup.StartupFixtures.WrongPrefixController;
import com.sdp.common.auth.web.AccessConfigurationException;
import com.sdp.common.auth.web.AccessConfigurationFailureAnalyzer;
import com.sdp.common.auth.web.AccessDeclarationValidator;
import com.sdp.common.auth.web.AccessInterceptor;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.diagnostics.FailureAnalysis;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * 守卫测试：身份和权限的接线不对，应用就起不来。各应用的冒烟测试都会把应用真的起起来，
 * 所以 /api/ 下只要有一个接口没有声明权限，构建就失败。
 */
class AccessStartupTest {

    private static ConfigurableApplicationContext start(String appName, WebApplicationType type,
            Class<?>... sources) {
        List<String> args = new ArrayList<>(List.of("--server.port=0", "--spring.main.banner-mode=off"));
        if (appName != null) {
            args.add("--spring.application.name=" + appName);
        }
        return new SpringApplicationBuilder(sources).web(type).run(args.toArray(String[]::new));
    }

    private static ConfigurableApplicationContext startBiz(Class<?>... controllers) {
        List<Class<?>> sources = new ArrayList<>(List.of(Bare.class, WithAuthenticator.class, WithStore.class,
                WithAudit.class));
        sources.addAll(List.of(controllers));
        return start("sdp-biz-api", WebApplicationType.SERVLET, sources.toArray(Class<?>[]::new));
    }

    @Test
    void 接口都声明了权限_能启动_登录检查装上了() {
        try (ConfigurableApplicationContext context = startBiz(DeclaredController.class)) {
            AccessDeclarationValidator validator = context.getBean(AccessDeclarationValidator.class);
            assertThat(validator.violations()).isEmpty();
            assertThat(validator.pageApiCount()).isEqualTo(2);
            assertThat(context.getBeansOfType(AccessInterceptor.class)).hasSize(1);
            assertThat(context.getBeansOfType(LoginSessions.class)).hasSize(1);
        }
    }

    @Test
    void api下有接口没有声明权限_启动失败_提示里指出是哪个接口() {
        assertThat(failure(() -> startBiz(DeclaredController.class, UndeclaredController.class).close()))
                .hasMessageContaining("UndeclaredController.forgotten")
                .hasMessageContaining("/api/biz/bad/forgotten")
                .hasMessageContaining("没有声明权限")
                .hasMessageNotContaining("DeclaredController.me");
    }

    @Test
    void 页面接口的地址不在本应用的前缀下_启动失败() {
        assertThat(failure(() -> startBiz(WrongPrefixController.class).close()))
                .hasMessageContaining("/api/upstream/bad/elsewhere")
                .hasMessageContaining("不在本应用的前缀 /api/biz/ 之下");
    }

    @Test
    void 同一个接口写了两种声明_启动失败() {
        assertThat(failure(() -> startBiz(DoubleDeclaredController.class).close())).hasMessageContaining("只能写一种");
    }

    @Test
    void 满足其一的声明里一个权限点都没有_启动失败() {
        assertThat(failure(() -> startBiz(EmptyAnyController.class).close())).hasMessageContaining("至少要有一个权限点");
    }

    @ParameterizedTest
    @ValueSource(strings = {"sdp-biz-api", "sdp-upstream-api", "sdp-downstream-api"})
    void 有页面接口的应用没有配置登录态的来源_启动失败_不会退回谁都不用登录(String appName) {
        assertThat(failure(() -> start(appName, WebApplicationType.SERVLET, Bare.class, WithStore.class).close()))
                .hasMessageContaining(appName)
                .hasMessageContaining("没有配置登录态从哪里来");
        // 不当作 Web 应用启动（测试、命令行）也一样
        assertThat(failure(() -> start(appName, WebApplicationType.NONE, Bare.class, WithStore.class).close()))
                .hasMessageContaining("没有配置登录态从哪里来");
    }

    @ParameterizedTest
    @ValueSource(strings = {"sdp-biz-api", "sdp-upstream-api", "sdp-downstream-api"})
    void 有页面接口的应用没有审计组件_启动失败_不会退回只写日志(String appName) {
        assertThat(failure(() -> start(appName, WebApplicationType.SERVLET, Bare.class, WithAuthenticator.class,
                WithStore.class).close()))
                .hasMessageContaining(appName)
                .hasMessageContaining("没有审计组件")
                .hasMessageContaining("没法写进审计库");
        assertThat(failure(() -> start(appName, WebApplicationType.NONE, Bare.class, WithAuthenticator.class,
                WithStore.class).close())).hasMessageContaining("没有审计组件");
    }

    @Test
    void 留痕的监听者有两个_写审计库的排在写日志的前面() {
        try (ConfigurableApplicationContext context = startBiz(DeclaredController.class)) {
            List<SecurityEventListener> listeners = context.getBeanProvider(SecurityEventListener.class)
                    .orderedStream().toList();
            assertThat(listeners).hasSize(2);
            assertThat(listeners.get(0)).isInstanceOf(AuditingSecurityEventListener.class);
            assertThat(listeners.get(1)).isInstanceOf(LoggingSecurityEventListener.class);
        }
    }

    @Test
    void 有页面接口的应用没有业务库_启动失败() {
        assertThat(failure(() -> start("sdp-biz-api", WebApplicationType.SERVLET, Bare.class,
                WithAuthenticator.class).close())).hasMessageContaining("没有配置业务库");
    }

    @ParameterizedTest
    @ValueSource(strings = {"sdp-open-gateway", "sdp-processor", "sdp-aggregator"})
    void 没有页面接口的应用不接登录_不要求登录态的来源(String appName) {
        try (ConfigurableApplicationContext context = start(appName, WebApplicationType.SERVLET, Bare.class)) {
            assertThat(context.getBeansOfType(AuditingSecurityEventListener.class)).isEmpty();
            assertThat(context.getBeansOfType(AccessInterceptor.class)).isEmpty();
            assertThat(context.getBeansOfType(AccessDeclarationValidator.class)).isEmpty();
            assertThat(context.getBeansOfType(LoginSessions.class)).isEmpty();
        }
    }

    /** 启动失败的原因里的 {@link AccessConfigurationException}；能启动、或者是因为别的原因失败，测试不通过。 */
    private static AccessConfigurationException failure(Runnable startup) {
        try {
            startup.run();
        } catch (RuntimeException e) {
            for (Throwable cause = e; cause != null; cause = cause.getCause()) {
                if (cause instanceof AccessConfigurationException found) {
                    return found;
                }
            }
            throw new AssertionError("启动失败了，但原因不是身份和权限的接线不对", e);
        }
        throw new AssertionError("应用不应该能启动");
    }

    @Test
    void 启动失败的说明里有原因和处理办法() {
        AccessConfigurationException cause = new AccessConfigurationException("原因", "处理办法");
        FailureAnalysis analysis = new AccessConfigurationFailureAnalyzer()
                .analyze(new IllegalStateException("外层", cause));
        assertThat(analysis.getDescription()).isEqualTo("原因");
        assertThat(analysis.getAction()).isEqualTo("处理办法");
    }
}
