package com.sdp.common.datasource;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.app.SdpApp;
import com.sdp.common.app.SdpDatabase;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/**
 * 启动检查（访问边界的第二道闸）：应用配置了不该用的库、用了不是自己的账号，启动失败。
 */
class SdpDataSourceGuardTest {

    private static SdpDataSourceSettings settings(SdpDatabase database, String username) {
        SdpDataSourceSettings settings = new SdpDataSourceSettings();
        String address = database.inTransactionalDatabase() ? "127.0.0.1:4000" : "127.0.0.1:9030";
        settings.setUrl("jdbc:mysql://" + address + "/" + database.schema());
        settings.setUsername(username);
        settings.setPassword("x");
        return settings;
    }

    private static String account(SdpApp app, SdpDatabase database) {
        return database.inTransactionalDatabase() ? app.transactionalAccount() : app.factAccount();
    }

    private static Map<String, SdpDataSourceSettings> allowedConfig(SdpApp app) {
        Map<String, SdpDataSourceSettings> configured = new LinkedHashMap<>();
        for (SdpDatabase database : app.allowedDatabases()) {
            configured.put(database.segment(), settings(database, account(app, database)));
        }
        return configured;
    }

    @TestFactory
    Stream<DynamicTest> 每个应用配置自己能用的库_通过() {
        return Stream.of(SdpApp.values()).map(app -> DynamicTest.dynamicTest(app.artifactId(),
                () -> assertThatCode(() -> SdpDataSourceGuard.check(app.artifactId(), allowedConfig(app)))
                        .doesNotThrowAnyException()));
    }

    @TestFactory
    Stream<DynamicTest> 每个应用配置任何一个不该用的库_启动失败() {
        List<DynamicTest> tests = new ArrayList<>();
        for (SdpApp app : SdpApp.values()) {
            for (SdpDatabase forbidden : app.forbiddenDatabases()) {
                tests.add(DynamicTest.dynamicTest(app.artifactId() + " 配 " + forbidden.segment(), () -> {
                    Map<String, SdpDataSourceSettings> configured = allowedConfig(app);
                    // 就算借用一个有权限的账号也不行
                    String borrowed = forbidden.inTransactionalDatabase() ? "sdp_processor" : "sdp_fact_reader";
                    configured.put(forbidden.segment(), settings(forbidden, borrowed));
                    assertThatThrownBy(() -> SdpDataSourceGuard.check(app.artifactId(), configured))
                            .isInstanceOf(SdpDataSourceConfigException.class)
                            .hasMessageContaining(app.artifactId())
                            .hasMessageContaining("不允许使用" + forbidden.displayName());
                }));
            }
        }
        return tests.stream();
    }

    @Test
    void 三条边界_上游碰不到明细库_业务服务碰不到明细库数据池结果库事实库() {
        assertThatThrownBy(() -> SdpDataSourceGuard.check("sdp-upstream-api",
                Map.of("detail", settings(SdpDatabase.DETAIL, "sdp_upstream"))))
                .isInstanceOf(SdpDataSourceConfigException.class).hasMessageContaining("明细库");
        for (SdpDatabase database : List.of(SdpDatabase.DETAIL, SdpDatabase.POOL, SdpDatabase.FACT)) {
            assertThatThrownBy(() -> SdpDataSourceGuard.check("sdp-biz-api",
                    Map.of(database.segment(), settings(database, "sdp_biz"))))
                    .isInstanceOf(SdpDataSourceConfigException.class).hasMessageContaining(database.displayName());
        }
    }

    @Test
    void 只配了库名没有配地址_也算配置了不该用的库() {
        assertThatThrownBy(() -> SdpDataSourceGuard.check("sdp-biz-api",
                Map.of("detail", new SdpDataSourceSettings())))
                .isInstanceOf(SdpDataSourceConfigException.class);
    }

    @Test
    void 用管理员账号或迁移账号_启动失败() {
        for (String account : List.of("root", "sdp_migrator", "xxl_job", "ROOT")) {
            assertThatThrownBy(() -> SdpDataSourceGuard.check("sdp-biz-api",
                    Map.of("biz", settings(SdpDatabase.BIZ, account))))
                    .as(account).isInstanceOf(SdpDataSourceConfigException.class)
                    .hasMessageContaining("不能用管理员账号和迁移账号");
        }
    }

