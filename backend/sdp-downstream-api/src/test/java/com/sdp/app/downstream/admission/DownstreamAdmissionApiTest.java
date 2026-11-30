package com.sdp.app.downstream.admission;

import static com.sdp.app.downstream.admission.AdmissionApiClient.fieldNames;
import static com.sdp.app.downstream.admission.AdmissionApiClient.texts;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sdp.app.downstream.DownstreamApiApplication;
import com.sdp.app.downstream.admission.AdmissionApiClient.Reply;
import com.sdp.common.app.SdpDatabase;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.testsupport.audit.InMemoryAuditConfig;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.audit.InMemoryAuditLogger.Row;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnv;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import com.sdp.testsupport.notify.InMemoryNotificationPublisher;
import com.sdp.testsupport.notify.InMemoryNotifyConfig;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ContextConfiguration;

/**
 * 下游企业自己的六个接口（经营大类选项、准入申请、提交、协议、确认协议、入驻进度），在真的应用上走真的 HTTP：
 * 真的启动类和 application.yml、替身登录、业务库里正式的表、这个应用自己的数据库账号。
 * 审计和通知是放在内存里的替身；企业认证用端口的本地替身。
 *
 * <p>企业只能从登录态来，替身登录的账号又固定在两家种子企业上（dn_ 开头的在 9200011，dual_ 开头的在 9200021），
 * 所以这个测试写的申请、大类、协议确认、入驻步骤是这两家企业的。这两家在这五张表里本来没有行；
 * 每个测试开头和全部结束时把这两家在这五张表里的行删干净，跑完不留数据。应用的账号对这些表没有删除的权限，
 * 删除用测试环境的管理员账号。协议版本用测试环境种子里的《数据授权协议》V1.0。
 */
