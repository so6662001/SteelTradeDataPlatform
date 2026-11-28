package com.sdp.testsupport.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.app.SdpApp;
import com.sdp.common.app.SdpDatabase;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnv;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * 每个应用继承一次：用应用真正的启动类和 application.yml 去启动，检查访问边界的第二道闸——
 * 配置了它不该用的库、没给密码，启动失败。这是守卫测试，不要删、不要跳过。
 */
@SdpIntegrationTest
public abstract class AbstractAppBoundaryTest {

    private final SdpApp app;
    private final Class<?> applicationClass;

    protected AbstractAppBoundaryTest(SdpApp app, Class<?> applicationClass) {
        this.app = app;
        this.applicationClass = applicationClass;
    }

    private ConfigurableApplicationContext start(Map<String, Object> properties) {
        // 当作启动参数给，优先级比真的环境变量高：开发机上就算设置了同名的环境变量，也不影响这些测试
        String[] args = properties.entrySet().stream()
                .map(entry -> "--" + entry.getKey() + "=" + entry.getValue()).toArray(String[]::new);
        return new SpringApplicationBuilder(applicationClass).web(WebApplicationType.NONE).run(args);
    }

    private Map<String, Object> environment() {
        return new LinkedHashMap<>(SdpTestEnv.get().appEnvironment(app));
    }

    @Test
    void 按自己的配置能启动_能用的库有数据源_不能用的库没有() {
        try (ConfigurableApplicationContext context = start(environment())) {
            for (SdpDatabase database : SdpDatabase.values()) {
                boolean allowed = app.allowedDatabases().contains(database);
                String bean = database.inTransactionalDatabase() ? database.segment() + "DataSource" : "factDatabase";
                assertThat(context.containsBean(bean)).as("%s 的 %s", app.artifactId(), bean).isEqualTo(allowed);
            }
            // 只有能导入的账号才有导入组件
            assertThat(context.containsBean("streamLoadClient")).isEqualTo("sdp_fact_writer".equals(app.factAccount()));
            // 能访问明细库的应用才有字段加密组件
            assertThat(context.containsBean("fieldCrypto"))
                    .isEqualTo(app.allowedDatabases().contains(SdpDatabase.DETAIL));
            assertThat(context.containsBean("sdpIdGenerator")).isTrue();
        }
    }

    @TestFactory
    Stream<DynamicTest> 配置了不该用的库_启动失败() {
        SdpTestEnv env = SdpTestEnv.get();
        return app.forbiddenDatabases().stream().map(forbidden -> DynamicTest.dynamicTest(
                app.artifactId() + " 配 " + forbidden.segment(), () -> {
                    Map<String, Object> properties = environment();
                    String prefix = "sdp.datasource." + forbidden.segment() + ".";
                    // 就算借一个有权限的账号来配，也不行
                    if (forbidden.inTransactionalDatabase()) {
                        properties.put(prefix + "url", env.tidbUrl(forbidden));
                        properties.put(prefix + "username", "sdp_processor");
                        properties.put(prefix + "password", env.tidbPassword("sdp_processor"));
                    } else {
                        properties.put(prefix + "url", env.starrocksUrl());
                        properties.put(prefix + "username", "sdp_fact_reader");
                        properties.put(prefix + "password", env.starrocksPassword("sdp_fact_reader"));
                    }
                    assertThatThrownBy(() -> start(properties).close())
                            .hasStackTraceContaining(app.artifactId() + " 不允许使用" + forbidden.displayName());
                }));
    }

    @Test
    void 没有给数据库密码_启动失败() {
        Map<String, Object> properties = environment();
        properties.put("SDP_TIDB_PASSWORD", "");
        assertThatThrownBy(() -> start(properties).close()).hasStackTraceContaining("password 没有配置");
    }

    @Test
    void 改用迁移账号_启动失败() {
        Map<String, Object> properties = environment();
        properties.put("sdp.datasource.biz.username", "sdp_migrator");
        properties.put("sdp.datasource.biz.password", SdpTestEnv.get().tidbPassword("sdp_migrator"));
        assertThatThrownBy(() -> start(properties).close()).hasStackTraceContaining("不能用管理员账号和迁移账号");
    }

    @Test
    void 能访问明细库的应用没有主密钥_启动失败() {
        if (!app.allowedDatabases().contains(SdpDatabase.DETAIL)) {
            // 不处理价格和金额的应用不需要主密钥：没有也能启动
            Map<String, Object> properties = environment();
            properties.put("SDP_CRYPTO_LOCAL_MASTER_KEY", "");
            start(properties).close();
            return;
        }
        Map<String, Object> properties = environment();
        properties.put("SDP_CRYPTO_LOCAL_MASTER_KEY", "");
        assertThatThrownBy(() -> start(properties).close()).hasStackTraceContaining("没有配置主密钥的来源");
    }
}
