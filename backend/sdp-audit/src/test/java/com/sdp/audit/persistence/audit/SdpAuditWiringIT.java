package com.sdp.audit.persistence.audit;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.audit.SdpAuditAutoConfiguration;
import com.sdp.common.app.SdpApp;
import com.sdp.common.app.SdpDatabase;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.QueryAuditRecorder;
import com.sdp.common.datasource.SdpDataSourceAutoConfiguration;
import com.sdp.common.id.persistence.biz.SdpIdAutoConfiguration;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnv;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * 每个应用按它自己的数据源配置起来以后，审计组件装没装上：
 * 能用审计库的五个应用里有“记审计”的两个组件；开放接入网关没有审计库的连接，这两个组件就不存在。
 * 这里只看装配，不写数据。
 */
@SdpIntegrationTest
class SdpAuditWiringIT {

    private static final SdpTestEnv ENV = SdpTestEnv.get();

    private static ApplicationContextRunner runner(SdpApp app) {
        ApplicationContextRunner runner = new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(
                SdpDataSourceAutoConfiguration.class, SdpIdAutoConfiguration.class,
                SdpAuditStoreAutoConfiguration.class, SdpAuditAutoConfiguration.class));
        for (Map.Entry<String, String> entry : ENV.dataSourceProperties(app).entrySet()) {
            runner = runner.withPropertyValues(entry.getKey() + "=" + entry.getValue());
        }
        return runner;
    }

    @ParameterizedTest
    @EnumSource(value = SdpApp.class, names = "GATEWAY", mode = EnumSource.Mode.EXCLUDE)
    void 能用审计库的应用_装上了记审计的组件和注解的拦截(SdpApp app) {
        assertThat(app.allowedDatabases()).contains(SdpDatabase.AUDIT);

        runner(app).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(AuditLogger.class);
            assertThat(context).hasSingleBean(QueryAuditRecorder.class);
            assertThat(context).hasBean(SdpAuditStoreAutoConfiguration.AUDIT_LOG_STORE);
            assertThat(context).hasBean(SdpAuditStoreAutoConfiguration.QUERY_AUDIT_STORE);
            assertThat(context).hasBean("sdpAuditedAdvisor");
        });
    }

    @Test
    void 开放接入网关没有审计库的连接_记审计的组件不存在() {
        assertThat(SdpApp.GATEWAY.allowedDatabases()).doesNotContain(SdpDatabase.AUDIT);

        runner(SdpApp.GATEWAY).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(AuditLogger.class);
            assertThat(context).doesNotHaveBean(QueryAuditRecorder.class);
            assertThat(context).doesNotHaveBean("sdpAuditedAdvisor");
        });
    }
}
