package com.sdp.app.downstream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sdp.common.app.SdpApp;
import com.sdp.common.app.SdpDatabase;
import com.sdp.common.auth.ActivePortalStore;
import com.sdp.common.auth.persistence.biz.JdbcActivePortalStore;
import com.sdp.common.context.PortalSide;
import com.sdp.testprobe.downstream.DownstreamProbeController;
import com.sdp.testsupport.audit.InMemoryAuditConfig;
import com.sdp.testsupport.env.SdpTestEnv;
import com.sdp.testsupport.web.AbstractPageAppAccessTest;
import jakarta.servlet.http.Cookie;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.web.servlet.ResultActions;

/**
 * 下游业务服务里的登录、权限、数据范围。业务接口还没有，用几个只给测试用的接口（{@link DownstreamProbeController}）走真的流程。
 * 重点是反向测试：换企业、换角色、换端、改参数、伪造凭据，确认拿不到。
 */
@Import({DownstreamProbeController.class, InMemoryAuditConfig.class})
class DownstreamApiAccessTest extends AbstractPageAppAccessTest {

    private static final String WHOAMI = "/api/downstream/it-probe/whoami";
    private static final String SUMMARY = "/api/downstream/it-probe/summary";
    private static final String MEMBERS = "/api/downstream/it-probe/members";

    private static final long DUAL_ENTERPRISE = 9200021L;
    private static final long DUAL_ADMIN = 9100021L;

    @Autowired
    private ActivePortalStore activePortalStore;

    DownstreamApiAccessTest() {
        super(SdpApp.DOWNSTREAM_API, DownstreamApiApplication.class);
    }

    /**
     * 把双身份的种子账号放到指定的一端，相当于它在业务后台调了切换身份接口。
     * 本应用自己的数据库账号对这张表只有查询权限，所以这里用迁移账号写。
     */
    private static void placeInPortal(long enterpriseId, long userId, PortalSide side) {
        SdpTestEnv env = SdpTestEnv.get();
        DriverManagerDataSource dataSource = new DriverManagerDataSource(env.tidbUrl(SdpDatabase.BIZ),
                env.tidbAdminAccount(), env.tidbPassword(env.tidbAdminAccount()));
        Properties properties = new Properties();
        properties.setProperty("connectTimeout", "5000");
        properties.setProperty("socketTimeout", "60000");
        dataSource.setConnectionProperties(properties);
        new JdbcTemplate(dataSource).update("INSERT INTO " + JdbcActivePortalStore.DEFAULT_TABLE
                + " (enterprise_id, user_id, side, updated_at) VALUES (?, ?, ?, NOW(3))"
                + " ON DUPLICATE KEY UPDATE side = VALUES(side), updated_at = NOW(3)",
                enterpriseId, userId, side.name());
    }

    private static ResultActions expectForbidden(ResultActions result) throws Exception {
        return result.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(1102))
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    // ---------------------------------------------------------------- 企业只从登录态来

