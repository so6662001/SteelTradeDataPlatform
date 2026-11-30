package com.sdp.app.biz.admission;

import static com.sdp.app.biz.admission.AdmissionApiClient.fieldNames;
import static com.sdp.app.biz.admission.AdmissionApiClient.texts;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sdp.app.biz.BizApiApplication;
import com.sdp.app.biz.admission.AdmissionApiClient.Reply;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.enterprise.admission.AcceptedCategoryLookup;
import com.sdp.enterprise.admission.CategoryAcceptance;
import com.sdp.enterprise.admission.InMemoryAcceptedCategoryLookup;
import com.sdp.testsupport.audit.InMemoryAuditConfig;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.audit.InMemoryAuditLogger.Row;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import com.sdp.testsupport.notify.InMemoryNotificationPublisher;
import com.sdp.testsupport.notify.InMemoryNotifyConfig;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;

/**
 * 运营的准入审核七个接口，在真的应用上走真的 HTTP：真的启动类和 application.yml、替身登录、业务库里正式的表。
 * 审计和通知是放在内存里的替身；企业认证用端口的本地替身，里面登记了这个测试的几家企业。
 *
 * <p>数据是这个测试自己写进正式表的六份申请，企业标识在测试专用段的 9554001 到 9554006，名称都以“接口测试准入”开头，
 * 申请标识 9554101 起、签署记录标识 9554201 起。每个测试开头清一遍再写，全部结束再清一遍；通过准入时板块状态、
 * 企业档案、状态变更事件里多出来的这几家的行也一起清。协议版本用测试环境种子里的《数据授权协议》V1.0，不往协议版本表里写。
 * 列表里可能有别的测试留下的申请，所以看列表只断言自己的那几份在不在、先后对不对。
 */
