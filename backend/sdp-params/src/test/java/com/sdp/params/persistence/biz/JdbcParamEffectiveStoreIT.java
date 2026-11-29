package com.sdp.params.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.app.SdpApp;
import com.sdp.common.params.EffectiveContent;
import com.sdp.params.EffectiveStores;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.time.LocalDateTime;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** “此刻生效的内容”的存取，连真的 TiDB，用业务后台自己的账号。 */
@SdpIntegrationTest
class JdbcParamEffectiveStoreIT {

    private static final LocalDateTime T0 = LocalDateTime.of(2026, 11, 23, 10, 0, 0, 5_000_000);

    private static ParamsItDb.Tables tables;
    private static JdbcTemplate admin;
    private static EffectiveStores stores;

    @BeforeAll
    static void createTables() {
        tables = ParamsItDb.create("eff");
        admin = ParamsItDb.admin();
        stores = tables.effectiveStores(ParamsItDb.as(SdpApp.BIZ_API));
    }

    @AfterAll
    static void dropTables() {
        tables.drop();
    }

    @BeforeEach
    void clean() {
        tables.truncate();
    }

    @Test
    void 没有生效过的对象查不到() {
        assertThat(stores.platform().find("PLATFORM_PARAM", "disclosure.k")).isEmpty();
        assertThat(stores.platform().findAll("PLATFORM_PARAM")).isEmpty();
    }

    @Test
    void 写进去读得回来_再写是盖掉同一行不是加一行() {
        stores.platform().put(new EffectiveContent("PLATFORM_PARAM", "disclosure.k", 1, "6", T0, 101L), T0);
        assertThat(stores.platform().find("PLATFORM_PARAM", "disclosure.k"))
                .contains(new EffectiveContent("PLATFORM_PARAM", "disclosure.k", 1, "6", T0, 101L));

        stores.platform().put(new EffectiveContent("PLATFORM_PARAM", "disclosure.k", 2, "7", T0.plusDays(1), 102L),
                T0.plusDays(1));
        assertThat(stores.platform().find("PLATFORM_PARAM", "disclosure.k"))
                .contains(new EffectiveContent("PLATFORM_PARAM", "disclosure.k", 2, "7", T0.plusDays(1), 102L));
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM " + tables.effective(), Long.class)).isEqualTo(1L);
        assertThat(admin.queryForObject("SELECT updated_at = ? FROM " + tables.effective(), Boolean.class,
                T0.plusDays(1))).isTrue();
    }

    @Test
    void 一个类型下的全部对象_别的类型不在里面() {
        stores.platform().put(new EffectiveContent("PLATFORM_PARAM", "disclosure.nMin", 1, "25", T0, 1L), T0);
        stores.platform().put(new EffectiveContent("PLATFORM_PARAM", "disclosure.k", 3, "6", T0, 2L), T0);
        stores.platform().put(new EffectiveContent("PLATFORM_PARAM_X", "disclosure.k", 1, "9", T0, 3L), T0);
        stores.platform().put(new EffectiveContent("PLATFORM", "disclosure.k", 1, "9", T0, 4L), T0);

        assertThat(stores.platform().findAll("PLATFORM_PARAM")).extracting(EffectiveContent::objectKey)
                .containsExactly("disclosure.k", "disclosure.nMin");
    }

    @Test
    void 平台参数和规则型变更在两张表里_互不相见() {
        stores.platform().put(new EffectiveContent("PLATFORM_PARAM", "disclosure.k", 1, "6", T0, 1L), T0);
        stores.rules().put(new EffectiveContent("REWARD_RULE", "default", 1, "{\"档\":[1,2]}", T0, 2L), T0);

        assertThat(stores.of("PLATFORM_PARAM")).isSameAs(stores.platform());
        assertThat(stores.of("REWARD_RULE")).isSameAs(stores.rules());
        assertThat(stores.rules().find("PLATFORM_PARAM", "disclosure.k")).isEmpty();
        assertThat(stores.platform().find("REWARD_RULE", "default")).isEmpty();
        assertThat(stores.rules().find("REWARD_RULE", "default").orElseThrow().value()).isEqualTo("{\"档\":[1,2]}");
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM " + tables.rule(), Long.class)).isEqualTo(1L);
    }
}
