package com.sdp.app.downstream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sdp.common.app.SdpDatabase;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnv;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import jakarta.servlet.http.Cookie;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 下游业务服务真的起起来（真实的启动类、真实的配置、它自己的数据库账号、真的审计库）：
 * 替身登录、再访问一个不是这一端的接口被拒绝，到审计库的正式表 audit_log 里看这两行真的写进去了。
 * 要证明的是这个应用自己的账号写得进审计库——写不进去的话，这个应用里谁也登录不了。
 *
 * <p>审计表只能追加，写了就删不掉。这个测试每跑一次留下 2 行，认得出来：
 * request_id 以 {@value #REQUEST_ID_MARK} 开头，enterprise_id 是 {@value #ENTERPRISE}、
 * actor_name 是 dn_readonly（替身的种子企业和种子账号，都是虚构的），app_name 是 sdp-downstream-api。
 * 别的要登录的测试用的是放在内存里的审计（InMemoryAuditConfig），不往正式表里写。
 *
 * <p>这个应用自己的账号对审计库只能写、不能读，所以回头查的时候用迁移账号。
 */
@SpringBootTest(classes = DownstreamApiApplication.class)
@AutoConfigureMockMvc
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
class DownstreamApiLoginAuditIT {

    static final String REQUEST_ID_MARK = "req-a05e2e";
    static final long ENTERPRISE = 9_200_011L;
    private static final long USER = 9_100_014L;
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final String REQUEST_ID_HEADER = "X-Request-Id";
    private static final String LOGIN_COOKIE = "SDP_STUB_LOGIN";

    @Autowired
    private MockMvc mvc;

    private static String markedRequestId() {
        byte[] random = new byte[5];
        new SecureRandom().nextBytes(random);
        return REQUEST_ID_MARK + HexFormat.of().formatHex(random);
    }

    private static List<Map<String, Object>> auditRowsOf(String requestId) {
        SdpTestEnv env = SdpTestEnv.get();
        DriverManagerDataSource dataSource = new DriverManagerDataSource(env.tidbUrl(SdpDatabase.AUDIT),
                env.tidbAdminAccount(), env.tidbPassword(env.tidbAdminAccount()));
        Properties properties = new Properties();
        properties.setProperty("connectTimeout", "5000");
        properties.setProperty("socketTimeout", "60000");
        dataSource.setConnectionProperties(properties);
        LocalDate today = LocalDate.now(ZONE);
        return new JdbcTemplate(dataSource).queryForList("SELECT outcome, category, action, actor_type, actor_side,"
                + " actor_user_id, actor_name, actor_roles, target_enterprise_id, object_type, object_id, summary,"
                + " reason, error_code, request_id, client_ip, app_name FROM audit_log"
                + " WHERE enterprise_id = ? AND audit_date >= ? AND audit_date < ? AND request_id = ?"
                + " ORDER BY audit_date, audit_id LIMIT 20",
                ENTERPRISE, today.minusDays(1), today.plusDays(2), requestId);
    }

    private static void assertWho(Map<String, Object> row, String requestId) {
        assertThat(row.get("category")).isEqualTo("LOGIN");
        assertThat(row.get("actor_type")).isEqualTo("USER");
        assertThat(row.get("actor_side")).isEqualTo("DOWNSTREAM");
        assertThat(((Number) row.get("actor_user_id")).longValue()).isEqualTo(USER);
        assertThat(row.get("actor_name")).isEqualTo("dn_readonly");
        assertThat(row.get("actor_roles")).isEqualTo("DN_READONLY");
        assertThat(((Number) row.get("target_enterprise_id")).longValue()).isEqualTo(ENTERPRISE);
        assertThat(row.get("request_id")).isEqualTo(requestId);
        assertThat(row.get("app_name")).isEqualTo("sdp-downstream-api");
        assertThat(row.get("client_ip")).isEqualTo("127.0.0.1");
    }

    @Test
    void 登录和访问被拒绝_用这个应用自己的账号写进了审计库() throws Exception {
        String loginRequest = markedRequestId();
        String deniedRequest = markedRequestId();

        MvcResult login = mvc.perform(post("/stub/identity/login").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("account", "dn_readonly").header(REQUEST_ID_HEADER, loginRequest))
                .andExpect(status().isSeeOther()).andReturn();
        String setCookie = login.getResponse().getHeader("Set-Cookie");
        String cookie = setCookie.substring(LOGIN_COOKIE.length() + 1, setCookie.indexOf(';'));
        mvc.perform(get("/stub/identity/probe/upstream").cookie(new Cookie(LOGIN_COOKIE, cookie))
                        .header(REQUEST_ID_HEADER, deniedRequest))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(1102));

        List<Map<String, Object>> loginRows = auditRowsOf(loginRequest);
        assertThat(loginRows).hasSize(1);
        assertWho(loginRows.get(0), loginRequest);
        assertThat(loginRows.get(0).get("action")).isEqualTo("LOGIN");
        assertThat(loginRows.get(0).get("outcome")).isEqualTo("SUCCESS");
        assertThat(loginRows.get(0).get("object_type")).isEqualTo("ACCOUNT");
        assertThat(loginRows.get(0).get("object_id")).isEqualTo("dn_readonly");
        assertThat(loginRows.get(0).get("error_code")).isNull();

        List<Map<String, Object>> deniedRows = auditRowsOf(deniedRequest);
        assertThat(deniedRows).hasSize(1);
        assertWho(deniedRows.get(0), deniedRequest);
        assertThat(deniedRows.get(0).get("action")).isEqualTo("ACCESS_DENIED");
        assertThat(deniedRows.get(0).get("outcome")).isEqualTo("FAILURE");
        assertThat(((Number) deniedRows.get(0).get("error_code")).intValue()).isEqualTo(1102);
        assertThat(deniedRows.get(0).get("object_type")).isEqualTo("API");
        assertThat(deniedRows.get(0).get("object_id")).isEqualTo("GET /stub/identity/probe/upstream");

        assertThat(loginRows.toString() + deniedRows).doesNotContain(cookie).doesNotContain(LOGIN_COOKIE);
    }
}