    @Test
    void 用别的应用的账号_启动失败() {
        assertThatThrownBy(() -> SdpDataSourceGuard.check("sdp-open-gateway",
                Map.of("biz", settings(SdpDatabase.BIZ, "sdp_biz"))))
                .isInstanceOf(SdpDataSourceConfigException.class).hasMessageContaining("sdp_gateway");
        assertThatThrownBy(() -> SdpDataSourceGuard.check("sdp-upstream-api",
                Map.of("fact", settings(SdpDatabase.FACT, "sdp_fact_writer"))))
                .isInstanceOf(SdpDataSourceConfigException.class).hasMessageContaining("sdp_fact_reader");
    }

    @Test
    void 没有账号或没有密码_启动失败_提示里没有密码() {
        SdpDataSourceSettings noUser = settings(SdpDatabase.BIZ, null);
        assertThatThrownBy(() -> SdpDataSourceGuard.check("sdp-biz-api", Map.of("biz", noUser)))
                .isInstanceOf(SdpDataSourceConfigException.class).hasMessageContaining("username");
        SdpDataSourceSettings noPassword = settings(SdpDatabase.BIZ, "sdp_biz");
        noPassword.setPassword(" ");
        assertThatThrownBy(() -> SdpDataSourceGuard.check("sdp-biz-api", Map.of("biz", noPassword)))
                .isInstanceOf(SdpDataSourceConfigException.class).hasMessageContaining("password 没有配置");
    }

    @Test
    void 地址连的不是这个库_启动失败() {
        SdpDataSourceSettings wrongSchema = settings(SdpDatabase.BIZ, "sdp_biz");
        wrongSchema.setUrl("jdbc:mysql://127.0.0.1:4000/sdp_detail");
        assertThatThrownBy(() -> SdpDataSourceGuard.check("sdp-biz-api", Map.of("biz", wrongSchema)))
                .isInstanceOf(SdpDataSourceConfigException.class).hasMessageContaining("sdp_detail");
        SdpDataSourceSettings noSchema = settings(SdpDatabase.BIZ, "sdp_biz");
        noSchema.setUrl("jdbc:mysql://127.0.0.1:4000");
        assertThatThrownBy(() -> SdpDataSourceGuard.check("sdp-biz-api", Map.of("biz", noSchema)))
                .isInstanceOf(SdpDataSourceConfigException.class).hasMessageContaining("格式不对");
        SdpDataSourceSettings otherProtocol = settings(SdpDatabase.BIZ, "sdp_biz");
        otherProtocol.setUrl("jdbc:h2:mem:sdp_biz");
        assertThatThrownBy(() -> SdpDataSourceGuard.check("sdp-biz-api", Map.of("biz", otherProtocol)))
                .isInstanceOf(SdpDataSourceConfigException.class);
    }

    @Test
    void 不认识的应用名或库名_启动失败() {
        assertThatThrownBy(() -> SdpDataSourceGuard.check("some-app",
                Map.of("biz", settings(SdpDatabase.BIZ, "sdp_biz"))))
                .isInstanceOf(SdpDataSourceConfigException.class).hasMessageContaining("不在六个应用之内");
        assertThatThrownBy(() -> SdpDataSourceGuard.check("sdp-biz-api",
                Map.of("mysql", settings(SdpDatabase.BIZ, "sdp_biz"))))
                .isInstanceOf(SdpDataSourceConfigException.class).hasMessageContaining("不认识的数据源");
    }

    @Test
    void 什么数据源都没配_不检查应用名() {
        assertThatCode(() -> SdpDataSourceGuard.check("some-app", Map.of())).doesNotThrowAnyException();
    }

    @Test
    void 配置对象转成文字时不带密码() {
        SdpDataSourceSettings settings = settings(SdpDatabase.BIZ, "sdp_biz");
        settings.setPassword("TopSecret_1");
        org.assertj.core.api.Assertions.assertThat(settings.toString()).doesNotContain("TopSecret_1");
    }
}