@SpringBootTest(classes = BizApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "sdp.ports.enterprise-certification.provider=stub",
                // 用例里要有“不在受理范围内”的大类，品类树里现在没有，所以用照原型抄的清单
                "sdp.enterprise.admission.category-source=prototype",
                "sdp.ports.enterprise-certification.stub.enterprises[0].enterprise-id=9554001",
                "sdp.ports.enterprise-certification.stub.enterprises[0].name=接口测试准入甲钢贸有限公司",
                "sdp.ports.enterprise-certification.stub.enterprises[0].credit-code=91T000000009554001",
                "sdp.ports.enterprise-certification.stub.enterprises[1].enterprise-id=9554002",
                "sdp.ports.enterprise-certification.stub.enterprises[1].name=接口测试准入乙物资有限公司",
                "sdp.ports.enterprise-certification.stub.enterprises[1].credit-code=91T000000009554002",
                "sdp.ports.enterprise-certification.stub.enterprises[2].enterprise-id=9554003",
                "sdp.ports.enterprise-certification.stub.enterprises[2].name=接口测试准入丙贸易有限公司",
                "sdp.ports.enterprise-certification.stub.enterprises[2].credit-code=91T000000009554003",
                "sdp.ports.enterprise-certification.stub.enterprises[2].status=IN_REVIEW",
                "sdp.ports.enterprise-certification.stub.enterprises[3].enterprise-id=9554004",
                "sdp.ports.enterprise-certification.stub.enterprises[3].name=接口测试准入丁加工有限公司",
                "sdp.ports.enterprise-certification.stub.enterprises[3].credit-code=91T000000009554004",
                "sdp.ports.enterprise-certification.stub.enterprises[4].enterprise-id=9554005",
                "sdp.ports.enterprise-certification.stub.enterprises[4].name=接口测试准入戊建材有限公司",
                "sdp.ports.enterprise-certification.stub.enterprises[4].credit-code=91T000000009554005"})
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import({InMemoryAuditConfig.class, InMemoryNotifyConfig.class, AdminAdmissionApiTest.Categories.class})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AdminAdmissionApiTest {

    private static final String ADMISSIONS = "/api/biz/admin/admissions";
    private static final String BATCH_NOTICE = "/api/biz/admin/admission-scope-notices";

    /** 贸易企业，钢材加一个已受理的非钢材，认证通过，协议已确认：可以通过。 */
    private static final long READY = 9_554_001L;
    /** 贸易企业，钢材，认证通过，协议没确认。 */
    private static final long NO_AGREEMENT = 9_554_002L;
    /** 贸易企业，钢材，协议已确认，认证还在审核中。 */
    private static final long NOT_CERTIFIED = 9_554_003L;
    /** 加工企业（本版没有纳入），钢材，认证通过，协议已确认。 */
    private static final long PROCESSOR = 9_554_004L;
    /** 贸易企业，只申报了水泥（不在受理范围内），认证通过，协议已确认。 */
    private static final long CEMENT = 9_554_005L;
    /** 已经被退回补充的；认证服务里没有这家企业。 */
    private static final long RETURNED = 9_554_006L;

    private static final List<Long> ENTERPRISES = List.of(READY, NO_AGREEMENT, NOT_CERTIFIED, PROCESSOR, CEMENT,
            RETURNED);

    /** 能进来看的四个平台账号里，只能看不能审的两个。 */
    private static final List<String> READ_ONLY = List.of("op_master", "op_quality");

    /** 测试里可以把一个大类改成“已经受理”的清单，开始时和原型那份一样。 */
    static final class SwitchableCategories implements AcceptedCategoryLookup {

        private final AcceptedCategoryLookup base = InMemoryAcceptedCategoryLookup.prototypeCatalog();
        private final Set<String> opened = ConcurrentHashMap.newKeySet();

        void open(String code) {
            opened.add(code);
        }

        void reset() {
            opened.clear();
        }

        @Override
        public Map<String, CategoryAcceptance> lookup(Collection<String> categoryCodes) {
            Map<String, CategoryAcceptance> found = new LinkedHashMap<>();
            base.lookup(categoryCodes).forEach((code, acceptance) -> found.put(code, adjusted(acceptance)));
            return found;
        }

        @Override
        public List<CategoryAcceptance> declarable() {
            return base.declarable().stream().map(this::adjusted).toList();
        }

        private CategoryAcceptance adjusted(CategoryAcceptance acceptance) {
            if (!acceptance.exists() || !opened.contains(acceptance.categoryCode())) {
                return acceptance;
            }
            return new CategoryAcceptance(acceptance.categoryCode(), acceptance.name(), true, true, true,
                    acceptance.steel());
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Categories {

        @Bean
        SwitchableCategories switchableCategories() {
            return new SwitchableCategories();
        }
    }

    @LocalServerPort
    private int port;

    @Autowired
    @Qualifier(SdpDataSources.BIZ_JDBC)
    private JdbcTemplate jdbc;

    @Autowired
    private InMemoryAuditLogger audit;

    @Autowired
    private InMemoryNotificationPublisher notifications;

    @Autowired
    private SwitchableCategories categories;

    private AdmissionApiClient client;

    // ---------------------------------------------------------------- 数据

    @BeforeEach
    void insertRows() {
        client = client == null ? new AdmissionApiClient(port) : client;
        deleteRows();
        assertThat(jdbc.queryForList("SELECT version FROM agreement_version WHERE agreement_type = "
                + "'DATA_AUTHORIZATION' AND version = 'V1.0' AND effective_at <= NOW(3)", String.class))
                .as("测试环境种子 deploy/seed/tidb/20-agreement.sql 里的《数据授权协议》V1.0").hasSize(1);
        application(READY, "接口测试准入甲钢贸有限公司", "PENDING", "TRADER", false, 1, "2026-11-20 09:00:00");
        category(READY, 1, "CONSTRUCTION_STEEL", true);
        category(READY, 1, "AUX_MATERIAL", false);
        application(NO_AGREEMENT, "接口测试准入乙物资有限公司", "PENDING", "TRADER", false, 1, "2026-11-20 10:00:00");
        category(NO_AGREEMENT, 1, "MEDIUM_PLATE", true);
        application(NOT_CERTIFIED, "接口测试准入丙贸易有限公司", "PENDING", "TRADER", false, 0, "2026-11-20 11:00:00");
        category(NOT_CERTIFIED, 1, "CONSTRUCTION_STEEL", true);
        application(PROCESSOR, "接口测试准入丁加工有限公司", "PENDING", "PROCESSOR", false, 1, "2026-11-20 12:00:00");
        category(PROCESSOR, 1, "CONSTRUCTION_STEEL", true);
        application(CEMENT, "接口测试准入戊建材有限公司", "PENDING", "TRADER", true, 1, "2026-11-20 12:00:00");
        category(CEMENT, 1, "NS_CEMENT", true);
        application(RETURNED, "接口测试准入己商贸有限公司", "RETURNED", "TRADER", false, 0, "2026-11-19 09:00:00");
        category(RETURNED, 1, "CONSTRUCTION_STEEL", true);
        jdbc.update("UPDATE downstream_admission SET conclusion = 'RETURN', supplement_items = 'CERTIFICATION,OTHER', "
                + "review_note = '请先完成企业认证', reviewed_by = 9100101, reviewed_at = '2026-11-19 15:00:00.000', "
                + "status_version = 2 WHERE enterprise_id = ?", RETURNED);
        for (long enterpriseId : List.of(READY, NOT_CERTIFIED, PROCESSOR, CEMENT)) {
            signing(enterpriseId);
        }
        jdbc.update("INSERT INTO enterprise_onboarding_step (enterprise_id, step_code, status, started_at, "
                + "completed_at, updated_at) VALUES (?, 'CERTIFICATION', 'DOING', '2026-11-20 09:00:00.000', NULL, "
                + "NOW(3))", READY);
        audit.clear();
        notifications.clear();
        categories.reset();
    }

    @AfterAll
    void deleteRows() {
        Object[] ids = ENTERPRISES.toArray();
        String in = "(?, ?, ?, ?, ?, ?)";
        jdbc.update("DELETE FROM downstream_admission_category WHERE application_id BETWEEN 9554101 AND 9554199");
        for (String table : List.of("downstream_admission", "agreement_signing", "enterprise_onboarding_step",
                "enterprise_status_event", "enterprise_downstream_status", "buyer_member", "enterprise")) {
            jdbc.update("DELETE FROM " + table + " WHERE enterprise_id IN " + in, ids);
        }
        jdbc.update("DELETE FROM buyer WHERE principal_enterprise_id IN " + in, ids);
    }

    private static long applicationId(long enterpriseId) {
        return enterpriseId + 100;
    }

    private void application(long enterpriseId, String name, String status, String form, boolean nonSteelOnly,
            int certifiedAtSubmit, String submittedAt) {
        jdbc.update("INSERT INTO downstream_admission (application_id, enterprise_id, enterprise_name, status, "
                + "status_version, business_form, non_steel_only, region_code, source, certified_at_submit, submit_seq, "
                + "submitted_by, submitted_by_name, first_submitted_at, submitted_at, created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, 1, ?, ?, '310000', 'SELF_REGISTERED', ?, 1, ?, '接口测试联系人', ?, ?, NOW(3), NOW(3))",
                applicationId(enterpriseId), enterpriseId, name, status, form, nonSteelOnly ? 1 : 0, certifiedAtSubmit,
                enterpriseId * 10 + 1, submittedAt + ".000", submittedAt + ".000");
    }

    private void category(long enterpriseId, int submitSeq, String code, boolean main) {
        jdbc.update("INSERT INTO downstream_admission_category (application_id, submit_seq, category_code, is_main, "
                + "created_at) VALUES (?, ?, ?, ?, NOW(3))", applicationId(enterpriseId), submitSeq, code, main ? 1 : 0);
    }

    private void signing(long enterpriseId) {
        jdbc.update("INSERT INTO agreement_signing (enterprise_id, agreement_type, agreement_version, signing_id, "
                + "signer_user_id, signer_name, sign_method, signed_at) VALUES (?, 'DATA_AUTHORIZATION', 'V1.0', ?, ?, "
                + "'接口测试联系人', 'ONLINE_CONFIRM', '2026-11-20 08:30:00.000')", enterpriseId, enterpriseId + 200,
                enterpriseId * 10 + 1);
    }

    private String path(long enterpriseId) {
        return ADMISSIONS + "/" + applicationId(enterpriseId);
    }

    private String statusOf(long enterpriseId) {
        return jdbc.queryForObject("SELECT status FROM downstream_admission WHERE enterprise_id = ?", String.class,
                enterpriseId);
    }

    private static Map<String, Object> conclusion(String conclusion) {
        return Map.of("conclusion", conclusion);
    }

    private JsonNode detail(long enterpriseId) {
        return client.get("op_operator", path(enterpriseId)).ok().data();
    }

    // ---------------------------------------------------------------- 列表

    @Test
    void 列表_按状态筛_最近提交的在前_每一行是契约里的样子_不带销量库存价格() {
        JsonNode page = client.get("op_operator", ADMISSIONS + "?status=PENDING&pageSize=100").ok().data();

        List<String> mine = texts(page.get("items"), "applicationId").stream()
                .filter(id -> id.startsWith("95541")).toList();
        // 提交时间一样的两份（丁、戊）申请标识大的在前
        assertThat(mine).containsExactly("9554105", "9554104", "9554103", "9554102", "9554101");
        JsonNode ready = item(page, READY);
        assertThat(fieldNames(ready)).containsExactly("applicationId", "enterpriseId", "enterpriseName", "status",
                "businessForm", "nonSteelOnly", "categories", "regionCode", "source", "certifiedAtSubmit",
                "agreementConfirmed", "submittedAt", "submitCount", "contactName");
        assertThat(ready.get("enterpriseId").asText()).isEqualTo("9554001");
        assertThat(ready.get("enterpriseName").asText()).isEqualTo("接口测试准入甲钢贸有限公司");
        assertThat(ready.get("status").asText()).isEqualTo("PENDING");
        assertThat(ready.get("businessForm").asText()).isEqualTo("TRADER");
        assertThat(ready.get("nonSteelOnly").asBoolean()).isFalse();
        assertThat(ready.get("source").asText()).isEqualTo("SELF_REGISTERED");
        assertThat(ready.get("certifiedAtSubmit").asBoolean()).isTrue();
        assertThat(ready.get("agreementConfirmed").asBoolean()).isTrue();
        assertThat(ready.get("submittedAt").asText()).isEqualTo("2026-11-20T09:00:00+08:00");
        assertThat(ready.get("submitCount").asInt()).isEqualTo(1);
        assertThat(ready.get("contactName").asText()).isEqualTo("接口测试联系人");
        assertThat(ready.get("categories")).hasSize(2);
        assertThat(fieldNames(ready.get("categories").get(0))).containsExactly("categoryCode", "name", "steel",
                "accepted", "main");
        assertThat(ready.get("categories").get(0).get("categoryCode").asText()).isEqualTo("CONSTRUCTION_STEEL");
        assertThat(ready.get("categories").get(0).get("main").asBoolean()).isTrue();
        assertThat(ready.get("categories").get(1).get("categoryCode").asText()).isEqualTo("AUX_MATERIAL");

        assertThat(item(page, NO_AGREEMENT).get("agreementConfirmed").asBoolean()).isFalse();
        assertThat(item(page, NOT_CERTIFIED).get("certifiedAtSubmit").asBoolean()).isFalse();
        JsonNode cement = item(page, CEMENT);
        assertThat(cement.get("nonSteelOnly").asBoolean()).isTrue();
        assertThat(cement.get("categories").get(0).get("accepted").asBoolean()).isFalse();
        assertThat(cement.get("categories").get(0).get("steel").asBoolean()).isFalse();
        assertThat(audit.of(AuditAction.DATA_QUERY)).as("看列表不留痕").isEmpty();
    }

    @Test
    void 列表_退回补充的在另一个状态里_不带状态时所有状态都有_按申请标识从大到小() {
        JsonNode returned = client.get("op_operator", ADMISSIONS + "?status=RETURNED&pageSize=100").ok().data();
        assertThat(texts(returned.get("items"), "applicationId")).contains("9554106").doesNotContain("9554101");
        assertThat(item(returned, RETURNED).get("reviewedAt").asText()).isEqualTo("2026-11-19T15:00:00+08:00");

        JsonNode all = client.get("op_operator", ADMISSIONS + "?pageSize=100").ok().data();
        List<String> mine = texts(all.get("items"), "applicationId").stream()
                .filter(id -> id.startsWith("95541")).toList();
        assertThat(mine).containsExactly("9554106", "9554105", "9554104", "9554103", "9554102", "9554101");
    }

    @Test
    void 列表_一页两份顺着游标翻_自己的六份不重不漏() {
        List<String> seen = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            JsonNode page = client.get("op_operator", ADMISSIONS + "?pageSize=2"
                    + (cursor == null ? "" : "&cursor=" + cursor)).ok().data();
            assertThat(page.get("items").size()).isLessThanOrEqualTo(2);
            seen.addAll(texts(page.get("items"), "applicationId"));
            cursor = page.has("nextCursor") ? page.get("nextCursor").asText() : null;
            pages++;
        } while (cursor != null && pages < 200);

        assertThat(cursor).as("翻到头了").isNull();
        assertThat(seen).doesNotHaveDuplicates().contains("9554101", "9554102", "9554103", "9554104", "9554105",
                "9554106");
    }

    @Test
    void 列表_参数不对的按格式错误拒绝() {
        client.get("op_operator", ADMISSIONS + "?status=NO_SUCH").denied(400, 2003);
        client.get("op_operator", ADMISSIONS + "?pageSize=0").denied(400, 2003);
        client.get("op_operator", ADMISSIONS + "?pageSize=101").denied(400, 2003);
        client.get("op_operator", ADMISSIONS + "?cursor=not-a-cursor").denied(400, 2003);
        // 游标是按“不带状态”翻出来的，换了筛选条件不能接着用
        String cursor = client.get("op_operator", ADMISSIONS + "?pageSize=1").ok().data().get("nextCursor").asText();
        client.get("op_operator", ADMISSIONS + "?status=PENDING&cursor=" + cursor).denied(400, 2003);
    }

    private static JsonNode item(JsonNode page, long enterpriseId) {
        for (JsonNode item : page.get("items")) {
            if (item.get("enterpriseId").asText().equals(Long.toString(enterpriseId))) {
                return item;
            }
        }
        throw new AssertionError("列表里没有企业 " + enterpriseId + " 的申请：" + page);
    }

    // ---------------------------------------------------------------- 详情

    @Test
    void 详情_条件都齐的申请_能通过也能退回_带协议签署记录_查看留痕填被查看的企业() {
        JsonNode detail = detail(READY);

        assertThat(fieldNames(detail)).containsExactly("applicationId", "enterpriseId", "enterpriseName", "status",
                "businessForm", "nonSteelOnly", "categories", "regionCode", "source", "certificationStatus",
                "certifiedAt", "agreementConfirmed", "submittedAt", "firstSubmittedAt", "submitCount", "contactName",
                "allowedConclusions", "approveBlockers", "signings");
        assertThat(detail.get("applicationId").asText()).isEqualTo("9554101");
        assertThat(detail.get("certificationStatus").asText()).isEqualTo("CERTIFIED");
        assertThat(detail.get("agreementConfirmed").asBoolean()).isTrue();
        assertThat(texts(detail.get("allowedConclusions"), null)).containsExactly("APPROVE", "RETURN");
        assertThat(detail.get("approveBlockers")).isEmpty();
        assertThat(detail.get("signings")).hasSize(1);
        JsonNode signing = detail.get("signings").get(0);
        assertThat(fieldNames(signing)).containsExactly("signingId", "agreementType", "agreementVersion",
                "signerName", "signedAt", "current");
        assertThat(signing.get("signingId").asText()).isEqualTo("9554201");
        assertThat(signing.get("agreementVersion").asText()).isEqualTo("V1.0");
        assertThat(signing.get("signedAt").asText()).isEqualTo("2026-11-20T08:30:00+08:00");
        assertThat(signing.get("current").asBoolean()).isTrue();

        List<Row> rows = audit.of(AuditAction.DATA_QUERY);
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).event().targetEnterpriseId()).isEqualTo(READY);
        assertThat(rows.get(0).event().objectId()).isEqualTo("9554101");
        assertThat(rows.get(0).actor().name()).isEqualTo("op_operator");
    }

    @Test
    void 详情_每一种不能通过的原因和这时能下的结论() {
        JsonNode noAgreement = detail(NO_AGREEMENT);
        assertThat(texts(noAgreement.get("approveBlockers"), null)).containsExactly("AGREEMENT_NOT_CONFIRMED");
        assertThat(texts(noAgreement.get("allowedConclusions"), null)).containsExactly("RETURN");
        assertThat(noAgreement.get("signings")).isEmpty();

        JsonNode notCertified = detail(NOT_CERTIFIED);
        assertThat(notCertified.get("certificationStatus").asText()).isEqualTo("IN_REVIEW");
        assertThat(notCertified.has("certifiedAt")).isFalse();
        assertThat(texts(notCertified.get("approveBlockers"), null)).containsExactly("NOT_CERTIFIED");
        assertThat(texts(notCertified.get("allowedConclusions"), null)).containsExactly("RETURN");

        JsonNode processor = detail(PROCESSOR);
        assertThat(texts(processor.get("approveBlockers"), null)).containsExactly("FORM_NOT_ADMITTED");
        assertThat(texts(processor.get("allowedConclusions"), null)).containsExactly("DEFER", "RETURN");

        JsonNode cement = detail(CEMENT);
        assertThat(texts(cement.get("approveBlockers"), null)).containsExactly("NO_ACCEPTED_CATEGORY");
        assertThat(texts(cement.get("allowedConclusions"), null)).containsExactly("REGISTER_INTENT", "RETURN");

        JsonNode returned = detail(RETURNED);
        assertThat(returned.get("status").asText()).isEqualTo("RETURNED");
        assertThat(returned.get("certificationStatus").asText()).as("认证服务里没有这家企业").isEqualTo("UNKNOWN");
        assertThat(returned.get("conclusion").asText()).isEqualTo("RETURN");
        assertThat(texts(returned.get("supplementItems"), null)).containsExactly("CERTIFICATION", "OTHER");
        assertThat(returned.get("reviewNote").asText()).isEqualTo("请先完成企业认证");
        assertThat(returned.get("allowedConclusions")).as("不在待审核，不能下结论").isEmpty();
    }

    @Test
    void 详情_标识不是正整数的按格式错误拒绝_没有这份申请是404() {
        for (String bad : List.of("abc", "0", "-1", "1.5", "99999999999999999999")) {
            client.get("op_operator", ADMISSIONS + "/" + bad).denied(400, 2003);
        }
        client.get("op_operator", ADMISSIONS + "/9554199").denied(404, 3640);
        client.post("op_operator", ADMISSIONS + "/9554199/review", conclusion("APPROVE")).denied(404, 3640);
        client.post("op_operator", ADMISSIONS + "/9554199/reopen", Map.of("reason", "依据")).denied(404, 3640);
        client.post("op_operator", ADMISSIONS + "/9554199/scope-notice", null).denied(404, 3640);
    }

    // ---------------------------------------------------------------- 审核

    @Test
    void 通过_申请已通过_企业进入板块入驻中_企业认证一步完成_通知企业_留痕() {
        JsonNode detail = client.post("op_operator", path(READY) + "/review",
                Map.of("conclusion", "APPROVE", "note", "材料齐全")).ok().data();

        assertThat(detail.get("status").asText()).isEqualTo("APPROVED");
        assertThat(detail.get("conclusion").asText()).isEqualTo("APPROVE");
        assertThat(detail.get("reviewNote").asText()).isEqualTo("材料齐全");
        assertThat(detail.has("reviewedAt")).isTrue();
        assertThat(detail.get("allowedConclusions")).isEmpty();
        assertThat(statusOf(READY)).isEqualTo("APPROVED");
        assertThat(jdbc.queryForObject("SELECT status FROM enterprise_downstream_status WHERE enterprise_id = ?",
                String.class, READY)).isEqualTo("ONBOARDING");
        assertThat(jdbc.queryForMap("SELECT name, downstream_identity, source FROM enterprise WHERE enterprise_id = ?",
                READY)).containsEntry("name", "接口测试准入甲钢贸有限公司").containsEntry("source", "SELF_REGISTERED");
        assertThat(jdbc.queryForObject("SELECT status FROM enterprise_onboarding_step WHERE enterprise_id = ? "
                + "AND step_code = 'CERTIFICATION'", String.class, READY)).isEqualTo("DONE");

        List<NotificationRequest> sent = notifications.of(NotifyEvent.DN_ADMISSION_REVIEW_RESULT);
        assertThat(sent).hasSize(1);
        assertThat(sent.get(0).enterpriseId()).isEqualTo(READY);
        assertThat(sent.get(0).variables()).containsEntry("item", "准入").containsEntry("result", "通过");
        List<Row> rows = audit.of(AuditAction.ADMISSION_REVIEW);
        assertThat(rows).hasSize(2);
        assertThat(rows.get(1).outcome()).isEqualTo(AuditOutcome.SUCCESS);
        assertThat(rows.get(1).event().targetEnterpriseId()).isEqualTo(READY);
        assertThat(rows.get(1).event().reason()).isEqualTo("材料齐全");
        assertThat(rows.get(1).actor().name()).isEqualTo("op_operator");
        assertThat(audit.of(AuditAction.ENTERPRISE_STATUS_CHANGE)).as("进入板块也留了痕").isNotEmpty();

        // 通过以后再审，状态不对
        client.post("op_operator", path(READY) + "/review", conclusion("APPROVE")).denied(409, 3641);
    }

    @Test
    void 通过以后_运营看这家企业的入驻进度和协议签署记录() {
        client.post("op_super", path(READY) + "/review", conclusion("APPROVE")).ok();
        audit.clear();

        JsonNode onboarding = client.get("op_operator", "/api/biz/admin/enterprises/9554001/onboarding").ok().data();

        assertThat(fieldNames(onboarding)).containsExactly("admissionStatus", "nonSteelOnly", "doneCount",
                "totalCount", "steps", "signings");
        assertThat(onboarding.get("admissionStatus").asText()).isEqualTo("APPROVED");
        assertThat(onboarding.get("doneCount").asInt()).isEqualTo(1);
        assertThat(onboarding.get("totalCount").asInt()).isEqualTo(8);
        assertThat(texts(onboarding.get("steps"), "stepCode")).containsExactly("CERTIFICATION", "AGREEMENT",
                "UPLOAD_SETTINGS", "APP_KEY", "SANDBOX", "UPLOAD_RULES", "MAPPING", "FIRST_UPLOAD");
        JsonNode certification = onboarding.get("steps").get(0);
        assertThat(fieldNames(certification)).containsExactly("stepCode", "title", "status", "technical",
                "startedAt", "completedAt");
        assertThat(certification.get("title").asText()).isEqualTo("企业认证");
        assertThat(certification.get("status").asText()).isEqualTo("DONE");
        assertThat(certification.get("startedAt").asText()).isEqualTo("2026-11-20T09:00:00+08:00");
        JsonNode appKey = onboarding.get("steps").get(3);
        assertThat(fieldNames(appKey)).containsExactly("stepCode", "title", "status", "technical");
        assertThat(appKey.get("status").asText()).isEqualTo("TODO");
        assertThat(appKey.get("technical").asBoolean()).isTrue();
        assertThat(onboarding.get("signings")).hasSize(1);
        assertThat(audit.of(AuditAction.DATA_QUERY)).hasSize(1);
        assertThat(audit.of(AuditAction.DATA_QUERY).get(0).event().targetEnterpriseId()).isEqualTo(READY);

        // 没有提交过申请的企业也能查，各步都是未开始
        JsonNode none = client.get("op_operator", "/api/biz/admin/enterprises/9554099/onboarding").ok().data();
        assertThat(none.has("admissionStatus")).isFalse();
        assertThat(none.get("doneCount").asInt()).isZero();
        assertThat(none.get("signings")).isEmpty();
        client.get("op_operator", "/api/biz/admin/enterprises/abc/onboarding").denied(400, 2003);
    }

    @Test
    void 通过的四个条件缺一个都通不过_各有错误码_申请还是待审核_企业没进板块() {
        client.post("op_operator", path(NO_AGREEMENT) + "/review", conclusion("APPROVE")).denied(409, 3647);
        client.post("op_operator", path(NOT_CERTIFIED) + "/review", conclusion("APPROVE")).denied(403, 3281);
        client.post("op_operator", path(PROCESSOR) + "/review", conclusion("APPROVE")).denied(409, 3646);
        client.post("op_operator", path(CEMENT) + "/review", conclusion("APPROVE")).denied(409, 3645);

        for (long enterpriseId : List.of(NO_AGREEMENT, NOT_CERTIFIED, PROCESSOR, CEMENT)) {
            assertThat(statusOf(enterpriseId)).isEqualTo("PENDING");
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM enterprise_downstream_status WHERE enterprise_id IN "
                + "(?, ?, ?, ?)", Long.class, NO_AGREEMENT, NOT_CERTIFIED, PROCESSOR, CEMENT)).isZero();
        assertThat(notifications.published()).isEmpty();
    }

    @Test
    void 退回补充_要列出补充什么_退回以后企业看得到_不能再审() {
        client.post("op_operator", path(NO_AGREEMENT) + "/review", conclusion("RETURN")).denied(400, 3651);
        client.post("op_operator", path(NO_AGREEMENT) + "/review",
                Map.of("conclusion", "RETURN", "supplementItems", List.of())).denied(400, 3651);

        JsonNode detail = client.post("op_operator", path(NO_AGREEMENT) + "/review", Map.of("conclusion", "RETURN",
                "supplementItems", List.of("AGREEMENT"), "note", "请先确认《数据授权协议》")).ok().data();

        assertThat(detail.get("status").asText()).isEqualTo("RETURNED");
        assertThat(texts(detail.get("supplementItems"), null)).containsExactly("AGREEMENT");
        assertThat(detail.get("reviewNote").asText()).isEqualTo("请先确认《数据授权协议》");
        assertThat(notifications.of(NotifyEvent.DN_ADMISSION_REVIEW_RESULT).get(0).variables())
                .containsEntry("result", "要求补充");
        client.post("op_operator", path(NO_AGREEMENT) + "/review", conclusion("RETURN")).denied(409, 3641);
    }

    @Test
    void 登记意向只用于大类全部不受理的_暂缓只用于企业类型没纳入的() {
        client.post("op_operator", path(READY) + "/review", conclusion("REGISTER_INTENT")).denied(409, 3648);
        client.post("op_operator", path(READY) + "/review", conclusion("DEFER")).denied(409, 3649);
        client.post("op_operator", path(CEMENT) + "/review", conclusion("DEFER")).denied(409, 3649);

        assertThat(client.post("op_operator", path(CEMENT) + "/review", conclusion("REGISTER_INTENT")).ok().data()
                .get("status").asText()).isEqualTo("INTENT");
        assertThat(client.post("op_operator", path(PROCESSOR) + "/review", conclusion("DEFER")).ok().data()
                .get("status").asText()).isEqualTo("DEFERRED");

        assertThat(notifications.of(NotifyEvent.DN_ADMISSION_REVIEW_RESULT).stream()
                .map(request -> request.variables().get("result")).toList()).containsExactly("登记意向", "暂缓");
        assertThat(statusOf(READY)).isEqualTo("PENDING");
    }

    @Test
    void 审核的请求体不对的按参数错误拒绝_申请不动() {
        client.post("op_operator", path(READY) + "/review", "{}").denied(400, 2002);
        client.post("op_operator", path(READY) + "/review", conclusion("NO_SUCH")).denied(400, 2003);
        client.post("op_operator", path(READY) + "/review",
                Map.of("conclusion", "RETURN", "supplementItems", List.of("NO_SUCH"))).denied(400, 2003);
        client.post("op_operator", path(READY) + "/review",
                Map.of("conclusion", "APPROVE", "note", "长".repeat(501))).denied(400, 2003);
        client.post("op_operator", path(READY) + "/review", "不是 JSON").denied(400, 2004);
        client.post("op_operator", path(READY) + "/review", null).denied(400, 2004);

        assertThat(statusOf(READY)).isEqualTo("PENDING");
        assertThat(audit.of(AuditAction.ADMISSION_REVIEW)).isEmpty();
    }

    // ---------------------------------------------------------------- 放回待审核

    @Test
    void 暂缓的申请放回待审核_要写依据_这类企业还没纳入时放不回去() {
        client.post("op_operator", path(PROCESSOR) + "/review", conclusion("DEFER")).ok();

        client.post("op_operator", path(PROCESSOR) + "/reopen", "{}").denied(400, 2002);
        client.post("op_operator", path(PROCESSOR) + "/reopen", Map.of("reason", "  ")).denied(400, 2002);
        client.post("op_operator", path(PROCESSOR) + "/reopen", Map.of("reason", "长".repeat(501))).denied(400, 2003);
        // 本版只纳入贸易、经销企业（sdp.enterprise.admission.admitted-forms 的默认值）
        client.post("op_operator", path(PROCESSOR) + "/reopen", Map.of("reason", "业务方来函")).denied(409, 3646);
        assertThat(statusOf(PROCESSOR)).isEqualTo("DEFERRED");

        // 不是暂缓的申请放不回去
        client.post("op_operator", path(READY) + "/reopen", Map.of("reason", "业务方来函")).denied(409, 3641);
    }

    // ---------------------------------------------------------------- 通知登记意向的企业

    @Test
    void 通知登记意向的企业_大类还不受理时不能通知_开始受理以后通知到提交人_申请还是登记意向() {
        client.post("op_operator", path(CEMENT) + "/scope-notice", null).denied(409, 3641);
        client.post("op_operator", path(CEMENT) + "/review", conclusion("REGISTER_INTENT")).ok();
        client.post("op_operator", path(CEMENT) + "/scope-notice", null).denied(409, 3650);
        client.post("op_operator", BATCH_NOTICE, Map.of("categoryCodes", List.of("NS_CEMENT"))).denied(409, 3650);
        notifications.clear();

        categories.open("NS_CEMENT");
        JsonNode single = client.post("op_operator", path(CEMENT) + "/scope-notice", null).ok().data();

        assertThat(fieldNames(single)).containsExactly("noticedCount");
        assertThat(single.get("noticedCount").asInt()).isEqualTo(1);
        List<NotificationRequest> sent = notifications.of(NotifyEvent.DN_ACCEPTANCE_SCOPE_OPENED);
        assertThat(sent).hasSize(1);
        assertThat(sent.get(0).enterpriseId()).isEqualTo(CEMENT);
        assertThat(sent.get(0).recipientUserIds()).containsExactly(CEMENT * 10 + 1);
        assertThat(statusOf(CEMENT)).isEqualTo("INTENT");
        assertThat(detail(CEMENT).has("scopeNoticedAt")).isTrue();

        // 批量：给出刚纳入的大类，通知登记意向时申报过它的企业
        JsonNode batch = client.post("op_operator", BATCH_NOTICE,
                Map.of("categoryCodes", List.of("NS_CEMENT"))).ok().data();
        assertThat(batch.get("noticedCount").asInt()).isGreaterThanOrEqualTo(1);
        assertThat(notifications.of(NotifyEvent.DN_ACCEPTANCE_SCOPE_OPENED).stream()
                .map(NotificationRequest::enterpriseId).toList()).contains(CEMENT);
    }

    @Test
    void 批量通知的请求体不对的按参数错误拒绝() {
        client.post("op_operator", BATCH_NOTICE, "{}").denied(400, 2002);
        client.post("op_operator", BATCH_NOTICE, Map.of("categoryCodes", List.of())).denied(400, 2002);
        client.post("op_operator", BATCH_NOTICE, Map.of("categoryCodes", List.of(""))).denied(400, 2002);
        client.post("op_operator", BATCH_NOTICE, Map.of("categoryCodes", List.of("NO_SUCH"))).denied(400, 3643);
        List<String> tooMany = new ArrayList<>();
        for (int i = 0; i < 51; i++) {
            tooMany.add("C" + i);
        }
        client.post("op_operator", BATCH_NOTICE, Map.of("categoryCodes", tooMany)).denied(400, 2003);
        assertThat(notifications.published()).isEmpty();
    }

    // ---------------------------------------------------------------- 谁进得来

    private List<Reply> callAll(String account) {
        return List.of(
                client.get(account, ADMISSIONS),
                client.get(account, path(READY)),
                client.get(account, "/api/biz/admin/enterprises/9554001/onboarding"),
                client.post(account, path(READY) + "/review", conclusion("APPROVE")),
                client.post(account, path(PROCESSOR) + "/reopen", Map.of("reason", "依据")),
                client.post(account, path(CEMENT) + "/scope-notice", null),
                client.post(account, BATCH_NOTICE, Map.of("categoryCodes", List.of("CONSTRUCTION_STEEL"))));
    }

    @Test
    void 没登录的七个接口都是401() {
        for (Reply reply : callAll(null)) {
            reply.denied(401, 1101);
            assertThat(reply.raw()).doesNotContain("接口测试").doesNotContain("9554");
        }
        assertThat(statusOf(READY)).isEqualTo("PENDING");
    }

    @ParameterizedTest
    @ValueSource(strings = {"op_finance", "op_auditor", "up_admin", "up_readonly", "dn_admin", "dn_data", "dual_admin"})
    void 没有这两项功能的平台角色_上游和下游的人_七个接口都是403_响应里不带任何企业的内容(String account) {
        for (Reply reply : callAll(account)) {
            reply.denied(403, 1102);
            assertThat(reply.raw()).doesNotContain("接口测试").doesNotContain("9554");
        }
        assertThat(statusOf(READY)).isEqualTo("PENDING");
        assertThat(audit.of(AuditAction.ADMISSION_REVIEW)).isEmpty();
    }

    @Test
    void 主数据管理员和数据质量专员只能看_不能审不能放回不能通知() {
        for (String account : READ_ONLY) {
            List<Reply> replies = callAll(account);
            replies.get(0).ok();
            replies.get(1).ok();
            replies.get(2).ok();
            for (Reply reply : replies.subList(3, 7)) {
                reply.denied(403, 1102);
            }
        }
        assertThat(statusOf(READY)).isEqualTo("PENDING");
        assertThat(notifications.published()).isEmpty();
    }

    @Test
    void 超级管理员和运营一样能审() {
        assertThat(client.post("op_super", path(NO_AGREEMENT) + "/review", Map.of("conclusion", "RETURN",
                "supplementItems", List.of("AGREEMENT"))).ok().data().get("status").asText()).isEqualTo("RETURNED");
        assertThat(audit.of(AuditAction.ADMISSION_REVIEW).get(1).actor().name()).isEqualTo("op_super");
    }
}
