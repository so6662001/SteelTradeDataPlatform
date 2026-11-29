package com.sdp.common.auth.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.app.SdpApp;
import com.sdp.common.app.SdpDatabase;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.it.ItDb;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 正式的 identity_active_portal 表上，各个应用的数据库账号实际能做什么：
 * 业务后台能读能写；上游查询服务、下游业务服务只能读；别的应用都写不了。
 *
 * <p>用的是企业标识和用户标识都是 -1 的一行，真的账号不会有这样的标识；测试完删掉。
 */
@SdpIntegrationTest
class IdentityActivePortalGrantsIT {

    private static final String TABLE = JdbcActivePortalStore.DEFAULT_TABLE;
    private static final String SELECT = "SELECT side FROM " + TABLE + " WHERE enterprise_id = -1 AND user_id = -1";
    private static final String INSERT = "INSERT INTO " + TABLE
            + " (enterprise_id, user_id, side, updated_at) VALUES (-1, -1, 'UPSTREAM', NOW(3))";
    private static final String UPDATE = "UPDATE " + TABLE
            + " SET side = 'DOWNSTREAM' WHERE enterprise_id = -1 AND user_id = -1";
    private static final String DELETE = "DELETE FROM " + TABLE + " WHERE enterprise_id = -1 AND user_id = -1";

    @AfterEach
    void cleanUp() {
        ItDb.admin(SdpDatabase.BIZ).update(DELETE);
    }

    private static void assertDenied(JdbcTemplate jdbc, String sql) {
        assertThatThrownBy(() -> jdbc.execute(sql)).as(sql).isInstanceOf(DataAccessException.class)
                .hasStackTraceContaining("command denied");
    }

    @Test
    void 业务后台的账号能读能写() {
        JdbcTemplate biz = ItDb.as(SdpApp.BIZ_API.transactionalAccount(), SdpDatabase.BIZ);

        assertThat(biz.update(INSERT)).isEqualTo(1);
        assertThat(biz.queryForList(SELECT, String.class)).containsExactly("UPSTREAM");
        assertThat(biz.update(UPDATE)).isEqualTo(1);
        assertThat(biz.queryForList(SELECT, String.class)).containsExactly("DOWNSTREAM");
    }

    @ParameterizedTest
    @EnumSource(value = SdpApp.class, names = {"UPSTREAM_API", "DOWNSTREAM_API"})
    void 上游查询服务和下游业务服务的账号只能读_不能写(SdpApp app) {
        ItDb.admin(SdpDatabase.BIZ).update(INSERT);
        JdbcTemplate jdbc = ItDb.as(app.transactionalAccount(), SdpDatabase.BIZ);

        assertThat(jdbc.queryForList(SELECT, String.class)).containsExactly("UPSTREAM");
        assertDenied(jdbc, UPDATE);
        assertDenied(jdbc, DELETE);
        assertDenied(jdbc, INSERT.replace("(-1, -1,", "(-2, -2,"));
        assertThat(ItDb.admin(SdpDatabase.BIZ).queryForList(SELECT, String.class)).containsExactly("UPSTREAM");
    }

    @ParameterizedTest
    @EnumSource(value = SdpApp.class, names = {"GATEWAY", "PROCESSOR"})
    void 开放网关和数据处理的账号碰不到这张表(SdpApp app) {
        JdbcTemplate jdbc = ItDb.as(app.transactionalAccount(), SdpDatabase.BIZ);

        assertDenied(jdbc, SELECT);
        assertDenied(jdbc, INSERT);
        assertDenied(jdbc, UPDATE);
        assertDenied(jdbc, DELETE);
    }

    /** 聚合账号对业务库本来就有库级的只读权限（02-accounts.sql），这张表它读得到，但写不了。 */
    @Test
    void 聚合的账号写不了这张表() {
        JdbcTemplate jdbc = ItDb.as(SdpApp.AGGREGATOR.transactionalAccount(), SdpDatabase.BIZ);

        assertThat(jdbc.queryForList(SELECT, String.class)).isEmpty();
        assertDenied(jdbc, INSERT);
        assertDenied(jdbc, UPDATE);
        assertDenied(jdbc, DELETE);
    }
}