    @ParameterizedTest
    @CsvSource({"dn_admin, 9200011", "dn_data, 9200011", "dn_readonly, 9200011", "dual_dn_data, 9200021"})
    void 看到的是自己企业的数据(String account, String enterpriseId) throws Exception {
        mvc.perform(get(SUMMARY).cookie(login(account)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.dataOfEnterprise").value(enterpriseId));
    }

    @Test
    void 参数_请求头_请求体里带别的企业_用户_角色_不起作用() throws Exception {
        Cookie cookie = login("dual_dn_data");

        mvc.perform(get(SUMMARY).cookie(cookie)
                        .param("enterpriseId", "9200011").param("userId", "9100011").param("roles", "DN_ADMIN")
                        .header("X-Enterprise-Id", "9200011").header("X-User-Id", "9100011")
                        .header("X-Roles", "DN_ADMIN").header("X-Side", "DOWNSTREAM"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.dataOfEnterprise").value("9200021"));
        mvc.perform(get(WHOAMI).cookie(cookie).param("enterpriseId", "9200011")
                        .header("X-Enterprise-Id", "9200011").header("X-User-Id", "9100011"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enterpriseId").value("9200021"))
                .andExpect(jsonPath("$.data.userId").value("9100022"))
                .andExpect(jsonPath("$.data.side").value("DOWNSTREAM"))
                .andExpect(jsonPath("$.data.roles.length()").value(1))
                .andExpect(jsonPath("$.data.roles[0]").value("DN_DATA"));
        Cookie admin = login("dn_admin");
        mvc.perform(post(MEMBERS).cookie(admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enterpriseId\":\"9200021\",\"userId\":\"9100021\",\"roles\":[\"OP_SUPER\"]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.changedInEnterprise").value("9200011"));
    }

    @Test
    void 只读成员在请求里说自己是管理员_还是不能操作() throws Exception {
        expectForbidden(mvc.perform(post(MEMBERS).cookie(login("dn_readonly"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"DN_ADMIN\"]}")
                .param("roles", "DN_ADMIN").header("X-Roles", "DN_ADMIN")));
    }

    // ---------------------------------------------------------------- 换角色

    @Test
    void 矩阵里不能看每日上传汇总的角色_看不了() throws Exception {
        expectForbidden(mvc.perform(get(SUMMARY).cookie(login("dn_integrator"))));
        // 只要登录的接口还是能用
        mvc.perform(get(WHOAMI).cookie(login("dn_integrator"))).andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {"dn_data", "dn_integrator", "dn_readonly", "dual_dn_data"})
    void 只有企业管理员能管成员(String account) throws Exception {
        expectForbidden(mvc.perform(post(MEMBERS).cookie(login(account))
                .contentType(MediaType.APPLICATION_JSON).content("{}")));
        mvc.perform(post(MEMBERS).cookie(login("dn_admin")).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk());
    }

    // ---------------------------------------------------------------- 换端

    @ParameterizedTest
    @ValueSource(strings = {"up_admin", "up_readonly", "up2_admin", "op_operator", "op_super", "op_auditor"})
    void 不是下游身份的人_进不了下游的接口(String account) throws Exception {
        Cookie cookie = login(account);
        expectForbidden(mvc.perform(get(SUMMARY).cookie(cookie)));
        expectForbidden(mvc.perform(post(MEMBERS).cookie(cookie).contentType(MediaType.APPLICATION_JSON)
                .content("{}")));
    }

    @Test
    void 没有开通身份的账号_连只要登录的接口也进不来() throws Exception {
        expectForbidden(mvc.perform(get(WHOAMI).cookie(login("no_identity"))));
    }

    // ---------------------------------------------------------------- 双身份

    @Test
    void 双身份的账号在下游时能用_切到上游以后同一个登录凭据立刻被拒绝() throws Exception {
        Cookie cookie = login("dual_admin");
        try {
            placeInPortal(DUAL_ENTERPRISE, DUAL_ADMIN, PortalSide.DOWNSTREAM);
            mvc.perform(get(SUMMARY).cookie(cookie))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.dataOfEnterprise").value("9200021"));
            mvc.perform(get(WHOAMI).cookie(cookie))
                    .andExpect(jsonPath("$.data.side").value("DOWNSTREAM"))
                    .andExpect(jsonPath("$.data.roles.length()").value(1))
                    .andExpect(jsonPath("$.data.roles[0]").value("DN_ADMIN"));

            placeInPortal(DUAL_ENTERPRISE, DUAL_ADMIN, PortalSide.UPSTREAM);
            expectForbidden(mvc.perform(get(SUMMARY).cookie(cookie)));
            expectForbidden(mvc.perform(post(MEMBERS).cookie(cookie).contentType(MediaType.APPLICATION_JSON)
                    .content("{}")));
            // 在请求里说“我现在在下游”没有用，只能去业务后台显式切换
            expectForbidden(mvc.perform(get(SUMMARY).cookie(cookie)
                    .param("portal", "downstream").header("X-Portal", "downstream").header("X-Side", "DOWNSTREAM")));
            mvc.perform(get(WHOAMI).cookie(cookie)).andExpect(jsonPath("$.data.side").value("UPSTREAM"));
            // 同一家企业里只有下游身份的人不受影响
            mvc.perform(get(SUMMARY).cookie(login("dual_dn_data"))).andExpect(status().isOk());
        } finally {
            placeInPortal(DUAL_ENTERPRISE, DUAL_ADMIN, PortalSide.DOWNSTREAM);
        }
    }

    @Test
    void 下游业务服务自己切换不了身份_它的数据库账号对这张表只能查() {
        assertThat(activePortalStore.find(-1L, -1L)).isEmpty();
        assertThatThrownBy(() -> activePortalStore.save(-1L, -1L, PortalSide.UPSTREAM))
                .isInstanceOf(DataAccessException.class).hasStackTraceContaining("command denied");
        assertThat(activePortalStore.find(-1L, -1L)).isEmpty();
    }
}