@SpringBootTest(classes = DownstreamApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "sdp.ports.enterprise-certification.provider=stub",
                // 用例里要有“不在受理范围内”的大类，品类树里现在没有，所以用照原型抄的清单
                "sdp.enterprise.admission.category-source=prototype",
                "sdp.ports.enterprise-certification.stub.enterprises[0].enterprise-id=9200011",
                "sdp.ports.enterprise-certification.stub.enterprises[0].name=虚构庚钢贸有限公司",
                "sdp.ports.enterprise-certification.stub.enterprises[0].credit-code=91T000000009200011",
                "sdp.ports.enterprise-certification.stub.enterprises[1].enterprise-id=9200021",
                "sdp.ports.enterprise-certification.stub.enterprises[1].name=虚构辛实业有限公司",
                "sdp.ports.enterprise-certification.stub.enterprises[1].credit-code=91T000000009200021",
                "sdp.ports.enterprise-certification.stub.enterprises[1].status=IN_REVIEW"})
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import({InMemoryAuditConfig.class, InMemoryNotifyConfig.class})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DownstreamAdmissionApiTest {

    private static final String OPTIONS = "/api/downstream/admission/category-options";
    private static final String ADMISSION = "/api/downstream/admission";
    private static final String SUBMIT = "/api/downstream/admission/submit";
    private static final String AGREEMENT = "/api/downstream/agreements/current?agreementType=DATA_AUTHORIZATION";
    private static final String CONFIRM = "/api/downstream/agreements/confirm";
    private static final String ONBOARDING = "/api/downstream/onboarding";

    /** dn_ 开头的四个账号所在的企业。 */
    private static final long GENG = 9_200_011L;
    /** dual_ 开头的账号所在的企业。 */
    private static final long XIN = 9_200_021L;

    private static final Map<String, Object> CONFIRM_BODY = Map.of("agreementType", "DATA_AUTHORIZATION",
            "version", "V1.0", "acknowledged", true);

    @LocalServerPort
    private int port;

    @Autowired
    private InMemoryAuditLogger audit;

    @Autowired
    private InMemoryNotificationPublisher notifications;

    private JdbcTemplate admin;
    private AdmissionApiClient client;

    @BeforeAll
    void connect() {
        SdpTestEnv env = SdpTestEnv.get();
        admin = new JdbcTemplate(new DriverManagerDataSource(env.tidbUrl(SdpDatabase.BIZ), env.tidbAdminAccount(),
                env.tidbPassword(env.tidbAdminAccount())));
        client = new AdmissionApiClient(port);
        assertThat(admin.queryForList("SELECT version FROM agreement_version WHERE agreement_type = "
                + "'DATA_AUTHORIZATION' AND effective_at <= NOW(3) ORDER BY effective_at DESC LIMIT 1", String.class))
                .as("测试环境种子 deploy/seed/tidb/20-agreement.sql 里的《数据授权协议》V1.0 是现行版本")
                .containsExactly("V1.0");
    }

    @BeforeEach
    void clean() {
        deleteRows();
        audit.clear();
        notifications.clear();
    }

    @AfterAll
    void deleteRows() {
        admin.update("DELETE FROM downstream_admission_category WHERE application_id IN "
                + "(SELECT application_id FROM downstream_admission WHERE enterprise_id IN (?, ?))", GENG, XIN);
        for (String table : List.of("downstream_admission", "agreement_signing", "enterprise_onboarding_step")) {
            admin.update("DELETE FROM " + table + " WHERE enterprise_id IN (?, ?)", GENG, XIN);
        }
    }

    // ---------------------------------------------------------------- 辅助

    private static Map<String, Object> category(String code, boolean main) {
        return Map.of("categoryCode", code, "main", main);
    }

    private static Map<String, Object> body(String form, Map<?, ?>... categories) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("categories", List.of(categories));
        body.put("businessForm", form);
        return body;
    }

    private static Map<String, Object> steelAndAccessory() {
        Map<String, Object> body = body("TRADER", category("CONSTRUCTION_STEEL", true),
                category("AUX_MATERIAL", false));
        body.put("regionCode", "310000");
        body.put("steelScaleTier", "T2");
        body.put("nonSteelScaleTier", "N1");
        return body;
    }

    private Map<String, Object> row(long enterpriseId) {
        return admin.queryForMap("SELECT * FROM downstream_admission WHERE enterprise_id = ?", enterpriseId);
    }

    /** 模拟运营下了结论：审核在业务后台做，这个应用里没有那个接口。 */
    private void reviewed(long enterpriseId, String status, String conclusion, String supplementItems) {
        assertThat(admin.update("UPDATE downstream_admission SET status = ?, conclusion = ?, supplement_items = ?, "
                + "review_note = '运营的审核意见', reviewed_by = 9100101, reviewed_at = NOW(3), "
                + "status_version = status_version + 1 WHERE enterprise_id = ?", status, conclusion, supplementItems,
                enterpriseId)).isEqualTo(1);
    }

    private static JsonNode step(JsonNode onboarding, String code) {
        for (JsonNode step : onboarding.get("steps")) {
            if (step.get("stepCode").asText().equals(code)) {
                return step;
            }
        }
        throw new AssertionError("没有步骤 " + code + "：" + onboarding);
    }

    // ---------------------------------------------------------------- 经营大类选项

    @Test
    void 经营大类选项_钢材和非钢材都能申报_标出在不在受理范围内() {
        JsonNode data = client.get("dn_admin", OPTIONS).ok().data();

        assertThat(fieldNames(data)).containsExactly("items");
        assertThat(data.get("items").size()).isEqualTo(14);
        Map<String, JsonNode> byCode = new LinkedHashMap<>();
        data.get("items").forEach(item -> byCode.put(item.get("categoryCode").asText(), item));
        assertThat(fieldNames(byCode.get("CONSTRUCTION_STEEL"))).containsExactly("categoryCode", "name", "steel",
                "accepted");
        assertThat(byCode.get("CONSTRUCTION_STEEL").get("steel").asBoolean()).isTrue();
        assertThat(byCode.get("CONSTRUCTION_STEEL").get("accepted").asBoolean()).isTrue();
        assertThat(byCode.get("AUX_MATERIAL").get("steel").asBoolean()).isFalse();
        assertThat(byCode.get("AUX_MATERIAL").get("accepted").asBoolean()).isTrue();
        assertThat(byCode.get("NS_CEMENT").get("steel").asBoolean()).isFalse();
        assertThat(byCode.get("NS_CEMENT").get("accepted").asBoolean()).isFalse();
    }

    // ---------------------------------------------------------------- 提交

    @Test
    void 没提交过时_看到的是还没有申请可以提交_入驻各步都没开始() {
        JsonNode mine = client.get("dn_admin", ADMISSION).ok().data();
        assertThat(fieldNames(mine)).containsExactly("submitted", "canSubmit");
        assertThat(mine.get("submitted").asBoolean()).isFalse();
        assertThat(mine.get("canSubmit").asBoolean()).isTrue();

        JsonNode onboarding = client.get("dn_admin", ONBOARDING).ok().data();
        assertThat(fieldNames(onboarding)).containsExactly("nonSteelOnly", "doneCount", "totalCount", "steps");
        assertThat(onboarding.get("doneCount").asInt()).isZero();
        assertThat(onboarding.get("totalCount").asInt()).isEqualTo(8);
        assertThat(texts(onboarding.get("steps"), "stepCode")).containsExactly("CERTIFICATION", "AGREEMENT",
                "UPLOAD_SETTINGS", "APP_KEY", "SANDBOX", "UPLOAD_RULES", "MAPPING", "FIRST_UPLOAD");
        assertThat(texts(onboarding.get("steps"), "status")).containsOnly("TODO");
    }

    @Test
    void 提交_进入待审核_企业和提交人取登录态_名称取企业认证_通知运营_留痕_企业认证一步开始() {
        JsonNode mine = client.post("dn_admin", SUBMIT, steelAndAccessory()).ok().data();

        assertThat(fieldNames(mine)).containsExactly("submitted", "canSubmit", "application");
        assertThat(mine.get("submitted").asBoolean()).isTrue();
        assertThat(mine.get("canSubmit").asBoolean()).isFalse();
        JsonNode application = mine.get("application");
        assertThat(fieldNames(application)).containsExactly("applicationId", "status", "businessForm",
                "nonSteelOnly", "categories", "regionCode", "steelScaleTier", "nonSteelScaleTier", "submittedAt",
                "submitCount");
        assertThat(application.get("status").asText()).isEqualTo("PENDING");
        assertThat(application.get("businessForm").asText()).isEqualTo("TRADER");
        assertThat(application.get("nonSteelOnly").asBoolean()).isFalse();
        assertThat(application.get("submitCount").asInt()).isEqualTo(1);
        assertThat(texts(application.get("categories"), "categoryCode")).containsExactly("CONSTRUCTION_STEEL",
                "AUX_MATERIAL");
        assertThat(fieldNames(application.get("categories").get(0))).containsExactly("categoryCode", "name", "steel",
                "accepted", "main");
        assertThat(application.get("categories").get(0).get("main").asBoolean()).isTrue();

        Map<String, Object> row = row(GENG);
        assertThat(row.get("application_id").toString()).isEqualTo(application.get("applicationId").asText());
        assertThat(row).containsEntry("enterprise_name", "虚构庚钢贸有限公司").containsEntry("status", "PENDING")
                .containsEntry("source", "SELF_REGISTERED").containsEntry("region_code", "310000")
                .containsEntry("steel_scale_tier", "T2").containsEntry("non_steel_scale_tier", "N1");
        assertThat(((Number) row.get("certified_at_submit")).intValue()).isEqualTo(1);
        assertThat(((Number) row.get("submitted_by")).longValue()).isEqualTo(9_100_011L);
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM downstream_admission WHERE enterprise_id = ?",
                Long.class, XIN)).as("别的企业没有多出申请").isZero();

        // 再看一次是同一份
        assertThat(client.get("dn_admin", ADMISSION).ok().data().get("application")).isEqualTo(application);
        JsonNode onboarding = client.get("dn_admin", ONBOARDING).ok().data();
        assertThat(onboarding.get("admissionStatus").asText()).isEqualTo("PENDING");
        assertThat(step(onboarding, "CERTIFICATION").get("status").asText()).isEqualTo("DOING");
        assertThat(step(onboarding, "CERTIFICATION").has("startedAt")).isTrue();

        List<NotificationRequest> sent = notifications.of(NotifyEvent.OP_PENDING_REVIEW);
        assertThat(sent).hasSize(1);
        assertThat(sent.get(0).variables()).containsEntry("item", "准入");
        List<Row> rows = audit.of(AuditAction.ADMISSION_SUBMIT);
        assertThat(rows).hasSize(2);
        assertThat(rows.get(1).outcome()).isEqualTo(AuditOutcome.SUCCESS);
        assertThat(rows.get(1).actor().name()).isEqualTo("dn_admin");
        assertThat(rows.get(1).actor().enterpriseId()).isEqualTo(GENG);
    }

    @Test
    void 只经营非钢材的经销商也能提交_标成只经营非钢材_规模档只填非钢材的() {
        Map<String, Object> body = body("TRADER", category("AUX_MATERIAL", true), category("NS_CEMENT", false));
        body.put("nonSteelScaleTier", "N2");

        JsonNode application = client.post("dn_admin", SUBMIT, body).ok().data().get("application");

        assertThat(application.get("status").asText()).isEqualTo("PENDING");
        assertThat(application.get("nonSteelOnly").asBoolean()).isTrue();
        assertThat(application.get("categories").get(0).get("accepted").asBoolean()).isTrue();
        assertThat(application.get("categories").get(1).get("accepted").asBoolean()).isFalse();
        JsonNode onboarding = client.get("dn_admin", ONBOARDING).ok().data();
        assertThat(onboarding.get("nonSteelOnly").asBoolean()).isTrue();
        assertThat(step(onboarding, "UPLOAD_SETTINGS").get("title").asText()).isEqualTo("粒度设置");

        // 只申报非钢材却填了钢材的规模档
        clean();
        body.put("steelScaleTier", "T1");
        client.post("dn_admin", SUBMIT, body).denied(400, 3659);
    }

    @Test
    void 大类全部不在受理范围内的也能提交_一样进待审核_由运营登记意向() {
        JsonNode application = client.post("dn_admin", SUBMIT, body("TRADER", category("NS_CEMENT", true)))
                .ok().data().get("application");

        assertThat(application.get("status").asText()).isEqualTo("PENDING");
        assertThat(application.get("categories").get(0).get("accepted").asBoolean()).isFalse();
    }

    @Test
    void 待审核和已通过的申请不能再提交() {
        client.post("dn_admin", SUBMIT, steelAndAccessory()).ok();
        client.post("dn_admin", SUBMIT, steelAndAccessory()).denied(409, 3641);

        reviewed(GENG, "APPROVED", "APPROVE", null);
        assertThat(client.get("dn_admin", ADMISSION).ok().data().get("canSubmit").asBoolean()).isFalse();
        client.post("dn_admin", SUBMIT, steelAndAccessory()).denied(409, 3641);
        assertThat(row(GENG)).containsEntry("status", "APPROVED");
        assertThat(((Number) row(GENG).get("submit_seq")).intValue()).isEqualTo(1);
    }

    @Test
    void 退回补充以后_企业看得到要补充什么和审核意见_重新提交回到待审核_上一次申报的大类还留着() {
        client.post("dn_admin", SUBMIT, steelAndAccessory()).ok();
        reviewed(GENG, "RETURNED", "RETURN", "AGREEMENT,OTHER");

        JsonNode returned = client.get("dn_admin", ADMISSION).ok().data();
        assertThat(returned.get("canSubmit").asBoolean()).isTrue();
        assertThat(returned.get("application").get("status").asText()).isEqualTo("RETURNED");
        assertThat(returned.get("application").get("conclusion").asText()).isEqualTo("RETURN");
        assertThat(texts(returned.get("application").get("supplementItems"), null)).containsExactly("AGREEMENT",
                "OTHER");
        assertThat(returned.get("application").get("reviewNote").asText()).isEqualTo("运营的审核意见");
        assertThat(returned.get("application").has("reviewedAt")).isTrue();
        notifications.clear();

        JsonNode again = client.post("dn_admin", SUBMIT, body("TRADER", category("MEDIUM_PLATE", true)))
                .ok().data().get("application");

        assertThat(again.get("status").asText()).isEqualTo("PENDING");
        assertThat(again.get("submitCount").asInt()).isEqualTo(2);
        assertThat(texts(again.get("categories"), "categoryCode")).containsExactly("MEDIUM_PLATE");
        assertThat(again.get("applicationId").asText()).isEqualTo(returned.get("application").get("applicationId")
                .asText());
        assertThat(admin.queryForList("SELECT CONCAT(submit_seq, ':', category_code) FROM "
                + "downstream_admission_category WHERE application_id = ? ORDER BY submit_seq, category_code",
                String.class, Long.parseLong(again.get("applicationId").asText())))
                .containsExactly("1:AUX_MATERIAL", "1:CONSTRUCTION_STEEL", "2:MEDIUM_PLATE");
        assertThat(notifications.of(NotifyEvent.OP_PENDING_REVIEW)).hasSize(1);
    }

    @Test
    void 登记意向以后_申报的大类还都不受理时不能重新提交_有一个受理了才行() {
        client.post("dn_admin", SUBMIT, body("TRADER", category("NS_CEMENT", true))).ok();
        reviewed(GENG, "INTENT", "REGISTER_INTENT", null);
        assertThat(client.get("dn_admin", ADMISSION).ok().data().get("canSubmit").asBoolean()).isTrue();

        client.post("dn_admin", SUBMIT, body("TRADER", category("NS_CEMENT", true))).denied(409, 3650);
        assertThat(row(GENG)).containsEntry("status", "INTENT");

        JsonNode again = client.post("dn_admin", SUBMIT, body("TRADER", category("NS_CEMENT", false),
                category("AUX_MATERIAL", true))).ok().data().get("application");
        assertThat(again.get("status").asText()).isEqualTo("PENDING");
        assertThat(again.get("submitCount").asInt()).isEqualTo(2);
    }

    @Test
    void 暂缓的申请企业自己不能重新提交() {
        client.post("dn_admin", SUBMIT, body("PROCESSOR", category("CONSTRUCTION_STEEL", true))).ok();
        reviewed(GENG, "DEFERRED", "DEFER", null);

        assertThat(client.get("dn_admin", ADMISSION).ok().data().get("canSubmit").asBoolean()).isFalse();
        client.post("dn_admin", SUBMIT, steelAndAccessory()).denied(409, 3641);
    }

    @Test
    void 提交的内容不对的都被拒绝_什么都没写进去() {
        client.post("dn_admin", SUBMIT, "{}").denied(400, 2002);
        client.post("dn_admin", SUBMIT, Map.of("businessForm", "TRADER", "categories", List.of())).denied(400, 2002);
        client.post("dn_admin", SUBMIT, Map.of("categories", List.of(category("MEDIUM_PLATE", true))))
                .denied(400, 2002);
        client.post("dn_admin", SUBMIT, body("TRADER", Map.of("categoryCode", "MEDIUM_PLATE"))).denied(400, 2002);
        client.post("dn_admin", SUBMIT, body("NO_SUCH", category("MEDIUM_PLATE", true))).denied(400, 2003);
        client.post("dn_admin", SUBMIT, "不是 JSON").denied(400, 2004);
        // 品类里没有的大类
        client.post("dn_admin", SUBMIT, body("TRADER", category("NO_SUCH", true))).denied(400, 3643);
        // 主营大类要正好一个
        client.post("dn_admin", SUBMIT, body("TRADER", category("MEDIUM_PLATE", false))).denied(400, 3644);
        client.post("dn_admin", SUBMIT, body("TRADER", category("MEDIUM_PLATE", true),
                category("CONSTRUCTION_STEEL", true))).denied(400, 3644);
        // 同一个大类写了两遍
        client.post("dn_admin", SUBMIT, body("TRADER", category("MEDIUM_PLATE", true),
                category("MEDIUM_PLATE", false))).denied(400, 2003);
        // 只申报钢材却填了非钢材的规模档
        Map<String, Object> mismatched = body("TRADER", category("MEDIUM_PLATE", true));
        mismatched.put("nonSteelScaleTier", "N1");
        client.post("dn_admin", SUBMIT, mismatched).denied(400, 3659);
        List<Map<String, Object>> tooMany = new ArrayList<>();
        for (int i = 0; i < 51; i++) {
            tooMany.add(category("C" + i, i == 0));
        }
        client.post("dn_admin", SUBMIT, Map.of("businessForm", "TRADER", "categories", tooMany)).denied(400, 2003);

        assertThat(admin.queryForObject("SELECT COUNT(*) FROM downstream_admission WHERE enterprise_id = ?",
                Long.class, GENG)).isZero();
        assertThat(notifications.published()).isEmpty();
    }

    @Test
    void 请求体里带的企业和提交人不起作用_申请记在登录的人自己的企业上() {
        Map<String, Object> body = steelAndAccessory();
        body.put("enterpriseId", "9200021");
        body.put("submittedBy", "1");
        body.put("status", "APPROVED");

        client.post("dn_admin", SUBMIT, body).ok();

        assertThat(row(GENG)).containsEntry("status", "PENDING");
        assertThat(((Number) row(GENG).get("submitted_by")).longValue()).isEqualTo(9_100_011L);
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM downstream_admission WHERE enterprise_id = ?",
                Long.class, XIN)).isZero();
    }

    @Test
    void 企业认证还在审核中的也能提交_记下提交时没有通过认证() {
        JsonNode application = client.post("dual_admin", SUBMIT, steelAndAccessory()).ok().data().get("application");

        assertThat(application.get("status").asText()).isEqualTo("PENDING");
        assertThat(row(XIN)).containsEntry("enterprise_name", "虚构辛实业有限公司");
        assertThat(((Number) row(XIN).get("certified_at_submit")).intValue()).isZero();
    }

    // ---------------------------------------------------------------- 换一家企业

    @Test
    void 别的企业看不到这家的申请协议确认和入驻进度() {
        client.post("dn_admin", SUBMIT, steelAndAccessory()).ok();
        client.post("dn_admin", CONFIRM, CONFIRM_BODY).ok();

        JsonNode mine = client.get("dual_admin", ADMISSION).ok().data();
        assertThat(mine.get("submitted").asBoolean()).isFalse();
        assertThat(mine.has("application")).isFalse();
        JsonNode agreement = client.get("dual_admin", AGREEMENT).ok().data();
        assertThat(agreement.get("confirmed").asBoolean()).isFalse();
        assertThat(agreement.has("signing")).isFalse();
        JsonNode onboarding = client.get("dual_admin", ONBOARDING).ok().data();
        assertThat(onboarding.has("admissionStatus")).isFalse();
        assertThat(onboarding.get("doneCount").asInt()).isZero();

        // 这家自己提交，是另一份申请
        String other = client.post("dual_admin", SUBMIT, steelAndAccessory()).ok().data().get("application")
                .get("applicationId").asText();
        assertThat(other).isNotEqualTo(row(GENG).get("application_id").toString());
        assertThat(client.get("dn_admin", ADMISSION).ok().data().get("application").get("applicationId").asText())
                .isEqualTo(row(GENG).get("application_id").toString());
    }

    // ---------------------------------------------------------------- 协议

    @Test
    void 协议_看到现行版本_确认以后记下版本确认人和时间_协议一步完成_再确认一次还是那一条() {
        JsonNode before = client.get("dn_admin", AGREEMENT).ok().data();
        assertThat(fieldNames(before)).containsExactly("agreementType", "version", "title", "effectiveAt",
                "confirmed");
        assertThat(before.get("agreementType").asText()).isEqualTo("DATA_AUTHORIZATION");
        assertThat(before.get("version").asText()).isEqualTo("V1.0");
        assertThat(before.get("title").asText()).isEqualTo("数据授权协议");
        assertThat(before.get("effectiveAt").asText()).isEqualTo("2026-01-05T10:00:00+08:00");
        assertThat(before.get("confirmed").asBoolean()).isFalse();

        JsonNode confirmed = client.post("dn_admin", CONFIRM, CONFIRM_BODY).ok().data();

        assertThat(confirmed.get("confirmed").asBoolean()).isTrue();
        JsonNode signing = confirmed.get("signing");
        assertThat(fieldNames(signing)).containsExactly("signingId", "agreementType", "agreementVersion",
                "signerName", "signedAt", "current");
        assertThat(signing.get("agreementVersion").asText()).isEqualTo("V1.0");
        assertThat(signing.get("signerName").asText()).isNotBlank();
        assertThat(signing.get("current").asBoolean()).isTrue();
        Map<String, Object> row = admin.queryForMap("SELECT * FROM agreement_signing WHERE enterprise_id = ?", GENG);
        assertThat(row).containsEntry("agreement_type", "DATA_AUTHORIZATION").containsEntry("agreement_version",
                "V1.0").containsEntry("sign_method", "ONLINE_CONFIRM");
        assertThat(((Number) row.get("signer_user_id")).longValue()).isEqualTo(9_100_011L);
        assertThat(row.get("signed_at")).isNotNull();
        assertThat(row.get("signing_id").toString()).isEqualTo(signing.get("signingId").asText());
        List<Row> rows = audit.of(AuditAction.AGREEMENT_CONFIRM);
        assertThat(rows).hasSize(2);
        assertThat(rows.get(1).outcome()).isEqualTo(AuditOutcome.SUCCESS);
        assertThat(rows.get(1).actor().enterpriseId()).isEqualTo(GENG);

        JsonNode onboarding = client.get("dn_admin", ONBOARDING).ok().data();
        assertThat(step(onboarding, "AGREEMENT").get("status").asText()).isEqualTo("DONE");
        assertThat(step(onboarding, "AGREEMENT").has("completedAt")).isTrue();
        assertThat(onboarding.get("doneCount").asInt()).isEqualTo(1);

        JsonNode again = client.post("dn_admin", CONFIRM, CONFIRM_BODY).ok().data();
        assertThat(again.get("signing")).isEqualTo(signing);
        assertThat(client.get("dn_admin", AGREEMENT).ok().data().get("signing")).isEqualTo(signing);
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM agreement_signing WHERE enterprise_id = ?", Long.class,
                GENG)).isEqualTo(1);
        assertThat(audit.of(AuditAction.AGREEMENT_CONFIRM)).as("第二次没有再写一条").hasSize(2);
    }

    @Test
    void 协议_没勾选同意_版本不是现行的_内容不全的都不能确认() {
        client.post("dn_admin", CONFIRM, Map.of("agreementType", "DATA_AUTHORIZATION", "version", "V1.0",
                "acknowledged", false)).denied(400, 3655);
        client.post("dn_admin", CONFIRM, Map.of("agreementType", "DATA_AUTHORIZATION", "version", "V0.9",
                "acknowledged", true)).denied(409, 3654);
        client.post("dn_admin", CONFIRM, "{}").denied(400, 2002);
        client.post("dn_admin", CONFIRM, Map.of("agreementType", "DATA_AUTHORIZATION", "version", "V1.0"))
                .denied(400, 2002);
        client.post("dn_admin", CONFIRM, Map.of("agreementType", "DATA_AUTHORIZATION", "version", " ",
                "acknowledged", true)).denied(400, 2002);
        client.post("dn_admin", CONFIRM, Map.of("agreementType", "NO_SUCH", "version", "V1.0",
                "acknowledged", true)).denied(400, 2003);
        client.get("dn_admin", "/api/downstream/agreements/current").denied(400, 2002);
        client.get("dn_admin", "/api/downstream/agreements/current?agreementType=NO_SUCH").denied(400, 2003);

        assertThat(admin.queryForObject("SELECT COUNT(*) FROM agreement_signing WHERE enterprise_id = ?", Long.class,
                GENG)).isZero();
    }

    // ---------------------------------------------------------------- 谁进得来

    private List<Reply> callAll(String account) {
        return List.of(
                client.get(account, OPTIONS),
                client.get(account, ADMISSION),
                client.post(account, SUBMIT, steelAndAccessory()),
                client.get(account, AGREEMENT),
                client.post(account, CONFIRM, CONFIRM_BODY),
                client.get(account, ONBOARDING));
    }

    private void assertNothingWritten() {
        assertThat(admin.queryForObject("SELECT (SELECT COUNT(*) FROM downstream_admission WHERE enterprise_id IN "
                + "(9200011, 9200021)) + (SELECT COUNT(*) FROM agreement_signing WHERE enterprise_id IN "
                + "(9200011, 9200021))", Long.class)).isZero();
    }

    @Test
    void 没登录的六个接口都是401() {
        for (Reply reply : callAll(null)) {
            reply.denied(401, 1101);
        }
        assertNothingWritten();
    }

    @ParameterizedTest
    @ValueSource(strings = {"up_admin", "up_readonly", "op_operator", "op_super"})
    void 上游和平台的人六个接口都是403(String account) {
        for (Reply reply : callAll(account)) {
            reply.denied(403, 1102);
        }
        assertNothingWritten();
    }

    @Test
    void 数据管理员能看申请和大类选项和进度_不能提交_看不了也确认不了协议() {
        client.post("dn_admin", SUBMIT, steelAndAccessory()).ok();
        long before = ((Number) row(GENG).get("status_version")).longValue();
        reviewed(GENG, "RETURNED", "RETURN", "OTHER");

        List<Reply> replies = callAll("dn_data");

        replies.get(0).ok();
        assertThat(replies.get(1).ok().data().get("application").get("status").asText()).isEqualTo("RETURNED");
        replies.get(2).denied(403, 1102);
        replies.get(3).denied(403, 1102);
        replies.get(4).denied(403, 1102);
        replies.get(5).ok();
        assertThat(row(GENG)).containsEntry("status", "RETURNED");
        assertThat(((Number) row(GENG).get("status_version")).longValue()).isEqualTo(before + 1);
        assertThat(((Number) row(GENG).get("submit_seq")).intValue()).isEqualTo(1);
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM agreement_signing WHERE enterprise_id = ?", Long.class,
                GENG)).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"dn_integrator", "dn_readonly"})
    void 接口对接员和只读成员只能看入驻进度(String account) {
        List<Reply> replies = callAll(account);

        for (Reply reply : replies.subList(0, 5)) {
            reply.denied(403, 1102);
        }
        assertThat(replies.get(5).ok().data().get("totalCount").asInt()).isEqualTo(8);
        assertNothingWritten();
    }
}
