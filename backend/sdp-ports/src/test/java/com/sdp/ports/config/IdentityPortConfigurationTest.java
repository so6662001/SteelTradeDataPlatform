package com.sdp.ports.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.auth.LoginAuthenticator;
import com.sdp.ports.identity.IdentityLoginAuthenticator;
import com.sdp.ports.identity.IdentityPort;
import com.sdp.ports.identity.LoginCredentials;
import com.sdp.ports.identity.stub.StubIdentityPort;
import com.sdp.ports.identity.stub.StubLoginController;
import com.sdp.ports.identity.stub.StubLoginCookie;
import com.sdp.ports.support.LocalStub;
import com.sdp.ports.support.MutableClock;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.core.env.SystemEnvironmentPropertySource;

/**
 * 账号与登录端口的配置：替身的签名密钥没有默认值；没有配置端口就没有登录检查用的那一段；
 * 替身的登录页只在有页面接口的应用里、并且配成替身时才有。
 */
class IdentityPortConfigurationTest {

    private static final String KEY = Base64.getEncoder()
            .encodeToString("only-for-tests-0123456789abcdef!".getBytes(StandardCharsets.UTF_8));
    private static final String PROVIDER_STUB = "sdp.ports.identity.provider=stub";
    private static final String SIGNING_KEY = "sdp.ports.identity.stub.signing-key=" + KEY;

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(SdpPortsAutoConfiguration.class));

    private final WebApplicationContextRunner webRunner = new WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(SdpPortsAutoConfiguration.class));

    private static PortConfigurationException portFailure(AssertableApplicationContext context) {
        assertThat(context).hasFailed();
        Throwable failure = context.getStartupFailure();
        while (failure != null && !(failure instanceof PortConfigurationException)) {
            failure = failure.getCause();
        }
        assertThat(failure).as("启动失败的原因应当是端口配置错误").isNotNull();
        return (PortConfigurationException) failure;
    }

    // ---------- 签名密钥 ----------

    @Test
    void 配成替身而没有配置签名密钥_启动失败_没有默认密钥() {
        runner.withPropertyValues(PROVIDER_STUB).run(context -> {
            PortConfigurationException failure = portFailure(context);
            assertThat(failure.getMessage()).contains("sdp.ports.identity.stub.signing-key").contains("没有配置");
            assertThat(failure.action()).contains("SDP_PORTS_IDENTITY_STUB_SIGNINGKEY").contains("没有默认值");
        });
        runner.withPropertyValues(PROVIDER_STUB, "sdp.ports.identity.stub.signing-key=   ")
                .run(context -> assertThat(portFailure(context).getMessage()).contains("没有配置"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"c2hvcnQ=", "MTIzNDU2Nzg5MDEyMzQ1Njc4OTAxMjM0NTY3ODkwMQ=="})
    void 签名密钥太短_启动失败(String shortKey) {
        runner.withPropertyValues(PROVIDER_STUB, "sdp.ports.identity.stub.signing-key=" + shortKey)
                .run(context -> assertThat(portFailure(context).getMessage()).contains("太短"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"not base64 at all !!!", "changeme-changeme-changeme-changeme-***"})
    void 签名密钥不是Base64_启动失败_提示里不带密钥内容(String bad) {
        runner.withPropertyValues(PROVIDER_STUB, "sdp.ports.identity.stub.signing-key=" + bad).run(context -> {
            PortConfigurationException failure = portFailure(context);
            assertThat(failure.getMessage()).contains("不是合法的 Base64").doesNotContain(bad);
            assertThat(failure.action()).doesNotContain(bad);
        });
    }

    @Test
    void 没有配成替身时_不要求签名密钥() {
        runner.run(context -> assertThat(context).hasNotFailed());
        runner.withPropertyValues("sdp.ports.payment.provider=stub")
                .run(context -> assertThat(context).hasNotFailed());
    }

    // ---------- 只有 stub 和 huodaizi ----------

    @Test
    void 配成huodaizi而真的实现没有接入_启动失败_不退回替身() {
        runner.withPropertyValues("sdp.ports.identity.provider=huodaizi", SIGNING_KEY).run(context -> {
            PortConfigurationException failure = portFailure(context);
            assertThat(failure.getMessage()).contains("sdp.ports.identity.provider=huodaizi")
                    .contains("账号与登录").contains("不会退回本地替身");
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"none", "anonymous", "off", "false", "disabled"})
    void 没有不用登录这个选项(String value) {
        assertThat(PortKind.IDENTITY.noneAllowed()).isFalse();
        runner.withPropertyValues("sdp.ports.identity.provider=" + value, SIGNING_KEY)
                .run(context -> assertThat(portFailure(context).getMessage())
                        .contains("sdp.ports.identity.provider"));
    }

    // ---------- 登记了什么 ----------

    @Test
    void 环境变量的写法也认() {
        runner.withInitializer(context -> context.getEnvironment().getPropertySources().addFirst(
                        new SystemEnvironmentPropertySource("test-systemEnvironment",
                                Map.of("SDP_PORTS_IDENTITY_PROVIDER", "stub",
                                        "SDP_PORTS_IDENTITY_STUB_SIGNINGKEY", KEY))))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(IdentityPort.class)).isInstanceOf(StubIdentityPort.class)
                            .isInstanceOf(LocalStub.class);
                });
    }

    @Test
    void 配成替身时登记替身和登录检查用的那一段_没有配置端口时两个都没有() {
        runner.withPropertyValues(PROVIDER_STUB, SIGNING_KEY).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(IdentityPort.class);
            assertThat(context).hasSingleBean(LoginAuthenticator.class);
            assertThat(context.getBean(LoginAuthenticator.class)).isInstanceOf(IdentityLoginAuthenticator.class);
        });
        runner.run(context -> {
            assertThat(context.getBeanNamesForType(IdentityPort.class)).isEmpty();
            assertThat(context.getBeanNamesForType(LoginAuthenticator.class)).isEmpty();
        });
        runner.withPropertyValues("sdp.ports.identity.provider=  ").run(context ->
                assertThat(context.getBeanNamesForType(LoginAuthenticator.class)).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"sdp-biz-api", "sdp-upstream-api", "sdp-downstream-api"})
    void 替身的登录页_有页面接口的应用配成替身时才有(String appName) {
        webRunner.withPropertyValues("spring.application.name=" + appName, PROVIDER_STUB, SIGNING_KEY)
                .run(context -> assertThat(context).hasSingleBean(StubLoginController.class));
        webRunner.withPropertyValues("spring.application.name=" + appName)
                .run(context -> assertThat(context).doesNotHaveBean(StubLoginController.class));
        // 不是 Web 应用（命令行、测试）时也没有
        runner.withPropertyValues("spring.application.name=" + appName, PROVIDER_STUB, SIGNING_KEY)
                .run(context -> assertThat(context).doesNotHaveBean(StubLoginController.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"sdp-open-gateway", "sdp-processor", "sdp-aggregator", ""})
    void 替身的登录页_没有页面接口的应用里没有(String appName) {
        webRunner.withPropertyValues("spring.application.name=" + appName, PROVIDER_STUB, SIGNING_KEY)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(StubLoginController.class);
                });
    }

    // ---------- 替身的选项 ----------

    @Test
    void 登录态默认十二小时有效_可以配置_用容器里的时钟() {
        MutableClock clock = MutableClock.atFixedStart();
        runner.withPropertyValues(PROVIDER_STUB, SIGNING_KEY).withBean(Clock.class, () -> clock).run(context -> {
            StubIdentityPort port = context.getBean(StubIdentityPort.class);
            assertThat(port.cookieTtlSeconds()).isEqualTo(Duration.ofHours(12).toSeconds());
            LoginCredentials credentials = LoginCredentials.ofCookie(StubLoginCookie.NAME,
                    port.issueCookieValue("dn_admin"));
            assertThat(port.authenticate(credentials).authenticated()).isTrue();
            clock.advance(Duration.ofHours(12));
            assertThat(port.authenticate(credentials).authenticated()).isFalse();
        });
        runner.withPropertyValues(PROVIDER_STUB, SIGNING_KEY, "sdp.ports.identity.stub.session-ttl=30m")
                .run(context -> assertThat(context.getBean(StubIdentityPort.class).cookieTtlSeconds())
                        .isEqualTo(1800));
    }

    @Test
    void 两个进程配同一个密钥_互相认对方发的Cookie_密钥不同就不认() {
        String otherKey = Base64.getEncoder()
                .encodeToString("another-key-0123456789abcdef-xyz".getBytes(StandardCharsets.UTF_8));
        runner.withPropertyValues(PROVIDER_STUB, SIGNING_KEY).run(first -> {
            String issued = first.getBean(StubIdentityPort.class).issueCookieValue("up_admin");
            LoginCredentials credentials = LoginCredentials.ofCookie(StubLoginCookie.NAME, issued);
            runner.withPropertyValues(PROVIDER_STUB, SIGNING_KEY).run(second ->
                    assertThat(second.getBean(IdentityPort.class).authenticate(credentials).authenticated())
                            .isTrue());
            runner.withPropertyValues(PROVIDER_STUB, "sdp.ports.identity.stub.signing-key=" + otherKey)
                    .run(third -> assertThat(third.getBean(IdentityPort.class).authenticate(credentials)
                            .authenticated()).isFalse());
        });
    }
}
