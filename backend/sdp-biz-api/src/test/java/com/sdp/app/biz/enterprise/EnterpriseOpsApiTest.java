package com.sdp.app.biz.enterprise;

import static com.sdp.app.biz.enterprise.EnterpriseOpsHttpClient.fieldNames;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sdp.app.biz.BizApiApplication;
import com.sdp.app.biz.enterprise.EnterpriseOpsHttpClient.Reply;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.testsupport.audit.InMemoryAuditConfig;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.audit.InMemoryAuditLogger.Row;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;

/**
 * 运营侧的十一个接口（状态管理、限流配额、关联企业），在真的应用上走真的 HTTP：真的启动类和 application.yml、替身登录、
 * 业务库里正式的表。审计是放在内存里的替身。运营暂停的开关在这个测试里打开（默认是关着的，关着的样子在
 * EnterpriseOpsPauseSwitchApiTest 里看）。
 *
 * <p>数据是这个测试自己写进正式表的十家企业，企业标识在 L 线专用段的 9561001 到 9561010，名称都以“运营测试”开头。
 * 每个用例开头把这一段清掉重写，全部跑完再清一遍，不动别的行，也不依赖种子数据。
 */
@SpringBootTest(classes = BizApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "sdp.enterprise.ops.operator-pause-enabled=true")
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import(InMemoryAuditConfig.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class EnterpriseOpsApiTest {

    private static final String ENTERPRISES = "/api/biz/admin/enterprises/";
    private static final String BUYERS = "/api/biz/admin/buyers/";
    private static final String AFFILIATIONS = "/api/biz/admin/affiliations/";

    /** 平台运营（用户标识 9100031）和超级管理员（9100036）：只有这两个角色进得来。 */
    private static final String OPERATOR = "op_operator";
    private static final long OPERATOR_USER = 9_100_031L;
    private static final String SUPER = "op_super";

    /** 下游，正常。 */
    private static final long NORMAL = 9_561_001L;
    /** 下游，运营暂停的。 */
    private static final long PAUSED_BY_OPERATOR = 9_561_002L;
    /** 下游，企业自己暂停的。 */
    private static final long PAUSED_BY_SELF = 9_561_003L;
    /** 下游，退出冷静期，冷静期已经结束。 */
    private static final long EXIT_DUE = 9_561_004L;
    /** 下游，退出冷静期，冷静期还没结束。 */
    private static final long EXIT_COOLING = 9_561_005L;
    /** 下游，入驻中。 */
    private static final long ONBOARDING = 9_561_006L;
    /** 只有上游身份，是购买主体 MILL 的本部（购买主体的标识和它一样）。 */
    private static final long MILL = 9_561_007L;
    /** 下游，正常，用来登记关联关系。 */
    private static final long TRADER = 9_561_008L;
    /** 下游，正常，用来调配额。 */
    private static final long QUOTA = 9_561_009L;
    /** 下游，运营暂停的，有五条状态变更记录。 */
    private static final long HISTORY = 9_561_010L;
    /** 这一段里没有这家企业。 */
    private static final long NOBODY = 9_561_999L;

    private static final String MILL_NAME = "运营测试庚钢铁集团有限公司";
    private static final String TRADER_NAME = "运营测试辛物资贸易有限公司";

    /** 不该进来的账号：别的平台角色、上游、下游、两种身份都有的、没有身份的。 */
    private static final String REFUSED = "op_master,op_quality,op_finance,op_auditor,up_admin,up_analyst,dn_admin,"
            + "dn_readonly,dual_admin,no_identity";

    @LocalServerPort
    private int port;

    @Autowired
    @Qualifier(SdpDataSources.BIZ_JDBC)
    private JdbcTemplate jdbc;

    @Autowired
    private InMemoryAuditLogger audit;

    private EnterpriseOpsHttpClient client;
    private EnterpriseOpsApiRows rows;

    // ---------------------------------------------------------------- 数据

    @BeforeEach
    void resetRows() {
        if (client == null) {
            client = new EnterpriseOpsHttpClient(port);
            rows = new EnterpriseOpsApiRows(jdbc, 9_561_000L, 9_561_999L);
        }
        rows.deleteAll();
        rows.enterprise(NORMAL, "运营测试甲钢贸有限公司", false, true);
        rows.enterprise(PAUSED_BY_OPERATOR, "运营测试乙物资有限公司", false, true);
        rows.enterprise(PAUSED_BY_SELF, "运营测试丙贸易有限公司", false, true);
        rows.enterprise(EXIT_DUE, "运营测试丁建材有限公司", false, true);
        rows.enterprise(EXIT_COOLING, "运营测试戊实业有限公司", false, true);
        rows.enterprise(ONBOARDING, "运营测试己金属有限公司", false, true);
        rows.enterprise(MILL, MILL_NAME, true, false);
        rows.enterprise(TRADER, TRADER_NAME, false, true);
        rows.enterprise(QUOTA, "运营测试壬钢材有限公司", false, true);
        rows.enterprise(HISTORY, "运营测试癸板材有限公司", false, true);

        rows.status(NORMAL, "NORMAL", 2, null, null, null);
        rows.status(PAUSED_BY_OPERATOR, "PAUSED", 3, "OPERATOR", null, null);
        rows.status(PAUSED_BY_SELF, "PAUSED", 3, "ENTERPRISE", null, null);
        rows.status(EXIT_DUE, "EXITING", 3, null, "2026-11-01 10:00:00", "2026-11-08 10:00:00");
        rows.status(EXIT_COOLING, "EXITING", 3, null, "2026-11-20 10:00:00", "2099-01-01 00:00:00");
        rows.status(ONBOARDING, "ONBOARDING", 1, null, null, null);
        rows.status(TRADER, "NORMAL", 2, null, null, null);
        rows.status(QUOTA, "NORMAL", 2, null, null, null);
        rows.status(HISTORY, "PAUSED", 5, "OPERATOR", null, null);

        rows.event(HISTORY, 1, "ADMIT", null, "ONBOARDING", "OPERATOR", OPERATOR_USER, null);
        rows.event(HISTORY, 2, "FIRST_VALID_REPORT", "ONBOARDING", "NORMAL", "SYSTEM", null, null);
        rows.event(HISTORY, 3, "PAUSE", "NORMAL", "PAUSED", "ENTERPRISE", 95_610_101L, null);
        rows.event(HISTORY, 4, "RESUME", "PAUSED", "NORMAL", "ENTERPRISE", 95_610_101L, null);
        rows.event(HISTORY, 5, "PAUSE", "NORMAL", "PAUSED", "OPERATOR", OPERATOR_USER, "连续七天没有报送");

        rows.buyer(MILL, MILL_NAME);
        audit.clear();
    }

    @AfterAll
    void deleteRows() {
        if (rows != null) {
            rows.deleteAll();
        }
    }

    private static Map<String, Object> body(Object... pairs) {
        Map<String, Object> body = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            body.put((String) pairs[i], pairs[i + 1]);
        }
        return body;
    }

    private static Map<String, Object> reason(String reason) {
        return body("reason", reason);
    }

    private static List<String> texts(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(node -> values.add(node.asText()));
        return values;
    }

    private Row lastSuccess(AuditAction action) {
        List<Row> found = audit.of(action).stream().filter(row -> row.outcome() == AuditOutcome.SUCCESS).toList();
        assertThat(found).as("%s 成功的留痕", action).isNotEmpty();
        return found.get(found.size() - 1);
    }

    /** 十一个接口各调一次，都指着正常的那家企业；调用本身成不成不要紧，只看进不进得来。 */
    private List<Reply> callAll(String account) {
        return List.of(
                client.get(account, ENTERPRISES + NORMAL + "/ops"),
                client.get(account, ENTERPRISES + NORMAL + "/status-changes"),
                client.post(account, ENTERPRISES + NORMAL + "/sector-status/pause", reason("依据")),
                client.post(account, ENTERPRISES + PAUSED_BY_OPERATOR + "/sector-status/resume", reason("依据")),
                client.post(account, ENTERPRISES + EXIT_DUE + "/sector-status/complete-exit", reason("依据")),
                client.put(account, ENTERPRISES + QUOTA + "/ingest-quota",
                        body("ratePerMinute", 2400, "batchMaxRows", 2000, "reason", "依据")),
                client.post(account, ENTERPRISES + TRADER + "/affiliation",
                        body("groupEnterpriseName", MILL_NAME, "basis", "EQUITY")),
                client.post(account, BUYERS + MILL + "/affiliates", body("enterpriseName", TRADER_NAME, "creditCode",
                        EnterpriseOpsApiRows.creditCode(TRADER), "relation", "AFFILIATED_TRADER", "basis", "EQUITY")),
                client.post(account, AFFILIATIONS + "1/confirm", "{}"),
                client.post(account, AFFILIATIONS + "1/reject", reason("依据")),
                client.post(account, AFFILIATIONS + "1/remove", reason("依据")));
    }

    private void assertNothingChanged() {
        assertThat(rows.statusOf(NORMAL)).isEqualTo("NORMAL/2/-");
        assertThat(rows.statusOf(PAUSED_BY_OPERATOR)).isEqualTo("PAUSED/3/OPERATOR");
        assertThat(rows.statusOf(EXIT_DUE)).isEqualTo("EXITING/3/-");
        assertThat(rows.eventsOf(NORMAL) + rows.eventsOf(PAUSED_BY_OPERATOR) + rows.eventsOf(EXIT_DUE)).isZero();
        assertThat(rows.quotaRowsOf(QUOTA)).isZero();
        assertThat(rows.openAffiliationsOf(TRADER)).isZero();
    }

    // ---------------------------------------------------------------- 权限：正反两面

    @Test
    void 没有登录_十一个接口都是1101_什么都没改() {
        for (Reply reply : callAll(null)) {
            reply.denied(401, 1101);
            assertThat(reply.raw()).doesNotContain("运营测试");
        }
        assertNothingChanged();
    }

    @ParameterizedTest
    @ValueSource(strings = {"op_master", "op_quality", "op_finance", "op_auditor", "up_admin", "up_analyst",
            "dn_admin", "dn_readonly", "dual_admin", "no_identity"})
    void 没有企业管理权限的人_十一个接口都是1102_什么都没改_不留操作的留痕(String account) {
        assertThat(REFUSED.split(",")).contains(account);
        for (Reply reply : callAll(account)) {
            reply.denied(403, 1102);
            assertThat(reply.raw()).doesNotContain("运营测试");
        }
        assertNothingChanged();
        for (AuditAction action : List.of(AuditAction.ENTERPRISE_STATUS_CHANGE, AuditAction.INGEST_QUOTA_CHANGE,
                AuditAction.BUYER_GROUPING_CHANGE, AuditAction.DATA_QUERY)) {
            assertThat(audit.of(action)).as(action.name()).isEmpty();
        }
    }

    @Test
    void 请求里自己带的操作人_企业标识_角色不起作用_留痕上的操作人取自登录态() {
        Map<String, Object> forged = body("reason", "连续三天没有报送", "operatorId", "9100036", "userId", "9100036",
                "enterpriseId", Long.toString(PAUSED_BY_SELF), "role", "OP_SUPER");

        client.post(OPERATOR, ENTERPRISES + NORMAL + "/sector-status/pause", forged).ok();

        assertThat(rows.statusOf(NORMAL)).isEqualTo("PAUSED/3/OPERATOR");
        assertThat(rows.statusOf(PAUSED_BY_SELF)).as("请求体里带的企业标识不算数").isEqualTo("PAUSED/3/ENTERPRISE");
        assertThat(lastSuccess(AuditAction.ENTERPRISE_STATUS_CHANGE).actor().userId()).isEqualTo(OPERATOR_USER);
        assertThat(jdbc.queryForObject("SELECT actor_user_id FROM enterprise_status_event WHERE enterprise_id = ? "
                + "AND status_version = 3", Long.class, NORMAL)).isEqualTo(OPERATOR_USER);
    }

    // ---------------------------------------------------------------- 操作面板

    @Test
    void 面板_字段和契约一样_状态_能做的操作_配额_关联关系() {
        JsonNode panel = client.get(OPERATOR, ENTERPRISES + NORMAL + "/ops").ok();

        assertThat(fieldNames(panel)).containsExactly("enterpriseId", "name", "status", "quota");
        assertThat(panel.get("enterpriseId").isTextual()).as("标识是字符串").isTrue();
        assertThat(panel.get("enterpriseId").asText()).isEqualTo(Long.toString(NORMAL));
        assertThat(panel.get("name").asText()).isEqualTo("运营测试甲钢贸有限公司");

        JsonNode status = panel.get("status");
        assertThat(fieldNames(status)).containsExactly("sectorStatus", "statusVersion", "statusChangedAt",
                "availableActions", "operatorPauseEnabled");
        assertThat(status.get("sectorStatus").asText()).isEqualTo("NORMAL");
        assertThat(status.get("statusVersion").asInt()).isEqualTo(2);
        assertThat(status.get("statusChangedAt").asText()).isEqualTo("2026-11-20T10:00:00+08:00");
        assertThat(texts(status.get("availableActions"))).containsExactly("PAUSE");
        assertThat(status.get("operatorPauseEnabled").asBoolean()).isTrue();

        JsonNode quota = panel.get("quota");
        assertThat(fieldNames(quota)).containsExactly("ratePerMinute", "batchMaxRows", "rateCustomized",
                "batchCustomized", "defaultRatePerMinute", "defaultBatchMaxRows", "minRatePerMinute",
                "maxRatePerMinute", "minBatchMaxRows", "maxBatchMaxRows", "quotaVersion");
        assertThat(quota.get("ratePerMinute").asInt()).isEqualTo(quota.get("defaultRatePerMinute").asInt());
        assertThat(quota.get("batchMaxRows").asInt()).isEqualTo(quota.get("defaultBatchMaxRows").asInt());
        assertThat(quota.get("rateCustomized").asBoolean()).isFalse();
        assertThat(quota.get("quotaVersion").asInt()).isZero();
        assertThat(quota.get("minRatePerMinute").asInt()).isEqualTo(60);
        assertThat(quota.get("maxRatePerMinute").asInt()).isEqualTo(6000);
        assertThat(quota.get("minBatchMaxRows").asInt()).isEqualTo(500);
        assertThat(quota.get("maxBatchMaxRows").asInt()).isEqualTo(5000);

        Row query = audit.of(AuditAction.DATA_QUERY).get(audit.of(AuditAction.DATA_QUERY).size() - 1);
        assertThat(query.event().targetEnterpriseId()).as("查看也留痕，填被查看的企业").isEqualTo(NORMAL);
        assertThat(query.actor().userId()).isEqualTo(OPERATOR_USER);
    }

    @Test
    void 面板_每种状态能做的操作() {
        assertThat(actionsOf(NORMAL)).containsExactly("PAUSE");
        assertThat(actionsOf(PAUSED_BY_OPERATOR)).containsExactly("RESUME");
        assertThat(actionsOf(PAUSED_BY_SELF)).as("企业自己暂停的，运营不能恢复").isEmpty();
        assertThat(actionsOf(EXIT_DUE)).containsExactly("COMPLETE_EXIT");
        assertThat(actionsOf(EXIT_COOLING)).as("冷静期没结束，不能办理退出").isEmpty();
        assertThat(actionsOf(ONBOARDING)).isEmpty();

        JsonNode exiting = client.get(SUPER, ENTERPRISES + EXIT_COOLING + "/ops").ok().get("status");
        assertThat(exiting.get("exitRequestedAt").asText()).isEqualTo("2026-11-20T10:00:00+08:00");
        assertThat(exiting.get("coolingOffEndsAt").asText()).isEqualTo("2099-01-01T00:00:00+08:00");
        assertThat(client.get(OPERATOR, ENTERPRISES + PAUSED_BY_SELF + "/ops").ok().get("status").get("pausedBy")
                .asText()).isEqualTo("ENTERPRISE");
    }

    private List<String> actionsOf(long enterpriseId) {
        return texts(client.get(OPERATOR, ENTERPRISES + enterpriseId + "/ops").ok().get("status")
                .get("availableActions"));
    }

    @Test
    void 面板和状态变更记录_不是下游企业_没有这家企业_标识不是正整数() {
        for (String suffix : List.of("/ops", "/status-changes")) {
            client.get(OPERATOR, ENTERPRISES + MILL + suffix).denied(404, 3660);
            client.get(OPERATOR, ENTERPRISES + NOBODY + suffix).denied(404, 3660);
            for (String id : List.of("abc", "0", "-5", "1.5", "99999999999999999999")) {
                client.get(OPERATOR, ENTERPRISES + id + suffix).denied(400, 2003);
            }
        }
    }

    // ---------------------------------------------------------------- 状态管理

    @Test
    void 暂停_状态变成已暂停_网关不再收这家的数据_依据和操作人留在状态变更记录和审计里() {
        JsonNode status = client.post(OPERATOR, ENTERPRISES + NORMAL + "/sector-status/pause",
                reason("连续三天没有报送，电话确认暂停")).ok();

        assertThat(fieldNames(status)).containsExactly("sectorStatus", "statusVersion", "statusChangedAt", "pausedBy",
                "availableActions", "operatorPauseEnabled");
        assertThat(status.get("sectorStatus").asText()).isEqualTo("PAUSED");
        assertThat(status.get("statusVersion").asInt()).isEqualTo(3);
        assertThat(status.get("pausedBy").asText()).isEqualTo("OPERATOR");
        assertThat(texts(status.get("availableActions"))).containsExactly("RESUME");
        assertThat(rows.statusOf(NORMAL)).isEqualTo("PAUSED/3/OPERATOR");

        // 企业自己的状态变更记录里看得出是运营操作的、依据是什么
        JsonNode changes = client.get(OPERATOR, ENTERPRISES + NORMAL + "/status-changes").ok();
        assertThat(fieldNames(changes)).containsExactly("items");
        JsonNode change = changes.get("items").get(0);
        assertThat(fieldNames(change)).containsExactly("statusVersion", "transition", "fromStatus", "toStatus",
                "actor", "actorUserId", "reason", "occurredAt");
        assertThat(change.get("transition").asText()).isEqualTo("PAUSE");
        assertThat(change.get("fromStatus").asText()).isEqualTo("NORMAL");
        assertThat(change.get("toStatus").asText()).isEqualTo("PAUSED");
        assertThat(change.get("actor").asText()).isEqualTo("OPERATOR");
        assertThat(change.get("actorUserId").isTextual()).isTrue();
        assertThat(change.get("actorUserId").asText()).isEqualTo(Long.toString(OPERATOR_USER));
        assertThat(change.get("reason").asText()).isEqualTo("连续三天没有报送，电话确认暂停");

        // 审计：填被操作企业
        Row row = lastSuccess(AuditAction.ENTERPRISE_STATUS_CHANGE);
        assertThat(row.event().targetEnterpriseId()).isEqualTo(NORMAL);
        assertThat(row.event().reason()).isEqualTo("连续三天没有报送，电话确认暂停");
        assertThat(row.actor().userId()).isEqualTo(OPERATOR_USER);
    }

    @Test
    void 暂停_没带依据是2002_依据是空白是3665_状态不变() {
        client.post(OPERATOR, ENTERPRISES + NORMAL + "/sector-status/pause", "{}").denied(400, 2002);
        client.post(OPERATOR, ENTERPRISES + NORMAL + "/sector-status/pause", "{\"reason\":null}").denied(400, 2002);
        client.post(OPERATOR, ENTERPRISES + NORMAL + "/sector-status/pause", reason("")).denied(400, 3665);
        client.post(OPERATOR, ENTERPRISES + NORMAL + "/sector-status/pause", reason("   ")).denied(400, 3665);
        client.post(OPERATOR, ENTERPRISES + NORMAL + "/sector-status/pause", reason("字".repeat(501)))
                .denied(400, 2003);

        assertThat(rows.statusOf(NORMAL)).isEqualTo("NORMAL/2/-");
        assertThat(rows.eventsOf(NORMAL)).isZero();
    }

    @Test
    void 暂停_不是正常的企业不能暂停_不是下游企业和没有的企业报找不到() {
        for (long id : List.of(PAUSED_BY_OPERATOR, PAUSED_BY_SELF, EXIT_DUE, ONBOARDING)) {
            client.post(OPERATOR, ENTERPRISES + id + "/sector-status/pause", reason("依据")).denied(409, 3662);
        }
        client.post(OPERATOR, ENTERPRISES + "abc/sector-status/pause", reason("依据")).denied(400, 2003);
        client.post(OPERATOR, ENTERPRISES + NOBODY + "/sector-status/pause", reason("依据")).denied(404, 3660);
        client.post(OPERATOR, ENTERPRISES + MILL + "/sector-status/pause", reason("依据")).denied(409, 3661);
        assertThat(rows.eventsOf(MILL)).isZero();

        assertThat(rows.statusOf(PAUSED_BY_SELF)).isEqualTo("PAUSED/3/ENTERPRISE");
        assertThat(rows.statusOf(ONBOARDING)).isEqualTo("ONBOARDING/1/-");
    }

    @Test
    void 恢复_运营暂停的恢复为正常_企业自己暂停的运营不能恢复() {
        JsonNode status = client.post(SUPER, ENTERPRISES + PAUSED_BY_OPERATOR + "/sector-status/resume",
                reason("企业已恢复报送")).ok();

        assertThat(status.get("sectorStatus").asText()).isEqualTo("NORMAL");
        assertThat(status.get("statusVersion").asInt()).isEqualTo(4);
        assertThat(status.has("pausedBy")).isFalse();
        assertThat(texts(status.get("availableActions"))).containsExactly("PAUSE");
        assertThat(rows.statusOf(PAUSED_BY_OPERATOR)).isEqualTo("NORMAL/4/-");
        Row row = lastSuccess(AuditAction.ENTERPRISE_STATUS_CHANGE);
        assertThat(row.event().targetEnterpriseId()).isEqualTo(PAUSED_BY_OPERATOR);
        assertThat(row.event().reason()).isEqualTo("企业已恢复报送");
        assertThat(row.actor().userId()).isEqualTo(9_100_036L);

        client.post(OPERATOR, ENTERPRISES + PAUSED_BY_SELF + "/sector-status/resume", reason("企业来电"))
                .denied(409, 3666);
        client.post(OPERATOR, ENTERPRISES + NORMAL + "/sector-status/resume", reason("依据")).denied(409, 3662);
        client.post(OPERATOR, ENTERPRISES + HISTORY + "/sector-status/resume", reason(" ")).denied(400, 3665);
        client.post(OPERATOR, ENTERPRISES + HISTORY + "/sector-status/resume", "{}").denied(400, 2002);
        assertThat(rows.statusOf(PAUSED_BY_SELF)).isEqualTo("PAUSED/3/ENTERPRISE");
        assertThat(rows.statusOf(HISTORY)).isEqualTo("PAUSED/5/OPERATOR");
    }

    @Test
    void 办理退出_冷静期满了的办结为已退出_记录里看得出是运营办的_没满的和没申请的不能办() {
        JsonNode status = client.post(OPERATOR, ENTERPRISES + EXIT_DUE + "/sector-status/complete-exit",
                reason("冷静期已满，与企业确认后办结")).ok();

        assertThat(status.get("sectorStatus").asText()).isEqualTo("EXITED");
        assertThat(status.get("statusVersion").asInt()).isEqualTo(4);
        assertThat(status.get("exitRequestedAt").asText()).isEqualTo("2026-11-01T10:00:00+08:00");
        assertThat(status.get("coolingOffEndsAt").asText()).isEqualTo("2026-11-08T10:00:00+08:00");
        assertThat(texts(status.get("availableActions"))).isEmpty();
        assertThat(rows.statusOf(EXIT_DUE)).isEqualTo("EXITED/4/-");

        JsonNode change = client.get(OPERATOR, ENTERPRISES + EXIT_DUE + "/status-changes").ok().get("items").get(0);
        assertThat(change.get("transition").asText()).isEqualTo("COMPLETE_EXIT");
        assertThat(change.get("actor").asText()).isEqualTo("OPERATOR");
        assertThat(change.get("actorUserId").asText()).isEqualTo(Long.toString(OPERATOR_USER));
        assertThat(change.get("reason").asText()).isEqualTo("冷静期已满，与企业确认后办结");
        Row row = lastSuccess(AuditAction.ENTERPRISE_STATUS_CHANGE);
        assertThat(row.event().targetEnterpriseId()).isEqualTo(EXIT_DUE);
        assertThat(row.actor().userId()).isEqualTo(OPERATOR_USER);

        client.post(OPERATOR, ENTERPRISES + EXIT_COOLING + "/sector-status/complete-exit", reason("企业催办"))
                .denied(409, 3667);
        client.post(OPERATOR, ENTERPRISES + NORMAL + "/sector-status/complete-exit", reason("依据"))
                .denied(409, 3662);
        client.post(OPERATOR, ENTERPRISES + PAUSED_BY_OPERATOR + "/sector-status/complete-exit", reason("依据"))
                .denied(409, 3662);
        client.post(OPERATOR, ENTERPRISES + EXIT_DUE + "/sector-status/complete-exit", reason("再办一次"))
                .denied(409, 3662);
        client.post(OPERATOR, ENTERPRISES + EXIT_COOLING + "/sector-status/complete-exit", reason(""))
                .denied(400, 3665);
        assertThat(rows.statusOf(EXIT_COOLING)).isEqualTo("EXITING/3/-");
        assertThat(rows.statusOf(NORMAL)).isEqualTo("NORMAL/2/-");
    }

    @Test
    void 状态变更记录_新的在前_键集翻页_不重不漏() {
        List<Integer> versions = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            JsonNode page = client.get(OPERATOR, ENTERPRISES + HISTORY + "/status-changes?pageSize=2"
                    + (cursor == null ? "" : "&cursor=" + cursor)).ok();
            assertThat(page.get("items").size()).isLessThanOrEqualTo(2);
            page.get("items").forEach(item -> versions.add(item.get("statusVersion").asInt()));
            cursor = page.has("nextCursor") ? page.get("nextCursor").asText() : null;
            pages++;
        } while (cursor != null);

        assertThat(pages).isEqualTo(3);
        assertThat(versions).containsExactly(5, 4, 3, 2, 1);

        JsonNode items = client.get(OPERATOR, ENTERPRISES + HISTORY + "/status-changes").ok().get("items");
        assertThat(items.get(0).get("actor").asText()).isEqualTo("OPERATOR");
        assertThat(items.get(0).get("reason").asText()).isEqualTo("连续七天没有报送");
        assertThat(items.get(2).get("actor").asText()).isEqualTo("ENTERPRISE");
        assertThat(items.get(2).has("reason")).isFalse();
        assertThat(items.get(3).get("actor").asText()).isEqualTo("SYSTEM");
        assertThat(items.get(3).has("actorUserId")).isFalse();
        assertThat(items.get(4).has("fromStatus")).as("第一次进入板块，没有变化前的状态").isFalse();
        assertThat(items.get(4).get("occurredAt").asText()).isEqualTo("2026-11-02T08:00:00+08:00");
    }

    @ParameterizedTest
    @ValueSource(strings = {"?pageSize=0", "?pageSize=101", "?pageSize=x", "?pageSize=-1", "?cursor=not-a-cursor"})
    void 状态变更记录_参数不对_一律2003(String query) {
        client.get(OPERATOR, ENTERPRISES + HISTORY + "/status-changes" + query).denied(400, 2003);
    }

    // ---------------------------------------------------------------- 限流配额

    @Test
    void 配额_调整以后新值生效_版本号加一_留痕填被操作企业_面板里看得到() {
        JsonNode before = client.get(OPERATOR, ENTERPRISES + QUOTA + "/ops").ok().get("quota");
        int defaultRate = before.get("defaultRatePerMinute").asInt();
        int defaultBatch = before.get("defaultBatchMaxRows").asInt();
        int rate = defaultRate == 2400 ? 3000 : 2400;

        JsonNode quota = client.put(OPERATOR, ENTERPRISES + QUOTA + "/ingest-quota",
                body("ratePerMinute", rate, "batchMaxRows", defaultBatch, "reason", "企业接入了第二套系统")).ok();

        assertThat(fieldNames(quota)).containsExactly("ratePerMinute", "batchMaxRows", "rateCustomized",
                "batchCustomized", "defaultRatePerMinute", "defaultBatchMaxRows", "minRatePerMinute",
                "maxRatePerMinute", "minBatchMaxRows", "maxBatchMaxRows", "quotaVersion", "updatedAt");
        assertThat(quota.get("ratePerMinute").asInt()).isEqualTo(rate);
        assertThat(quota.get("rateCustomized").asBoolean()).isTrue();
        assertThat(quota.get("batchMaxRows").asInt()).isEqualTo(defaultBatch);
        assertThat(quota.get("batchCustomized").asBoolean()).as("和默认值一样的那一项跟随默认值").isFalse();
        assertThat(quota.get("quotaVersion").asInt()).isEqualTo(1);
        Map<String, Object> stored = jdbc.queryForMap("SELECT rate_per_minute, batch_max_rows, quota_version "
                + "FROM enterprise_ingest_quota WHERE enterprise_id = ?", QUOTA);
        assertThat(stored.get("rate_per_minute")).isEqualTo(rate);
        assertThat(stored.get("batch_max_rows")).isNull();
        assertThat(client.get(SUPER, ENTERPRISES + QUOTA + "/ops").ok().get("quota").get("ratePerMinute").asInt())
                .isEqualTo(rate);

        Row row = lastSuccess(AuditAction.INGEST_QUOTA_CHANGE);
        assertThat(row.event().targetEnterpriseId()).isEqualTo(QUOTA);
        assertThat(row.event().reason()).isEqualTo("企业接入了第二套系统");
        assertThat(row.actor().userId()).isEqualTo(OPERATOR_USER);

        // 再调一次一样的：没有变化；调回默认值：版本号再加一，两项都跟随默认值
        client.put(OPERATOR, ENTERPRISES + QUOTA + "/ingest-quota",
                body("ratePerMinute", rate, "batchMaxRows", defaultBatch, "reason", "再调一次")).denied(409, 3684);
        JsonNode back = client.put(SUPER, ENTERPRISES + QUOTA + "/ingest-quota",
                body("ratePerMinute", defaultRate, "batchMaxRows", defaultBatch, "reason", "调回默认")).ok();
        assertThat(back.get("quotaVersion").asInt()).isEqualTo(2);
        assertThat(back.get("rateCustomized").asBoolean()).isFalse();
    }

    @Test
    void 配额_超出范围_缺字段_没写原因_不是下游企业_都不改() {
        String path = ENTERPRISES + QUOTA + "/ingest-quota";
        client.put(OPERATOR, path, body("ratePerMinute", 59, "batchMaxRows", 2000, "reason", "依据"))
                .denied(400, 3682);
        client.put(OPERATOR, path, body("ratePerMinute", 6001, "batchMaxRows", 2000, "reason", "依据"))
                .denied(400, 3682);
        client.put(OPERATOR, path, body("ratePerMinute", 2400, "batchMaxRows", 499, "reason", "依据"))
                .denied(400, 3682);
        client.put(OPERATOR, path, body("ratePerMinute", 2400, "batchMaxRows", 5001, "reason", "依据"))
                .denied(400, 3682);
        client.put(OPERATOR, path, body("batchMaxRows", 2000, "reason", "依据")).denied(400, 2002);
        client.put(OPERATOR, path, body("ratePerMinute", 2400, "reason", "依据")).denied(400, 2002);
        client.put(OPERATOR, path, body("ratePerMinute", 2400, "batchMaxRows", 2000)).denied(400, 2002);
        client.put(OPERATOR, path, body("ratePerMinute", 2400, "batchMaxRows", 2000, "reason", "  "))
                .denied(400, 3665);
        client.put(OPERATOR, path, body("ratePerMinute", "很多", "batchMaxRows", 2000, "reason", "依据"))
                .denied(400, 2003);
        client.put(OPERATOR, ENTERPRISES + MILL + "/ingest-quota",
                body("ratePerMinute", 2400, "batchMaxRows", 2000, "reason", "依据")).denied(404, 3660);
        client.put(OPERATOR, ENTERPRISES + NOBODY + "/ingest-quota",
                body("ratePerMinute", 2400, "batchMaxRows", 2000, "reason", "依据")).denied(404, 3660);

        assertThat(rows.quotaRowsOf(QUOTA)).isZero();
        assertThat(rows.quotaRowsOf(MILL)).isZero();
    }

    // ---------------------------------------------------------------- 关联企业

    @Test
    void 关联_在购买主体下新增_待复核_登记人自己不能复核_另一个人复核通过_面板里看得到_解除要写依据() {
        JsonNode pending = client.post(OPERATOR, BUYERS + MILL + "/affiliates", body("enterpriseName", TRADER_NAME,
                "creditCode", EnterpriseOpsApiRows.creditCode(TRADER), "relation", "AFFILIATED_TRADER", "basis",
                "EQUITY", "note", "工商登记显示集团持股 100%")).ok();

        assertThat(fieldNames(pending)).containsExactly("memberId", "buyerId", "buyerName", "enterpriseId",
                "enterpriseName", "role", "basis", "status", "note", "registeredAt", "registeredBySelf");
        for (String id : List.of("memberId", "buyerId", "enterpriseId")) {
            assertThat(pending.get(id).isTextual()).as(id + " 是字符串").isTrue();
        }
        assertThat(pending.get("buyerId").asText()).isEqualTo(Long.toString(MILL));
        assertThat(pending.get("buyerName").asText()).isEqualTo(MILL_NAME);
        assertThat(pending.get("enterpriseId").asText()).isEqualTo(Long.toString(TRADER));
        assertThat(pending.get("enterpriseName").asText()).isEqualTo(TRADER_NAME);
        assertThat(pending.get("role").asText()).isEqualTo("AFFILIATED_TRADER");
        assertThat(pending.get("basis").asText()).isEqualTo("EQUITY");
        assertThat(pending.get("status").asText()).isEqualTo("PENDING_REVIEW");
        assertThat(pending.get("registeredBySelf").asBoolean()).isTrue();
        String memberId = pending.get("memberId").asText();
        Row registered = lastSuccess(AuditAction.BUYER_GROUPING_CHANGE);
        assertThat(registered.event().targetEnterpriseId()).isEqualTo(TRADER);
        assertThat(registered.actor().userId()).isEqualTo(OPERATOR_USER);

        client.post(OPERATOR, AFFILIATIONS + memberId + "/confirm", "{}").denied(409, 3677);
        JsonNode active = client.post(SUPER, AFFILIATIONS + memberId + "/confirm", "{}").ok();
        assertThat(active.get("status").asText()).isEqualTo("ACTIVE");
        assertThat(active.get("registeredBySelf").asBoolean()).as("复核的人不是登记的人").isFalse();
        assertThat(active.has("reviewedAt")).isTrue();

        JsonNode inPanel = client.get(OPERATOR, ENTERPRISES + TRADER + "/ops").ok().get("affiliation");
        assertThat(inPanel.get("memberId").asText()).isEqualTo(memberId);
        assertThat(inPanel.get("status").asText()).isEqualTo("ACTIVE");
        assertThat(inPanel.get("buyerName").asText()).isEqualTo(MILL_NAME);

        client.post(OPERATOR, AFFILIATIONS + memberId + "/remove", "{}").denied(400, 3665);
        client.post(OPERATOR, AFFILIATIONS + memberId + "/remove", reason(" ")).denied(400, 3665);
        JsonNode removed = client.post(OPERATOR, AFFILIATIONS + memberId + "/remove", reason("集团已转让全部股权"))
                .ok();
        assertThat(removed.get("status").asText()).isEqualTo("REMOVED");
        assertThat(removed.get("endReason").asText()).isEqualTo("集团已转让全部股权");
        assertThat(removed.has("endedAt")).isTrue();
        Row row = lastSuccess(AuditAction.BUYER_GROUPING_CHANGE);
        assertThat(row.event().targetEnterpriseId()).isEqualTo(TRADER);
        assertThat(row.event().reason()).isEqualTo("集团已转让全部股权");
        assertThat(client.get(OPERATOR, ENTERPRISES + TRADER + "/ops").ok().has("affiliation")).isFalse();
        client.post(OPERATOR, AFFILIATIONS + memberId + "/remove", reason("再解除一次")).denied(409, 3676);
    }

    @Test
    void 关联_在购买主体下新增_名称对不上_没建档_格式不对_购买主体不存在_都不登记() {
        String path = BUYERS + MILL + "/affiliates";
        String code = EnterpriseOpsApiRows.creditCode(TRADER);
        client.post(OPERATOR, path, body("enterpriseName", "运营测试辛物资贸易公司", "creditCode", code, "relation",
                "AFFILIATED_TRADER", "basis", "EQUITY")).denied(409, 3685);
        client.post(OPERATOR, path, body("enterpriseName", TRADER_NAME, "creditCode",
                EnterpriseOpsApiRows.creditCode(NOBODY), "relation", "AFFILIATED_TRADER", "basis", "EQUITY"))
                .denied(404, 3660);
        client.post(OPERATOR, path, body("enterpriseName", TRADER_NAME, "creditCode", "91T123", "relation",
                "AFFILIATED_TRADER", "basis", "EQUITY")).denied(400, 2003);
        client.post(OPERATOR, path, body("enterpriseName", TRADER_NAME, "creditCode", code, "relation",
                "PRINCIPAL", "basis", "EQUITY")).denied(400, 2003);
        client.post(OPERATOR, path, body("enterpriseName", TRADER_NAME, "creditCode", code, "relation",
                "AFFILIATED_TRADER", "basis", "口头说的")).denied(400, 2003);
        client.post(OPERATOR, path, body("enterpriseName", TRADER_NAME, "creditCode", code, "relation",
                "AFFILIATED_TRADER")).denied(400, 2002);
        client.post(OPERATOR, path, body("creditCode", code, "relation", "AFFILIATED_TRADER", "basis", "EQUITY"))
                .denied(400, 2002);
        client.post(OPERATOR, BUYERS + NOBODY + "/affiliates", body("enterpriseName", TRADER_NAME, "creditCode",
                code, "relation", "AFFILIATED_TRADER", "basis", "EQUITY")).denied(404, 3670);
        client.post(OPERATOR, BUYERS + "x/affiliates", body("enterpriseName", TRADER_NAME, "creditCode", code,
                "relation", "AFFILIATED_TRADER", "basis", "EQUITY")).denied(400, 2003);

        assertThat(rows.openAffiliationsOf(TRADER)).isZero();
    }

    @Test
    void 关联_给下游企业登记所属集团_复核不通过要写依据_撤回待复核的可以不写() {
        String path = ENTERPRISES + TRADER + "/affiliation";
        client.post(OPERATOR, path, body("groupEnterpriseName", "运营测试庚钢铁集团", "basis", "EQUITY"))
                .denied(404, 3686);
        client.post(OPERATOR, path, body("groupEnterpriseName", "运营测试甲钢贸有限公司", "basis", "EQUITY"))
                .denied(409, 3671);
        client.post(OPERATOR, path, body("basis", "EQUITY")).denied(400, 2002);
        client.post(OPERATOR, path, body("groupEnterpriseName", MILL_NAME)).denied(400, 2002);
        client.post(OPERATOR, ENTERPRISES + MILL + "/affiliation",
                body("groupEnterpriseName", MILL_NAME, "basis", "EQUITY")).denied(404, 3660);
        assertThat(rows.openAffiliationsOf(TRADER)).isZero();

        JsonNode pending = client.post(OPERATOR, path,
                body("groupEnterpriseName", MILL_NAME, "basis", "SAME_CONTROLLER")).ok();
        assertThat(pending.get("status").asText()).isEqualTo("PENDING_REVIEW");
        assertThat(pending.get("role").asText()).isEqualTo("AFFILIATED_TRADER");
        assertThat(pending.get("basis").asText()).isEqualTo("SAME_CONTROLLER");
        assertThat(pending.get("buyerId").asText()).isEqualTo(Long.toString(MILL));
        String memberId = pending.get("memberId").asText();
        client.post(OPERATOR, path, body("groupEnterpriseName", MILL_NAME, "basis", "EQUITY")).denied(409, 3673);

        client.post(SUPER, AFFILIATIONS + memberId + "/reject", "{}").denied(400, 2002);
        client.post(SUPER, AFFILIATIONS + memberId + "/reject", reason("  ")).denied(400, 3665);
        JsonNode rejected = client.post(SUPER, AFFILIATIONS + memberId + "/reject", reason("工商登记上查不到"))
                .ok();
        assertThat(rejected.get("status").asText()).isEqualTo("REJECTED");
        assertThat(rejected.get("endReason").asText()).isEqualTo("工商登记上查不到");
        assertThat(rows.openAffiliationsOf(TRADER)).isZero();

        // 再登记一条，登记人自己撤回，可以不写依据
        String again = client.post(OPERATOR, path, body("groupEnterpriseName", MILL_NAME, "basis", "EQUITY")).ok()
                .get("memberId").asText();
        assertThat(client.post(OPERATOR, AFFILIATIONS + again + "/remove", "{}").ok().get("status").asText())
                .isEqualTo("REMOVED");
        assertThat(rows.openAffiliationsOf(TRADER)).isZero();
    }

    @Test
    void 关联_没有这条登记报找不到_标识不是正整数报格式错误() {
        for (String action : List.of("/confirm", "/reject", "/remove")) {
            client.post(OPERATOR, AFFILIATIONS + "956199999" + action, reason("依据")).denied(404, 3672);
            client.post(OPERATOR, AFFILIATIONS + "abc" + action, reason("依据")).denied(400, 2003);
        }
    }
}
