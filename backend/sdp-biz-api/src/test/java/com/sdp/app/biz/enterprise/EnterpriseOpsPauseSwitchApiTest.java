package com.sdp.app.biz.enterprise;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sdp.app.biz.BizApiApplication;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.enterprise.ops.EnterpriseOpsProperties;
import com.sdp.testsupport.audit.InMemoryAuditConfig;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;

/**
 * 应用照默认配置起来时（没有配 sdp.enterprise.ops.operator-pause-enabled），运营暂停是关着的：
 * PRD 09 第 6.4 节第 1 条“运营能否直接暂停一家企业”还没定，定之前不启用。恢复和办理退出不受影响。
 *
 * <p>数据是这个测试自己写进正式表的三家企业，企业标识在 L 线专用段的 9562001 到 9562003；用例开头清掉重写，跑完再清。
 */
@SpringBootTest(classes = BizApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import(InMemoryAuditConfig.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class EnterpriseOpsPauseSwitchApiTest {

    private static final String ENTERPRISES = "/api/biz/admin/enterprises/";
    private static final long NORMAL = 9_562_001L;
    private static final long PAUSED_BY_OPERATOR = 9_562_002L;
    private static final long EXIT_DUE = 9_562_003L;

    @LocalServerPort
    private int port;

    @Autowired
    @Qualifier(SdpDataSources.BIZ_JDBC)
    private JdbcTemplate jdbc;

    @Autowired
    private InMemoryAuditLogger audit;

    @Autowired
    private EnterpriseOpsProperties properties;

    private EnterpriseOpsHttpClient client;
    private EnterpriseOpsApiRows rows;

    @BeforeEach
    void resetRows() {
        if (client == null) {
            client = new EnterpriseOpsHttpClient(port);
            rows = new EnterpriseOpsApiRows(jdbc, 9_562_000L, 9_562_999L);
        }
        rows.deleteAll();
        rows.enterprise(NORMAL, "开关测试甲钢贸有限公司", false, true);
        rows.enterprise(PAUSED_BY_OPERATOR, "开关测试乙物资有限公司", false, true);
        rows.enterprise(EXIT_DUE, "开关测试丙建材有限公司", false, true);
        rows.status(NORMAL, "NORMAL", 2, null, null, null);
        rows.status(PAUSED_BY_OPERATOR, "PAUSED", 3, "OPERATOR", null, null);
        rows.status(EXIT_DUE, "EXITING", 3, null, "2026-11-01 10:00:00", "2026-11-08 10:00:00");
        audit.clear();
    }

    @AfterAll
    void deleteRows() {
        if (rows != null) {
            rows.deleteAll();
        }
    }

    @Test
    void 默认配置下开关是关着的() {
        assertThat(properties.isOperatorPauseEnabled()).isFalse();
    }

    @Test
    void 开关关着_运营暂停报3681_状态不变_不留事件_面板上没有暂停这个操作() {
        client.post("op_operator", ENTERPRISES + NORMAL + "/sector-status/pause", Map.of("reason", "连续断传"))
                .denied(409, 3681);
        client.post("op_super", ENTERPRISES + NORMAL + "/sector-status/pause", Map.of("reason", "连续断传"))
                .denied(409, 3681);

        assertThat(rows.statusOf(NORMAL)).isEqualTo("NORMAL/2/-");
        assertThat(rows.eventsOf(NORMAL)).isZero();
        assertThat(audit.of(AuditAction.ENTERPRISE_STATUS_CHANGE).stream()
                .filter(row -> row.outcome() == AuditOutcome.SUCCESS)).isEmpty();
        JsonNode status = client.get("op_operator", ENTERPRISES + NORMAL + "/ops").ok().get("status");
        assertThat(status.get("operatorPauseEnabled").asBoolean()).isFalse();
        assertThat(status.get("availableActions").size()).isZero();
    }

    @Test
    void 开关关着_没有权限的人看到的是没有权限_不是开关没开() {
        client.post("op_auditor", ENTERPRISES + NORMAL + "/sector-status/pause", Map.of("reason", "依据"))
                .denied(403, 1102);
        client.post("dn_admin", ENTERPRISES + NORMAL + "/sector-status/pause", Map.of("reason", "依据"))
                .denied(403, 1102);
        client.post(null, ENTERPRISES + NORMAL + "/sector-status/pause", Map.of("reason", "依据"))
                .denied(401, 1101);
    }

    @Test
    void 开关关着_以前运营暂停的照样能恢复_冷静期满了的照样能办理退出() {
        JsonNode resumed = client.post("op_operator", ENTERPRISES + PAUSED_BY_OPERATOR + "/sector-status/resume",
                Map.of("reason", "企业已恢复报送")).ok();
        assertThat(resumed.get("sectorStatus").asText()).isEqualTo("NORMAL");
        assertThat(resumed.get("availableActions").size()).as("恢复以后也不能再暂停").isZero();
        assertThat(rows.statusOf(PAUSED_BY_OPERATOR)).isEqualTo("NORMAL/4/-");

        JsonNode exited = client.post("op_operator", ENTERPRISES + EXIT_DUE + "/sector-status/complete-exit",
                Map.of("reason", "冷静期已满")).ok();
        assertThat(exited.get("sectorStatus").asText()).isEqualTo("EXITED");
        assertThat(rows.statusOf(EXIT_DUE)).isEqualTo("EXITED/4/-");
    }
}
