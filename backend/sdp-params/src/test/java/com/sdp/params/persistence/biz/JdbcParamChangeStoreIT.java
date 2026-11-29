package com.sdp.params.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.app.SdpApp;
import com.sdp.params.ParamChange;
import com.sdp.params.ParamChangeStatus;
import com.sdp.params.ParamChangeStore;
import com.sdp.params.ParamChangeStoreContract;
import com.sdp.testsupport.env.SdpIntegrationTest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 变更单的存取，连真的 TiDB，用业务后台自己的账号（sdp_biz）。跑的是和内存实现同一套规矩（{@link ParamChangeStoreContract}），
 * 另外核对库里的列：在途键什么时候有、什么时候清掉。临时表照正式的迁移脚本建。
 */
@SdpIntegrationTest
class JdbcParamChangeStoreIT extends ParamChangeStoreContract {

    private static ParamsItDb.Tables tables;
    private static JdbcTemplate admin;
    private static JdbcTemplate bizJdbc;

    @BeforeAll
    static void createTables() {
        tables = ParamsItDb.create("store");
        admin = ParamsItDb.admin();
        bizJdbc = ParamsItDb.as(SdpApp.BIZ_API);
    }

    @AfterAll
    static void dropTables() {
        tables.drop();
    }

    @Override
    protected ParamChangeStore store() {
        admin.execute("TRUNCATE TABLE " + tables.change());
        return tables.changeStore(bizJdbc);
    }

    @Test
    void 在途键只在待复核和待生效时有值_别的状态是空() {
        for (ParamChangeStatus status : ParamChangeStatus.values()) {
            ParamChangeStore store = store();
            ParamChange change = inStatus(store, "disclosure.k", status);
            String key = admin.queryForObject("SELECT in_flight_key FROM " + tables.change() + " WHERE change_id = ?",
                    String.class, change.changeId());
            if (status.inFlight()) {
                assertThat(key).as(status.name()).isEqualTo("PLATFORM_PARAM:disclosure.k");
            } else {
                assertThat(key).as(status.name()).isNull();
            }
        }
    }

    @Test
    void 每次改状态都更新了最后更新时间() {
        ParamChangeStore store = store();
        ParamChange change = inStatus(store, "disclosure.k", ParamChangeStatus.IN_REVIEW);
        assertThat(store.approve(change.changeId(), BOB, T0.plusHours(5), null, T0.plusDays(1))).isTrue();
        assertThat(admin.queryForObject("SELECT updated_at = ? FROM " + tables.change() + " WHERE change_id = ?",
                Boolean.class, T0.plusHours(5), change.changeId())).isTrue();
    }

    @Test
    void 时间精确到毫秒_读回来不差() {
        ParamChangeStore store = store();
        ParamChange change = draft("disclosure.k", ParamChangeStatus.PENDING_EFFECTIVE,
                T0.plusNanos(123_000_000));
        store.insert(change);
        assertThat(store.find(change.changeId()).orElseThrow().effectiveAt()).isEqualTo(T0.plusNanos(123_000_000));
        assertThat(store.activate(change.changeId(), T0.plusNanos(122_000_000), 1)).isFalse();
        assertThat(store.activate(change.changeId(), T0.plusNanos(123_000_000), 1)).isTrue();
    }

    @Test
    void 内容里的中文和很长的规则都存得下() {
        ParamChangeStore store = store();
        String rule = "{\"说明\":\"" + "分档规则".repeat(3000) + "\"}";
        ParamChange change = draft("rule.long", ParamChangeStatus.IN_REVIEW, null).toBuilder().afterValue(rule)
                .beforeValue(null).beforeLabel(null).build();
        store.insert(change);
        ParamChange read = store.find(change.changeId()).orElseThrow();
        assertThat(read.afterValue()).isEqualTo(rule);
        assertThat(read.beforeValue()).isNull();
        assertThat(read.beforeLabel()).isNull();
    }

    @Test
    void 表名只能是字母数字下划线() {
        assertThatThrownBy(() -> new JdbcParamChangeStore(bizJdbc, "t; DROP TABLE x"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new JdbcParamEffectiveStore(bizJdbc, "t x"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
